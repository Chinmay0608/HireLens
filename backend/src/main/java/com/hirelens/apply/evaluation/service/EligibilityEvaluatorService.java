package com.hirelens.apply.evaluation.service;

import com.hirelens.apply.discovery.model.DiscoveredJob;
import com.hirelens.apply.evaluation.model.EligibilityReason;
import com.hirelens.apply.evaluation.model.EligibilityStatus;
import com.hirelens.apply.profile.model.EligibilityPolicy;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;

/**
 * Deterministic per-user job eligibility evaluator checking excluded role keywords,
 * graduation batch compatibility, experience window + fresher override, and India/international
 * remote & relocation rules.
 */
@Service
public class EligibilityEvaluatorService {

    private static final Pattern BATCH_YEAR_MENTION = Pattern.compile(
            "(?i)(?:(?:class|batch|graduating(?:\\s+year)?|pass[- ]?out|passout|graduates?|cohort)\\s*(?:of|in|:|=|-)?\\s*(202\\d|203\\d)|\\b(202\\d|203\\d)\\s*(?:batch|graduates?|pass[- ]?outs?|passouts?|cohort|only)\\b)");

    private static final Pattern INTERNSHIP_TITLE = Pattern.compile(
            "(?i)\\b(?:intern|internship|co[- ]?op|apprentice|trainee)\\b");

    private static final Pattern IMMEDIATE_DEGREE_LOCK = Pattern.compile(
            "(?i)\\b(?:immediate\\s+joiners?\\s+only|degree\\s+in\\s+hand\\s+required|must\\s+have\\s+already\\s+graduated|no\\s+pursuing\\s+students)\\b");

    private static final Pattern EXPERIENCE_RANGE = Pattern.compile(
            "(?i)\\b(\\d+(?:\\.\\d+)?)\\s*(?:-|–|—|\\bto\\b)\\s*(\\d+(?:\\.\\d+)?)\\s*\\+?\\s*(?:years?|yrs?|yoe)\\b");

    private static final Pattern EXPERIENCE_MIN_OR_PLUS = Pattern.compile(
            "(?i)(?:\\b(?:min(?:imum)?|at\\s+least)\\s+(?:of\\s+)?(\\d+(?:\\.\\d+)?)\\s*\\+?\\s*(?:years?|yrs?|yoe)\\b|\\b(\\d+(?:\\.\\d+)?)\\s*\\+\\s*(?:years?|yrs?|yoe)\\b|\\b(\\d+(?:\\.\\d+)?)\\s*(?:years?|yrs?)\\s+of\\s+(?:relevant\\s+|professional\\s+|industry\\s+|software\\s+)?experience\\b)");

    private static final Pattern EXPLICIT_FRESHER_OVERRIDE = Pattern.compile(
            "(?i)\\b(?:freshers?\\s+(?:are\\s+)?(?:welcome|eligible|encouraged|can\\s+apply)|(?:new|recent|university|college)\\s+graduates?\\s*(?:are\\s+)?(?:welcome|eligible|invited|encouraged)?|no\\s+prior\\s+experience\\s+required|0\\s*(?:-|–|to)?\\s*\\d*\\s*(?:years?|yrs?|yoe)|entry[- ]level|campus\\s+hire)\\b");

    private static final List<String> DEFAULT_INDIA_HUBS = List.of(
            "india", "bengaluru", "bangalore", "hyderabad", "pune", "delhi", "ncr",
            "gurgaon", "gurugram", "noida", "mumbai", "chennai", "jaipur", "kolkata",
            "ahmedabad", "kochi", "indore", "coimbatore", "thiruvananthapuram", "secunderabad");

    private static final List<String> FOREIGN_REMOTE_EXCLUSIONS = List.of(
            "us remote", "usa remote", "remote - us", "remote (us)", "remote, us",
            "remote - usa", "remote - united states", "united states remote",
            "remote - north america", "north america remote",
            "emea remote", "remote - emea", "europe remote", "remote - europe", "eu remote", "remote - eu",
            "uk remote", "remote - uk", "united kingdom remote",
            "canada remote", "remote - canada", "germany remote", "australia remote",
            "latam remote", "remote - latam", "singapore remote");

    private static final Pattern GLOBAL_REMOTE_PATTERN = Pattern.compile(
            "(?i)\\b(?:global\\s+remote|remote\\s*[-–—(, ]*\\s*global|worldwide\\s+remote|remote\\s*[-–—(, ]*\\s*worldwide|anywhere|apac\\s*[-–— ]*remote|remote\\s*[-–—(, ]*\\s*apac|distributed)\\b");

