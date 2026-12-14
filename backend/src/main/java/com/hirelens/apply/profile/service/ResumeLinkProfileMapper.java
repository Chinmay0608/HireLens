package com.hirelens.apply.profile.service;

import com.hirelens.apply.profile.dto.ImportResumeLinksResponse.ProfileLinksDto;
import com.hirelens.resume.model.ExtractedLink;
import com.hirelens.resume.model.ExtractedLink.LinkSource;
import com.hirelens.resume.model.StructuralAtsReport;
import com.hirelens.resume.parser.ResumeLinkNormalizer;
import java.net.URI;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.springframework.stereotype.Component;

/**
 * Deterministically maps validated resume hyperlinks into candidate profile link fields
 * (LinkedIn, GitHub, LeetCode, portfolio) without inventing or guessing missing URLs.
 */
@Component
public class ResumeLinkProfileMapper {

    private static final Set<String> GITHUB_RESERVED_ROOTS = Set.of(
            "features", "orgs", "topics", "explore", "marketplace", "settings", "login",
            "signup", "sponsors", "about", "pricing", "enterprise", "collections", "events",
            "trending", "issues", "pulls", "notifications", "search", "solutions");

    private static final Set<String> LEETCODE_RESERVED_ROOTS = Set.of(
            "problems", "problemset", "contest", "discuss", "explore", "studyplan",
            "interview", "playground", "submissions", "accounts", "subscribe", "store");

    private static final Set<String> NON_PORTFOLIO_HOST_SUFFIXES = Set.of(
            "linkedin.com",
            "github.com",
            "gitlab.com",
            "bitbucket.org",
            "leetcode.com",
            "hackerrank.com",
            "codeforces.com",
            "codechef.com",
            "geeksforgeeks.org",
            "kaggle.com",
            "coursera.org",
            "udemy.com",
            "edx.org",
            "credly.com",
            "freecodecamp.org",
            "nptel.ac.in",
            "arxiv.org",
            "ieee.org",
            "springer.com",
            "acm.org",
            "doi.org",
            "researchgate.net",
            "scholar.google.com",
            "orcid.org",
            "drive.google.com",
            "docs.google.com",
            "dropbox.com",
            "medium.com",
            "youtube.com",
            "youtu.be",
            "twitter.com",
            "x.com",
            "instagram.com",
            "facebook.com");

    private static final Set<String> PORTFOLIO_HOST_SUFFIXES = Set.of(
            "vercel.app",
            "netlify.app",
            "github.io",
            "pages.dev",
            "web.app",
            "firebaseapp.com",
            "surge.sh",
            "render.com");

    public record MappedResumeLinks(
            ProfileLinksDto extracted,
            List<String> unmatchedLinks,
            int totalExtractedLinksCount) {
    }

    public MappedResumeLinks mapFromReport(StructuralAtsReport report) {
        if (report == null) {
            return new MappedResumeLinks(new ProfileLinksDto(null, null, null, null), List.of(), 0);
        }

        List<ExtractedLink> candidates = collectValidatedLinks(report);
        if (candidates.isEmpty()) {
            return new MappedResumeLinks(new ProfileLinksDto(null, null, null, null), List.of(), 0);
        }

        String linkedinUrl = null;
        boolean linkedinHasProfilePath = false;
        String githubUrl = null;
        String leetcodeUrl = null;
        String portfolioUrl = null;
        int bestPortfolioScore = -1;

        List<ExtractedLink> portfolioCandidates = new ArrayList<>();
        List<String> unmatched = new ArrayList<>();

        for (ExtractedLink link : candidates) {
            URI uri = safeUri(link.url());
            if (uri == null || uri.getHost() == null) {
                continue;
            }
            String host = uri.getHost().toLowerCase(Locale.ROOT);
            List<String> segments = pathSegments(uri.getRawPath());

            if (matchesHost(host, "linkedin.com")) {
                boolean isProfile = segments.size() >= 2 && "in".equalsIgnoreCase(segments.get(0));
                if (isProfile && (!linkedinHasProfilePath || linkedinUrl == null)) {
                    if (linkedinUrl != null && !linkedinUrl.equals(link.url())) {
                        unmatched.add(linkedinUrl);
                    }
                    linkedinUrl = link.url();
                    linkedinHasProfilePath = true;
                } else if (linkedinUrl == null && isAllowedLinkedinFallback(segments)) {
                    linkedinUrl = link.url();
                } else {
                    unmatched.add(link.url());
                }
                continue;
            }

            if (matchesHost(host, "github.com")) {
                // Only map 1-segment GitHub profile URLs (github.com/<handle>); never guess profile from repo URLs
                if (githubUrl == null
                        && segments.size() == 1
                        && !GITHUB_RESERVED_ROOTS.contains(segments.get(0).toLowerCase(Locale.ROOT))) {
                    githubUrl = link.url();
                } else {
                    unmatched.add(link.url());
                }
                continue;
            }

            if (matchesHost(host, "leetcode.com")) {
                boolean isUProfile = segments.size() == 2 && "u".equalsIgnoreCase(segments.get(0));
                boolean isDirectProfile = segments.size() == 1
                        && !LEETCODE_RESERVED_ROOTS.contains(segments.get(0).toLowerCase(Locale.ROOT));
                if (leetcodeUrl == null && (isUProfile || isDirectProfile)) {
                    leetcodeUrl = link.url();
                } else {
                    unmatched.add(link.url());
                }
                continue;
            }

            int portfolioScore = scorePortfolioCandidate(host, segments, link.label());
            if (portfolioScore > 0) {
                portfolioCandidates.add(link);
                if (portfolioScore > bestPortfolioScore) {
                    bestPortfolioScore = portfolioScore;
                    portfolioUrl = link.url();
                }
            } else {
                unmatched.add(link.url());
            }
        }

        for (ExtractedLink pCand : portfolioCandidates) {
            if (!pCand.url().equals(portfolioUrl)) {
                unmatched.add(pCand.url());
            }
        }

        return new MappedResumeLinks(
                new ProfileLinksDto(linkedinUrl, githubUrl, portfolioUrl, leetcodeUrl),
                List.copyOf(unmatched),
                candidates.size());
    }

