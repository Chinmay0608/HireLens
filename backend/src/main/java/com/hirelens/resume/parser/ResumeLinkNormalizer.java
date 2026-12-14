package com.hirelens.resume.parser;

import com.hirelens.resume.model.ExtractedLink;
import com.hirelens.resume.model.ExtractedLink.LinkSource;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Safely validates, normalizes, extracts, and deduplicates resume hyperlinks without making
 * any outbound network requests and without logging personal URLs.
 */
public final class ResumeLinkNormalizer {

    public static final int MAX_EXTRACTED_LINKS = 50;
    private static final int MAX_URL_LENGTH = 2048;
    private static final int MAX_LABEL_LENGTH = 80;

    private static final Pattern SCHEME_PREFIX = Pattern.compile("^([A-Za-z][A-Za-z0-9+.-]*):(.*)$");
    private static final Pattern VALID_HOST =
            Pattern.compile("^[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?(?:\\.[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?)+$");
    private static final Pattern PLAIN_TEXT_URL_PATTERN = Pattern.compile(
            "(?i)(?:https?://|www\\.)[^\\s|,;()<>\"']+|(?<![A-Za-z0-9@._/-])(?:linkedin\\.com/in/|github\\.com/|gitlab\\.com/|leetcode\\.com/(?:u/)?|orcid\\.org/|scholar\\.google\\.com/)[A-Za-z0-9._~:/?#\\[\\]@!$&'*+,;=%-]+");

    private ResumeLinkNormalizer() {
    }

    /**
     * Normalizes and validates an untrusted URL candidate. Only safe {@code http} and {@code https}
     * URLs with a valid host are accepted; unsafe schemes ({@code javascript:}, {@code data:},
     * {@code file:}, {@code vbscript:}, {@code ftp:}, {@code mailto:}, etc.) and malformed URIs
     * are rejected.
     */
    public static Optional<String> normalizeAndValidate(String rawCandidate) {
        if (rawCandidate == null) {
            return Optional.empty();
        }
        String candidate = rawCandidate.trim();
        if (candidate.isEmpty() || candidate.length() > MAX_URL_LENGTH) {
            return Optional.empty();
        }

        // Reject any ASCII control characters or embedded whitespace
        for (int i = 0; i < candidate.length(); i++) {
            char c = candidate.charAt(i);
            if (c <= 0x20 || c == 0x7F) {
                return Optional.empty();
            }
        }

        // Strip trailing prose punctuation often attached to plain-text URLs
        candidate = stripTrailingPunctuation(candidate);
        if (candidate.isEmpty()) {
            return Optional.empty();
        }

        Matcher schemeMatcher = SCHEME_PREFIX.matcher(candidate);
        if (schemeMatcher.matches()) {
            String scheme = schemeMatcher.group(1).toLowerCase(Locale.ROOT);
            if (!"http".equals(scheme) && !"https".equals(scheme)) {
                return Optional.empty();
            }
            if (!candidate.toLowerCase(Locale.ROOT).startsWith(scheme + "://")) {
                return Optional.empty();
            }
        } else {
            // Only promote scheme-less host/path strings that look like web domains (e.g. www. or github.com/...)
            if (candidate.startsWith("//") || candidate.startsWith("/") || candidate.startsWith("#")) {
                return Optional.empty();
            }
            candidate = "https://" + candidate;
        }

        URI parsed;
        try {
            parsed = new URI(candidate);
        } catch (URISyntaxException ex) {
            return Optional.empty();
        }

        String scheme = parsed.getScheme() == null ? "" : parsed.getScheme().toLowerCase(Locale.ROOT);
        if (!"http".equals(scheme) && !"https".equals(scheme)) {
            return Optional.empty();
        }
        if (parsed.getRawUserInfo() != null) {
            // Reject embedded credentials (user:pass@host)
            return Optional.empty();
        }

        String host = parsed.getHost();
        if (host == null || host.isBlank()) {
            return Optional.empty();
        }
        String normalizedHost = host.toLowerCase(Locale.ROOT);
        if (!VALID_HOST.matcher(normalizedHost).matches()) {
            return Optional.empty();
        }

        int port = parsed.getPort();
        if (port < -1 || port > 65535) {
            return Optional.empty();
        }
        boolean isDefaultPort = (port == 80 && "http".equals(scheme)) || (port == 443 && "https".equals(scheme));

        String rawPath = parsed.getRawPath();
        String normalizedPath = normalizePath(rawPath, parsed.getRawQuery() != null);

        StringBuilder out = new StringBuilder();
        out.append(scheme).append("://").append(normalizedHost);
        if (port != -1 && !isDefaultPort) {
            out.append(':').append(port);
        }
        out.append(normalizedPath);
        if (parsed.getRawQuery() != null && !parsed.getRawQuery().isEmpty()) {
            out.append('?').append(parsed.getRawQuery());
        }
        if (parsed.getRawFragment() != null && !parsed.getRawFragment().isEmpty()) {
            out.append('#').append(parsed.getRawFragment());
        }

        String result = out.toString();
        return result.length() <= MAX_URL_LENGTH ? Optional.of(result) : Optional.empty();
    }