    private static final Pattern EXPLICIT_INDIA_REMOTE_PERMISSION = Pattern.compile(
            "(?i)\\b(?:hiring\\s+in\\s+india|open\\s+to\\s+(?:candidates\\s+)?(?:in|from)\\s+india|india[- ]based\\s+(?:employees?|candidates?|engineers?)|work\\s+from\\s+(?:anywhere\\s+in\\s+)?india|residents?\\s+of\\s+india|worldwide\\s+including\\s+india|india\\s+eor|remote\\s*[-–—(, ]*\\s*india|india\\s*[-–—(, ]*\\s*remote)\\b");

    private static final Pattern FOREIGN_WORK_AUTH_LOCK = Pattern.compile(
            "(?i)\\b(?:u\\.?s\\.?\\s+citizenship\\s+(?:is\\s+)?required|u\\.?s\\.?\\s+citizen\\s+only|active\\s+(?:secret|top\\s+secret|ts/sci)\\s+security\\s+clearance|security\\s+clearance\\s+(?:is\\s+)?required|must\\s+be\\s+(?:legally\\s+)?authorized\\s+to\\s+work\\s+in\\s+the\\s+(?:u\\.?s\\.?|united\\s+states)|work\\s+authorization\\s+in\\s+(?:the\\s+)?(?:uk|united\\s+kingdom|germany|canada|eu)\\s+required)\\b");

    public record EligibilityEvaluationResult(
            EligibilityStatus status,
            List<EligibilityReason> reasons) {
    }

    public EligibilityEvaluationResult evaluate(DiscoveredJob job, EligibilityPolicy policy) {
        EligibilityPolicy effectivePolicy = policy == null ? new EligibilityPolicy() : policy;
        List<EligibilityReason> reasons = new ArrayList<>();
        boolean hardDisqualified = false;
        boolean needsManualReview = false;

        String title = safe(job.getTitle());
        String description = safe(job.getDescriptionText());
        String combinedText = (title + "\n" + description).trim();
        String locationCombined = buildCombinedLocation(job);

        // 1. Excluded role keywords
        for (String kw : effectivePolicy.getExcludedRoleKeywords()) {
            if (kw == null || kw.isBlank()) {
                continue;
            }
            Pattern kwPattern = Pattern.compile("(?i)(?<![A-Za-z0-9])" + Pattern.quote(kw.trim()) + "(?![A-Za-z0-9])");
            if (kwPattern.matcher(title).find()) {
                hardDisqualified = true;
                reasons.add(new EligibilityReason(
                        "EXCLUDED_ROLE_KEYWORD",
                        "Job title matches excluded keyword '" + kw.trim() + "'."));
                break;
            }
        }

        // 2. Graduation batch compatibility
        Integer targetGradYear = effectivePolicy.getTargetGraduationYear();
        if (targetGradYear != null) {
            Set<Integer> mentionedBatchYears = extractBatchYears(combinedText);
            if (mentionedBatchYears.contains(targetGradYear)) {
                reasons.add(new EligibilityReason(
                        "BATCH_" + targetGradYear + "_MATCH",
                        "Posting explicitly mentions graduation batch " + targetGradYear + "."));
            } else if (!mentionedBatchYears.isEmpty()) {
                boolean hasOlderLock = mentionedBatchYears.stream().allMatch(y -> y < targetGradYear);
                if (hasOlderLock) {
                    hardDisqualified = true;
                    reasons.add(new EligibilityReason(
                            "PAST_BATCH_EXCLUDED",
                            "Posting restricts eligibility to earlier graduation batch(es): " + mentionedBatchYears + "."));
                }
            }
            boolean isIntern = INTERNSHIP_TITLE.matcher(title).find();
            if (!isIntern && IMMEDIATE_DEGREE_LOCK.matcher(description).find()) {
                hardDisqualified = true;
                reasons.add(new EligibilityReason(
                        "IMMEDIATE_DEGREE_REQUIRED",
                        "Full-time posting requires immediate joining with completed degree in hand."));
            }
        }

        // 3. Experience window check (with optional explicit fresher override)
        double maxExpAllowed = effectivePolicy.getMaxExperienceYears();
        Double minRequiredExp = extractLowestMinimumExperienceRequired(description);
        if (minRequiredExp == null) {
            reasons.add(new EligibilityReason(
                    "EXPERIENCE_WINDOW_MATCH",
                    "No prohibitive minimum experience requirement detected."));
        } else if (minRequiredExp <= maxExpAllowed) {
            reasons.add(new EligibilityReason(
                    "EXPERIENCE_WINDOW_MATCH",
                    String.format(Locale.ROOT,
                            "Minimum required experience (%.1f yr) fits within configured maximum (%.1f yr).",
                            minRequiredExp, maxExpAllowed)));
        } else {
            boolean targetBatchMentioned = targetGradYear != null && extractBatchYears(combinedText).contains(targetGradYear);
            boolean hasFresherOverride = effectivePolicy.isAllowExplicitFresherOverride()
                    && (EXPLICIT_FRESHER_OVERRIDE.matcher(combinedText).find() || targetBatchMentioned);
            if (hasFresherOverride) {
                reasons.add(new EligibilityReason(
                        "EXPERIENCE_FRESHER_OVERRIDE",
                        String.format(Locale.ROOT,
                                "Posting mentions %.1f+ yr experience but explicitly welcomes freshers/new grads/target batch.",
                                minRequiredExp)));
            } else {
                hardDisqualified = true;
                reasons.add(new EligibilityReason(
                        "EXPERIENCE_EXCEEDS_MAX",
                        String.format(Locale.ROOT,
                                "Posting requires at least %.1f years of experience (configured max: %.1f years).",
                                minRequiredExp, maxExpAllowed)));
            }
        }

        // 4. Location, Relocation & International Remote rules
        LocationOutcome locOutcome = evaluateLocation(job, locationCombined, description, effectivePolicy);
        reasons.add(locOutcome.reason());
        if (locOutcome.status() == EligibilityStatus.INELIGIBLE) {
            hardDisqualified = true;
        } else if (locOutcome.status() == EligibilityStatus.NEEDS_MANUAL_REVIEW) {
            needsManualReview = true;
        }

        EligibilityStatus finalStatus = hardDisqualified
                ? EligibilityStatus.INELIGIBLE
                : (needsManualReview ? EligibilityStatus.NEEDS_MANUAL_REVIEW : EligibilityStatus.ELIGIBLE);

        return new EligibilityEvaluationResult(finalStatus, List.copyOf(reasons));
    }