    public ProfileLinksDto mergeWithExisting(ProfileLinksDto existing, ProfileLinksDto extracted) {
        if (existing == null) {
            return extracted == null ? new ProfileLinksDto(null, null, null, null) : extracted;
        }
        if (extracted == null) {
            return existing;
        }
        return new ProfileLinksDto(
                firstNonBlank(existing.linkedinUrl(), extracted.linkedinUrl()),
                firstNonBlank(existing.githubUrl(), extracted.githubUrl()),
                firstNonBlank(existing.portfolioUrl(), extracted.portfolioUrl()),
                firstNonBlank(existing.leetcodeUrl(), extracted.leetcodeUrl()));
    }

    private List<ExtractedLink> collectValidatedLinks(StructuralAtsReport report) {
        Map<String, ExtractedLink> deduped = new LinkedHashMap<>();

        if (report.extractedLinks() != null) {
            for (ExtractedLink link : report.extractedLinks()) {
                if (link == null || link.url() == null) {
                    continue;
                }
                Optional<String> valid = ResumeLinkNormalizer.normalizeAndValidate(link.url());
                if (valid.isPresent()) {
                    String normalizedUrl = valid.get();
                    deduped.putIfAbsent(normalizedUrl.toLowerCase(Locale.ROOT), new ExtractedLink(
                            normalizedUrl,
                            link.label(),
                            link.source() == null ? LinkSource.PLAIN_TEXT : link.source(),
                            link.pageNumber(),
                            link.rect()));
                }
            }
        }

        // Backward compatibility for resumes persisted before structured extractedLinks existed
        if (deduped.isEmpty() && report.detectedLinks() != null) {
            for (String raw : report.detectedLinks()) {
                Optional<String> valid = ResumeLinkNormalizer.normalizeAndValidate(raw);
                if (valid.isPresent()) {
                    String normalizedUrl = valid.get();
                    deduped.putIfAbsent(normalizedUrl.toLowerCase(Locale.ROOT), new ExtractedLink(
                            normalizedUrl, null, LinkSource.PLAIN_TEXT, null, null));
                }
            }
        }

        return List.copyOf(deduped.values());
    }

    private int scorePortfolioCandidate(String host, List<String> segments, String label) {
        for (String excluded : NON_PORTFOLIO_HOST_SUFFIXES) {
            if (matchesHost(host, excluded)) {
                return 0;
            }
        }
        String lowerLabel = label == null ? "" : label.toLowerCase(Locale.ROOT);
        if (lowerLabel.contains("certificate")
                || lowerLabel.contains("cert")
                || lowerLabel.contains("paper")
                || lowerLabel.contains("publication")
                || lowerLabel.contains("thesis")
                || lowerLabel.contains("demo")) {
            return 0;
        }

        int score = 0;
        if (lowerLabel.contains("portfolio") || lowerLabel.contains("website") || lowerLabel.contains("personal")) {
            score += 4;
        }
        for (String suffix : PORTFOLIO_HOST_SUFFIXES) {
            if (matchesHost(host, suffix)) {
                score += 3;
                break;
            }
        }
        if (segments.isEmpty()) {
            score += 2;
        }
        return score;
    }

    private boolean isAllowedLinkedinFallback(List<String> segments) {
        if (segments.isEmpty()) {
            return false;
        }
        String first = segments.get(0).toLowerCase(Locale.ROOT);
        return !"company".equals(first) && !"jobs".equals(first) && !"school".equals(first) && !"feed".equals(first);
    }

    private static boolean matchesHost(String host, String domain) {
        return host.equals(domain) || host.endsWith("." + domain);
    }

    private static URI safeUri(String url) {
        try {
            return URI.create(url);
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }

    private static List<String> pathSegments(String rawPath) {
        if (rawPath == null || rawPath.isBlank() || "/".equals(rawPath)) {
            return List.of();
        }
        List<String> segments = new ArrayList<>();
        for (String part : rawPath.split("/")) {
            if (!part.isBlank()) {
                segments.add(part);
            }
        }
        return segments;
    }

    private static String firstNonBlank(String primary, String fallback) {
        return (primary != null && !primary.isBlank()) ? primary : fallback;
    }
}
