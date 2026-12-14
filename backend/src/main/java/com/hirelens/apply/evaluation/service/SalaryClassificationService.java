package com.hirelens.apply.evaluation.service;

import com.hirelens.apply.discovery.model.DiscoveredJob;
import com.hirelens.apply.evaluation.model.SalaryClassification;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;

/**
 * 100% deterministic 5-state compensation classifier over discovered job compensation snippets
 * and job description text. Never infers that undisclosed compensation meets the minimum target
 * and never silently FX-converts foreign currencies into Indian LPA.
 */
@Service
public class SalaryClassificationService {

    public static final double DEFAULT_MIN_TARGET_INR_LPA = 10.0;
    private static final double MIN_SANE_LPA = 0.5;
    private static final double MAX_SANE_LPA = 250.0;

    // Matches: "₹10 - 14 LPA", "12 LPA", "10.5 L.P.A.", "INR 10L - 15L", "10 to 14 lakhs per annum"
    private static final Pattern INR_LPA_PATTERN = Pattern.compile(
            "(?i)(?:(?:₹|rs\\.?|inr)\\s*)?(\\d{1,3}(?:\\.\\d{1,2})?)\\s*(?:(?:l|lpa|l\\.p\\.a\\.|lakhs?|lacs?)\\s*)?(?:(?:-|–|—|\\bto\\b)\\s*(?:(?:₹|rs\\.?|inr)\\s*)?(\\d{1,3}(?:\\.\\d{1,2})?)\\s*)?(?:lpa\\b|l\\.p\\.a\\.?|lakhs?\\s*(?:per\\s+(?:annum|year)|p\\.?a\\.?)|lacs?\\s*(?:per\\s+(?:annum|year)|p\\.?a\\.?)|l\\b(?=\\s*(?:-|–|—|to|p\\.?a\\.?|per\\s+annum|ctc|inr|$|\\)|,|\\.))|lakhs?\\b(?=\\s*(?:ctc|fixed|base|package|salary|compensation|p\\.?a\\.?|per\\s+annum|$|\\)|,|\\.)))");

    // Matches: "12,00,000 INR/annum", "₹10,00,000 - ₹14,00,000 per annum", "INR 1200000 p.a."
    private static final Pattern INR_ANNUAL_ABSOLUTE_PATTERN = Pattern.compile(
            "(?i)(?:₹|rs\\.?|inr)\\s*(\\d{1,2},\\d{2},\\d{3}|\\d{6,8})(?:\\s*(?:-|–|—|\\bto\\b)\\s*(?:₹|rs\\.?|inr)?\\s*(\\d{1,2},\\d{2},\\d{3}|\\d{6,8}))?\\s*(?:per\\s+(?:annum|year)|/\\s*(?:year|yr|annum)|p\\.?a\\.?|inr\\s*/\\s*(?:annum|year)|annual|ctc)?");

    // Matches absolute rupees with trailing INR/annum: "12,00,000 INR/annum"
    private static final Pattern INR_ANNUAL_TRAILING_PATTERN = Pattern.compile(
            "(?i)(\\d{1,2},\\d{2},\\d{3}|\\d{6,8})(?:\\s*(?:-|–|—|\\bto\\b)\\s*(\\d{1,2},\\d{2},\\d{3}|\\d{6,8}))?\\s*(?:inr|rs\\.?|₹)\\s*(?:/\\s*(?:annum|year|yr)|per\\s+(?:annum|year)|p\\.?a\\.?)");

    // Matches explicitly labeled monthly INR: "₹90,000/month", "INR 85k - 100k per month", "Rs. 90,000 pm"
    private static final Pattern INR_MONTHLY_PATTERN = Pattern.compile(
            "(?i)(?:₹|rs\\.?|inr)\\s*(\\d[\\d,]*(?:\\.\\d+)?)(k)?(?:\\s*(?:-|–|—|\\bto\\b)\\s*(?:₹|rs\\.?|inr)?\\s*(\\d[\\d,]*(?:\\.\\d+)?)(k)?)?\\s*(?:/\\s*(?:month|mo)|per\\s+month|monthly|p\\.?m\\.?)\\b");