    private LocationOutcome evaluateLocation(
            DiscoveredJob job,
            String locationCombined,
            String description,
            EligibilityPolicy policy) {
        String locLower = locationCombined.toLowerCase(Locale.ROOT);
        boolean mentionsIndiaInLocation = mentionsIndiaLocation(locLower, policy.getPreferredIndianCities());
        boolean isRemote = job.isRemoteClaimed()
                || "REMOTE".equalsIgnoreCase(job.getWorkplaceType())
                || locLower.contains("remote")
                || locLower.contains("wfh")
                || locLower.contains("work from home");

        // Foreign citizenship / work-auth lock without India location
        if (!mentionsIndiaInLocation && FOREIGN_WORK_AUTH_LOCK.matcher(description).find()
                && !EXPLICIT_INDIA_REMOTE_PERMISSION.matcher(description).find()) {
            return new LocationOutcome(
                    EligibilityStatus.INELIGIBLE,
                    new EligibilityReason(
                            "FOREIGN_WORK_AUTH_EXCLUDED",
                            "Posting requires non-Indian citizenship, security clearance, or foreign work authorization."));
        }

        // Explicit foreign-only remote restriction (e.g. "US Remote", "Remote - EMEA")
        if (!mentionsIndiaInLocation && isExplicitForeignRemote(locLower)) {
            return new LocationOutcome(
                    EligibilityStatus.INELIGIBLE,
                    new EligibilityReason(
                            "FOREIGN_REMOTE_EXCLUDED",
                            "Remote role is restricted to a non-Indian region ('" + locationCombined + "')."));
        }

        // India Remote
        if (mentionsIndiaInLocation && isRemote) {
            if (policy.isIndiaRemoteEligible()) {
                return new LocationOutcome(
                        EligibilityStatus.ELIGIBLE,
                        new EligibilityReason("INDIA_REMOTE_MATCH", "India remote role matches candidate policy."));
            }
            return new LocationOutcome(
                    EligibilityStatus.INELIGIBLE,
                    new EligibilityReason("INDIA_REMOTE_DISABLED", "India remote eligibility is disabled in policy."));
        }

        // On-site / Hybrid in India
        if (mentionsIndiaInLocation) {
            boolean matchesPreferredCity = matchesAnyCity(locLower, policy.getPreferredIndianCities());
            if (policy.isWillingToRelocateIndia() || matchesPreferredCity) {
                return new LocationOutcome(
                        EligibilityStatus.ELIGIBLE,
                        new EligibilityReason(
                                "INDIA_LOCATION_MATCH",
                                "Indian location ('" + locationCombined + "') matches relocation/hub preferences."));
            }
            return new LocationOutcome(
                    EligibilityStatus.NEEDS_MANUAL_REVIEW,
                    new EligibilityReason(
                            "INDIA_CITY_NOT_IN_PREFERRED_LIST",
                            "Location '" + locationCombined + "' is outside preferred cities and relocation is disabled."));
        }

        // Global / International Remote without explicit India in location string
        if (isRemote || GLOBAL_REMOTE_PATTERN.matcher(locationCombined).find()) {
            if (!policy.isAllowInternationalRemoteOnlyWhenIndiaExplicit()) {
                return new LocationOutcome(
                        EligibilityStatus.ELIGIBLE,
                        new EligibilityReason("INTERNATIONAL_REMOTE_ALLOWED", "International remote role allowed by policy."));
            }
            if (EXPLICIT_INDIA_REMOTE_PERMISSION.matcher(description).find()) {
                return new LocationOutcome(
                        EligibilityStatus.ELIGIBLE,
                        new EligibilityReason(
                                "INTERNATIONAL_REMOTE_INDIA_CONFIRMED",
                                "International remote posting explicitly permits India-based employees."));
            }
            return new LocationOutcome(
                    EligibilityStatus.NEEDS_MANUAL_REVIEW,
                    new EligibilityReason(
                            "INTERNATIONAL_REMOTE_UNVERIFIED",
                            "Global/international remote role ('" + locationCombined
                                    + "') does not explicitly confirm hiring India-based employees."));
        }

        // Non-India on-site location
        return new LocationOutcome(
                EligibilityStatus.INELIGIBLE,
                new EligibilityReason(
                        "NON_INDIA_LOCATION_EXCLUDED",
                        "Location '" + locationCombined + "' is outside India and not an eligible remote role."));
    }