    /**
     * Cleans a label extracted from nearby document text without ever inventing one.
     * Returns {@code null} if blank, overly long, or merely a copy of the URL itself.
     */
    public static String cleanLabel(String rawLabel, String normalizedUrl) {
        if (rawLabel == null) {
            return null;
        }
        String cleaned = rawLabel
                .replaceAll("[\\p{Cntrl}\\u200B-\\u200D\\uFEFF]", " ")
                .replaceAll("\\s+", " ")
                .trim();
        if (cleaned.isEmpty() || cleaned.length() > MAX_LABEL_LENGTH) {
            return null;
        }
        if (normalizedUrl != null) {
            String lowerLabel = cleaned.toLowerCase(Locale.ROOT);
            String lowerUrl = normalizedUrl.toLowerCase(Locale.ROOT);
            String bareUrl = lowerUrl.replaceFirst("^https?://(?:www\\.)?", "");
            String bareLabel = lowerLabel.replaceFirst("^https?://(?:www\\.)?", "").replaceAll("/+$", "");
            if (bareLabel.equals(bareUrl.replaceAll("/+$", ""))) {
                return null;
            }
        }
        return cleaned;
    }

    /**
     * Extracts plain-text URLs from normalized resume text as structured {@link ExtractedLink} records.
     */
    public static List<ExtractedLink> extractPlainTextLinks(String text) {
        if (text == null || text.isBlank()) {
            return List.of();
        }
        List<ExtractedLink> found = new ArrayList<>();
        Matcher matcher = PLAIN_TEXT_URL_PATTERN.matcher(text);
        while (matcher.find()) {
            String raw = matcher.group();
            Optional<String> normalized = normalizeAndValidate(raw);
            if (normalized.isPresent()) {
                found.add(new ExtractedLink(normalized.get(), null, LinkSource.PLAIN_TEXT, null, null));
            }
            if (found.size() >= MAX_EXTRACTED_LINKS * 2) {
                break;
            }
        }
        return found;
    }

    /**
     * Merges structured document links (PDF annotations / DOCX hyperlinks) with plain-text URLs,
     * deduplicating canonically while preferring richer structured metadata (annotations/hyperlinks
     * with labels/page/rect over plain-text duplicates, and {@code https} over {@code http}).
     */
    public static List<ExtractedLink> mergeAndDeduplicate(
            List<ExtractedLink> structuredLinks,
            List<ExtractedLink> plainTextLinks) {
        Map<String, ExtractedLink> merged = new LinkedHashMap<>();

        if (structuredLinks != null) {
            for (ExtractedLink link : structuredLinks) {
                addOrMerge(merged, link);
                if (merged.size() >= MAX_EXTRACTED_LINKS) {
                    break;
                }
            }
        }
        if (plainTextLinks != null && merged.size() < MAX_EXTRACTED_LINKS) {
            for (ExtractedLink link : plainTextLinks) {
                addOrMerge(merged, link);
                if (merged.size() >= MAX_EXTRACTED_LINKS) {
                    break;
                }
            }
        }
        return List.copyOf(merged.values());
    }