    // Matches foreign currency figures: "$120k", "$100,000 - $130,000 USD", "USD 90k", "£60,000", "€70,000"
    private static final Pattern FOREIGN_CURRENCY_PATTERN = Pattern.compile(
            "(?i)(?:\\$|usd\\s*|€|eur\\s*|£|gbp\\s*)(\\d[\\d,]*(?:\\.\\d+)?\\s*k?)(?:\\s*(?:-|–|—|\\bto\\b)\\s*(?:\\$|usd\\s*|€|eur\\s*|£|gbp\\s*)?(\\d[\\d,]*(?:\\.\\d+)?\\s*k?))?(?:\\s*(?:usd|eur|gbp|per\\s+(?:year|annum|month|hour)|/\\s*(?:yr|year|mo|hr)))?");

    private static final Pattern STIPEND_OR_INTERN_MONTHLY_CONTEXT = Pattern.compile(
            "(?i)\\b(?:stipend|intern\\s+pay|internship\\s+compensation)\\b|\\b(?:intern|internship)\\b[^.\\n]{0,45}(?:/\\s*mo(?:nth)?|per\\s+month|monthly|p\\.?m\\.?)");

    private static final Pattern MONTHLY_MARKER = Pattern.compile(
            "(?i)(?:/\\s*(?:month|mo)|per\\s+month|monthly|p\\.?m\\.?)\\b");

    public record SalaryEvaluationResult(
            SalaryClassification classification,
            Double parsedMinInrLpa,
            Double parsedMaxInrLpa,
            List<String> evidenceSnippets,
            String explanation) {
    }

    private record ParsedBand(double minLpa, double maxLpa, String evidence) {
    }