    private static Set<Integer> extractBatchYears(String text) {
        Set<Integer> years = new LinkedHashSet<>();
        Matcher matcher = BATCH_YEAR_MENTION.matcher(text);
        while (matcher.find()) {
            String yStr = matcher.group(1) != null ? matcher.group(1) : matcher.group(2);
            if (yStr != null) {
                try {
                    years.add(Integer.parseInt(yStr));
                } catch (NumberFormatException ignored) {
                }
            }
        }
        return years;
    }

    /**
     * Extracts the minimum experience requirement stated in the JD.
     * When multiple experience statements appear (e.g. "0-2 years" AND "1+ years"),
     * uses the lowest stated minimum so entry-level ranges starting at 0 are respected.
     */
    private static Double extractLowestMinimumExperienceRequired(String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        Double lowestMin = null;

        Matcher rangeMatcher = EXPERIENCE_RANGE.matcher(text);
        while (rangeMatcher.find()) {
            Double minVal = parseDoubleSafe(rangeMatcher.group(1));
            if (minVal != null && minVal <= 30.0) {
                lowestMin = lowestMin == null ? minVal : Math.min(lowestMin, minVal);
            }
        }

        Matcher minPlusMatcher = EXPERIENCE_MIN_OR_PLUS.matcher(text);
        while (minPlusMatcher.find()) {
            String raw = minPlusMatcher.group(1) != null
                    ? minPlusMatcher.group(1)
                    : (minPlusMatcher.group(2) != null ? minPlusMatcher.group(2) : minPlusMatcher.group(3));
            Double val = parseDoubleSafe(raw);
            if (val != null && val <= 30.0) {
                lowestMin = lowestMin == null ? val : Math.min(lowestMin, val);
            }
        }

        return lowestMin;
    }

    private static boolean isExplicitForeignRemote(String locLower) {
        for (String ex : FOREIGN_REMOTE_EXCLUSIONS) {
            if (locLower.contains(ex)) {
                return true;
            }
        }
        return false;
    }

    private static boolean mentionsIndiaLocation(String locLower, List<String> preferredCities) {
        for (String hub : DEFAULT_INDIA_HUBS) {
            if (locLower.contains(hub)) {
                return true;
            }
        }
        return matchesAnyCity(locLower, preferredCities);
    }

    private static boolean matchesAnyCity(String locLower, List<String> cities) {
        if (cities == null || cities.isEmpty()) {
            return false;
        }
        for (String city : cities) {
            if (city != null && !city.isBlank() && locLower.contains(city.trim().toLowerCase(Locale.ROOT))) {
                return true;
            }
        }
        return false;
    }

    private static String buildCombinedLocation(DiscoveredJob job) {
        List<String> parts = new ArrayList<>();
        if (job.getLocationRaw() != null && !job.getLocationRaw().isBlank()) {
            parts.add(job.getLocationRaw().trim());
        }
        if (job.getLocations() != null) {
            for (String loc : job.getLocations()) {
                if (loc != null && !loc.isBlank() && !parts.contains(loc.trim())) {
                    parts.add(loc.trim());
                }
            }
        }
        return parts.isEmpty() ? "Unknown" : String.join(" | ", parts);
    }

    private static Double parseDoubleSafe(String raw) {
        if (raw == null) {
            return null;
        }
        try {
            return Double.parseDouble(raw.trim());
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private static String safe(String val) {
        return val == null ? "" : val;
    }

    private record LocationOutcome(EligibilityStatus status, EligibilityReason reason) {
    }
}