    private static void addOrMerge(Map<String, ExtractedLink> merged, ExtractedLink candidate) {
        if (candidate == null || candidate.url() == null) {
            return;
        }
        Optional<String> normalizedOpt = normalizeAndValidate(candidate.url());
        if (normalizedOpt.isEmpty()) {
            return;
        }
        String normalizedUrl = normalizedOpt.get();
        String cleanedLabel = cleanLabel(candidate.label(), normalizedUrl);
        ExtractedLink normalizedLink = new ExtractedLink(
                normalizedUrl,
                cleanedLabel,
                candidate.source() != null ? candidate.source() : LinkSource.PLAIN_TEXT,
                candidate.pageNumber(),
                candidate.rect());

        String dedupKey = canonicalDedupKey(normalizedUrl);
        ExtractedLink existing = merged.get(dedupKey);
        if (existing == null) {
            merged.put(dedupKey, normalizedLink);
            return;
        }

        // Prefer structured annotation/hyperlink over plain text, https over http, and fill missing label/page/rect
        boolean preferCandidateSource = isHigherPriority(normalizedLink.source(), existing.source());
        boolean preferCandidateScheme = normalizedUrl.startsWith("https://") && existing.url().startsWith("http://");

        String bestUrl = preferCandidateScheme ? normalizedUrl : existing.url();
        LinkSource bestSource = preferCandidateSource ? normalizedLink.source() : existing.source();
        String bestLabel = existing.label() != null ? existing.label() : normalizedLink.label();
        Integer bestPage = existing.pageNumber() != null ? existing.pageNumber() : normalizedLink.pageNumber();
        ExtractedLink.LinkRect bestRect = existing.rect() != null ? existing.rect() : normalizedLink.rect();

        merged.put(dedupKey, new ExtractedLink(bestUrl, bestLabel, bestSource, bestPage, bestRect));
    }

    private static boolean isHigherPriority(LinkSource candidate, LinkSource existing) {
        return priority(candidate) > priority(existing);
    }

    private static int priority(LinkSource source) {
        if (source == null) {
            return 0;
        }
        return switch (source) {
            case PDF_ANNOTATION, DOCX_HYPERLINK -> 2;
            case PLAIN_TEXT -> 1;
        };
    }

    static String canonicalDedupKey(String normalizedUrl) {
        // Ignore scheme (http vs https) and optional leading www. for deduplication, preserve case-sensitive path/query
        String withoutScheme = normalizedUrl.replaceFirst("^https?://", "");
        int slashIdx = withoutScheme.indexOf('/');
        int queryIdx = withoutScheme.indexOf('?');
        int cut = slashIdx >= 0 ? slashIdx : (queryIdx >= 0 ? queryIdx : withoutScheme.length());
        String authority = withoutScheme.substring(0, cut).toLowerCase(Locale.ROOT);
        if (authority.startsWith("www.")) {
            authority = authority.substring(4);
        }
        String remainder = withoutScheme.substring(cut);
        return authority + remainder;
    }

    private static String normalizePath(String rawPath, boolean hasQuery) {
        if (rawPath == null || rawPath.isEmpty() || "/".equals(rawPath)) {
            return "";
        }
        if (!hasQuery && rawPath.endsWith("/")) {
            return rawPath.replaceAll("/+$", "");
        }
        return rawPath;
    }

    private static String stripTrailingPunctuation(String s) {
        String out = s;
        while (!out.isEmpty()) {
            char last = out.charAt(out.length() - 1);
            if (last == '.' || last == ',' || last == ';' || last == ']' || last == '}' || last == '>') {
                out = out.substring(0, out.length() - 1);
            } else if (last == ')' && countChar(out, '(') < countChar(out, ')')) {
                out = out.substring(0, out.length() - 1);
            } else {
                break;
            }
        }
        return out;
    }

    private static int countChar(String s, char target) {
        int count = 0;
        for (int i = 0; i < s.length(); i++) {
            if (s.charAt(i) == target) {
                count++;
            }
        }
        return count;
    }
}