    public SalaryEvaluationResult classify(DiscoveredJob job, Double minTargetInrLpa) {
        double targetMin = (minTargetInrLpa == null || minTargetInrLpa <= 0.0)
                ? DEFAULT_MIN_TARGET_INR_LPA
                : minTargetInrLpa;

        List<String> lines = collectCandidateLines(job);
        if (lines.isEmpty()) {
            return undisclosedResult(targetMin);
        }

        List<ParsedBand> inrBands = new ArrayList<>();
        Set<String> evidenceSet = new LinkedHashSet<>();
        Set<String> stipendEvidence = new LinkedHashSet<>();
        Set<String> foreignEvidence = new LinkedHashSet<>();

        for (String line : lines) {
            boolean isStipendLine = STIPEND_OR_INTERN_MONTHLY_CONTEXT.matcher(line).find();

            // 1. Check INR monthly first so monthly lines aren't misparsed as annual absolute rupees
            Matcher monthlyMatcher = INR_MONTHLY_PATTERN.matcher(line);
            boolean matchedMonthly = false;
            while (monthlyMatcher.find()) {
                matchedMonthly = true;
                String quote = trimQuote(monthlyMatcher.group(0));
                if (isStipendLine) {
                    stipendEvidence.add(trimQuote(line));
                    continue;
                }
                Double minMonthly = parseNumberWithOptionalK(monthlyMatcher.group(1), monthlyMatcher.group(2));
                Double maxMonthly = monthlyMatcher.group(3) != null
                        ? parseNumberWithOptionalK(monthlyMatcher.group(3), monthlyMatcher.group(4))
                        : minMonthly;
                if (minMonthly != null && maxMonthly != null && minMonthly >= 5_000 && maxMonthly <= 2_500_000) {
                    double minLpa = round2((Math.min(minMonthly, maxMonthly) * 12.0) / 100_000.0);
                    double maxLpa = round2((Math.max(minMonthly, maxMonthly) * 12.0) / 100_000.0);
                    if (isSaneLpa(minLpa) && isSaneLpa(maxLpa)) {
                        inrBands.add(new ParsedBand(minLpa, maxLpa, quote));
                        evidenceSet.add(quote);
                    }
                }
            }

            // 2. Check INR LPA expressions (e.g., "₹10–14 LPA", "12 LPA", "INR 10L - 15L")
            Matcher lpaMatcher = INR_LPA_PATTERN.matcher(line);
            while (lpaMatcher.find()) {
                String matchText = lpaMatcher.group(0);
                // Ignore if matched only a lone "L" without currency or range context
                if (!hasValidLpaUnit(matchText)) {
                    continue;
                }
                Double v1 = parseDoubleSafe(lpaMatcher.group(1));
                Double v2 = lpaMatcher.group(2) != null ? parseDoubleSafe(lpaMatcher.group(2)) : v1;
                if (v1 != null && v2 != null) {
                    double minLpa = round2(Math.min(v1, v2));
                    double maxLpa = round2(Math.max(v1, v2));
                    if (isSaneLpa(minLpa) && isSaneLpa(maxLpa)) {
                        String quote = trimQuote(matchText);
                        inrBands.add(new ParsedBand(minLpa, maxLpa, quote));
                        evidenceSet.add(quote);
                    }
                }
            }

            // 3. Check absolute annual INR rupees (only if line didn't already match monthly)
            if (!matchedMonthly && !MONTHLY_MARKER.matcher(line).find()) {
                extractAbsoluteAnnualInr(INR_ANNUAL_ABSOLUTE_PATTERN, line, isStipendLine, inrBands, evidenceSet, stipendEvidence);
                extractAbsoluteAnnualInr(INR_ANNUAL_TRAILING_PATTERN, line, isStipendLine, inrBands, evidenceSet, stipendEvidence);
            }

            // 4. Check foreign currency expressions
            Matcher foreignMatcher = FOREIGN_CURRENCY_PATTERN.matcher(line);
            while (foreignMatcher.find()) {
                String quote = trimQuote(foreignMatcher.group(0));
                if (quote.length() >= 3) {
                    foreignEvidence.add(quote);
                }
            }
        }

        // Deduplicate identical (minLpa, maxLpa) bands
        List<ParsedBand> uniqueBands = deduplicateBands(inrBands);

        if (uniqueBands.isEmpty()) {
            if (!stipendEvidence.isEmpty()) {
                return new SalaryEvaluationResult(
                        SalaryClassification.CONFLICTING_OR_UNVERIFIED,
                        null,
                        null,
                        List.copyOf(stipendEvidence),
                        "Detected internship stipend rather than full-time annual INR CTC; requires manual verification.");
            }
            if (!foreignEvidence.isEmpty()) {
                return new SalaryEvaluationResult(
                        SalaryClassification.CONFLICTING_OR_UNVERIFIED,
                        null,
                        null,
                        List.copyOf(foreignEvidence),
                        "Detected non-INR currency compensation without India-localized INR CTC; requires manual verification.");
            }
            return undisclosedResult(targetMin);
        }

        // Detect conflicting distinct INR bands
        if (uniqueBands.size() > 1 && hasConflictingBands(uniqueBands, targetMin)) {
            return new SalaryEvaluationResult(
                    SalaryClassification.CONFLICTING_OR_UNVERIFIED,
                    null,
                    null,
                    List.copyOf(evidenceSet),
                    "Multiple conflicting INR compensation figures were found in the posting; requires manual verification.");
        }

        ParsedBand resolved = uniqueBands.get(0);
        double minLpa = resolved.minLpa();
        double maxLpa = resolved.maxLpa();
        List<String> evidence = List.copyOf(evidenceSet);

        if (minLpa >= targetMin) {
            return new SalaryEvaluationResult(
                    SalaryClassification.VERIFIED_AT_OR_ABOVE_MINIMUM,
                    minLpa,
                    maxLpa,
                    evidence,
                    String.format(Locale.ROOT,
                            "Verified INR compensation (%.1f–%.1f LPA) meets or exceeds minimum target of %.1f LPA.",
                            minLpa, maxLpa, targetMin));
        }

        if (maxLpa >= targetMin) {
            return new SalaryEvaluationResult(
                    SalaryClassification.RANGE_OVERLAPS_MINIMUM,
                    minLpa,
                    maxLpa,
                    evidence,
                    String.format(Locale.ROOT,
                            "Compensation range (%.1f–%.1f LPA) overlaps minimum target of %.1f LPA; confirm exact band.",
                            minLpa, maxLpa, targetMin));
        }

        return new SalaryEvaluationResult(
                SalaryClassification.BELOW_MINIMUM,
                minLpa,
                maxLpa,
                evidence,
                String.format(Locale.ROOT,
                        "Parsed INR compensation (%.1f–%.1f LPA) is below minimum target of %.1f LPA.",
                        minLpa, maxLpa, targetMin));
    }

    private void extractAbsoluteAnnualInr(
            Pattern pattern,
            String line,
            boolean isStipendLine,
            List<ParsedBand> inrBands,
            Set<String> evidenceSet,
            Set<String> stipendEvidence) {
        Matcher matcher = pattern.matcher(line);
        while (matcher.find()) {
            String quote = trimQuote(matcher.group(0));
            if (isStipendLine) {
                stipendEvidence.add(trimQuote(line));
                continue;
            }
            Double v1 = parseDoubleSafe(matcher.group(1));
            Double v2 = matcher.group(2) != null ? parseDoubleSafe(matcher.group(2)) : v1;
            if (v1 != null && v2 != null && v1 >= 50_000 && v2 <= 25_000_000) {
                double minLpa = round2(Math.min(v1, v2) / 100_000.0);
                double maxLpa = round2(Math.max(v1, v2) / 100_000.0);
                if (isSaneLpa(minLpa) && isSaneLpa(maxLpa)) {
                    inrBands.add(new ParsedBand(minLpa, maxLpa, quote));
                    evidenceSet.add(quote);
                }
            }
        }
    }

    private static List<String> collectCandidateLines(DiscoveredJob job) {
        Set<String> lines = new LinkedHashSet<>();
        if (job == null) {
            return List.of();
        }
        if (job.getCompensationRawSnippets() != null) {
            for (String snippet : job.getCompensationRawSnippets()) {
                if (snippet != null && !snippet.isBlank()) {
                    lines.add(snippet.trim());
                }
            }
        }
        if (job.getDescriptionText() != null && !job.getDescriptionText().isBlank()) {
            for (String rawLine : job.getDescriptionText().split("[\\r\\n]+")) {
                String trimmed = rawLine.trim();
                if (!trimmed.isEmpty()) {
                    lines.add(trimmed);
                }
            }
        }
        return List.copyOf(lines);
    }

    private static List<ParsedBand> deduplicateBands(List<ParsedBand> rawBands) {
        List<ParsedBand> unique = new ArrayList<>();
        for (ParsedBand band : rawBands) {
            boolean duplicate = unique.stream().anyMatch(
                    b -> Math.abs(b.minLpa() - band.minLpa()) < 0.05
                            && Math.abs(b.maxLpa() - band.maxLpa()) < 0.05);
            if (!duplicate) {
                unique.add(band);
            }
        }
        return unique;
    }

    private static boolean hasConflictingBands(List<ParsedBand> bands, double targetMin) {
        SalaryClassification firstClass = classifyBand(bands.get(0), targetMin);
        for (int i = 1; i < bands.size(); i++) {
            ParsedBand other = bands.get(i);
            if (classifyBand(other, targetMin) != firstClass) {
                return true;
            }
            // Even within the same bucket, wildly divergent bands (> 25% min diff) indicate conflicting quotes
            if (Math.abs(other.minLpa() - bands.get(0).minLpa()) > Math.max(1.5, bands.get(0).minLpa() * 0.25)) {
                return true;
            }
        }
        return false;
    }

    private static SalaryClassification classifyBand(ParsedBand band, double targetMin) {
        if (band.minLpa() >= targetMin) {
            return SalaryClassification.VERIFIED_AT_OR_ABOVE_MINIMUM;
        }
        if (band.maxLpa() >= targetMin) {
            return SalaryClassification.RANGE_OVERLAPS_MINIMUM;
        }
        return SalaryClassification.BELOW_MINIMUM;
    }

    private static SalaryEvaluationResult undisclosedResult(double targetMin) {
        return new SalaryEvaluationResult(
                SalaryClassification.UNDISCLOSED,
                null,
                null,
                List.of(),
                String.format(Locale.ROOT,
                        "Compensation is not disclosed in the posting. Placed in separate Manual Review group (not inferred as >= %.1f LPA and not disqualified).",
                        targetMin));
    }

    private static boolean hasValidLpaUnit(String matchText) {
        String lower = matchText.toLowerCase(Locale.ROOT);
        if (lower.contains("lpa") || lower.contains("l.p.a") || lower.contains("lakh") || lower.contains("lac")) {
            return true;
        }
        // Short "L" notation (e.g., "INR 10L - 15L") requires currency prefix or explicit "p.a."/"ctc"
        return lower.contains("inr") || lower.contains("₹") || lower.contains("rs")
                || lower.contains("ctc") || lower.contains("p.a");
    }

    private static Double parseNumberWithOptionalK(String numStr, String kFlag) {
        Double val = parseDoubleSafe(numStr);
        if (val == null) {
            return null;
        }
        if (kFlag != null && !kFlag.isBlank()) {
            return val * 1_000.0;
        }
        return val;
    }

    private static Double parseDoubleSafe(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return Double.parseDouble(raw.replace(",", "").trim());
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private static boolean isSaneLpa(double lpa) {
        return !Double.isNaN(lpa) && !Double.isInfinite(lpa) && lpa >= MIN_SANE_LPA && lpa <= MAX_SANE_LPA;
    }

    private static double round2(double value) {
        return Math.round(value * 100.0) / 100.0;
    }

    private static String trimQuote(String raw) {
        String cleaned = raw == null ? "" : raw.replaceAll("\\s+", " ").trim();
        return cleaned.length() > 160 ? cleaned.substring(0, 160).trim() : cleaned;
    }
}
