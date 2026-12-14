package com.hirelens.apply.evaluation.service;

import com.hirelens.apply.discovery.model.DiscoveredJob;
import com.hirelens.apply.evaluation.model.SalaryClassification;
import com.hirelens.apply.profile.model.EligibilityPolicy;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;

/**
 * Deterministic 0–100 profile-driven job fit scorer using exclusively the user's configured
 * {@link EligibilityPolicy} (coreSkills, adjacentSkills, targetRoles) and verified compensation status.
 * Contains zero hardcoded technology stacks.
 */
@Service
public class JobFitScoringService {

    private static final int MAX_CORE_POINTS = 55;
    private static final int MAX_ADJACENT_POINTS = 15;
    private static final int MAX_ROLE_POINTS = 20;
    private static final int MAX_COMPENSATION_POINTS = 10;

    public record JobFitResult(
            int fitScore,
            List<String> matchedCoreSkills,
            List<String> matchedAdjacentSkills,
            List<String> missingSkills,
            List<String> fitReasons) {
    }

    public JobFitResult score(
            DiscoveredJob job,
            EligibilityPolicy policy,
            SalaryClassification salaryClassification) {
        EligibilityPolicy effectivePolicy = policy == null ? new EligibilityPolicy() : policy;
        String title = job.getTitle() == null ? "" : job.getTitle();
        String description = job.getDescriptionText() == null ? "" : job.getDescriptionText();
        String combinedText = title + "\n" + description;

        List<String> coreSkills = cleanUnique(effectivePolicy.getCoreSkills());
        List<String> adjacentSkills = cleanUnique(effectivePolicy.getAdjacentSkills());
        List<String> targetRoles = cleanUnique(effectivePolicy.getTargetRoles());

        List<String> matchedCore = new ArrayList<>();
        List<String> missingCore = new ArrayList<>();
        for (String skill : coreSkills) {
            if (containsTerm(combinedText, skill)) {
                matchedCore.add(skill);
            } else {
                missingCore.add(skill);
            }
        }

        List<String> matchedAdjacent = new ArrayList<>();
        for (String skill : adjacentSkills) {
            if (containsTerm(combinedText, skill)) {
                matchedAdjacent.add(skill);
            }
        }

        List<String> fitReasons = new ArrayList<>();
        double rawScore = 0.0;

        // 1. Core skill alignment (up to 55 points)
        if (!coreSkills.isEmpty()) {
            double ratio = (double) matchedCore.size() / coreSkills.size();
            double corePts = ratio * MAX_CORE_POINTS;
            rawScore += corePts;
            fitReasons.add("Matched " + matchedCore.size() + " of " + coreSkills.size() + " core skill(s).");
        }

        // 2. Adjacent skill alignment (up to 15 points)
        if (!adjacentSkills.isEmpty() && !matchedAdjacent.isEmpty()) {
            double ratio = (double) matchedAdjacent.size() / adjacentSkills.size();
            double adjPts = ratio * MAX_ADJACENT_POINTS;
            rawScore += adjPts;
            fitReasons.add("Matched " + matchedAdjacent.size() + " of " + adjacentSkills.size() + " adjacent skill(s).");
        }

        // 3. Target role title alignment (up to 20 points)
        if (!targetRoles.isEmpty()) {
            int rolePts = scoreTitleAlignment(title, targetRoles);
            rawScore += rolePts;
            if (rolePts >= MAX_ROLE_POINTS) {
                fitReasons.add("Job title directly aligns with a configured target role.");
            } else if (rolePts > 0) {
                fitReasons.add("Job title partially aligns with configured target roles.");
            }
        }

        // 4. Verified compensation bonus (up to 10 points; never penalizes undisclosed)
        if (salaryClassification == SalaryClassification.VERIFIED_AT_OR_ABOVE_MINIMUM) {
            rawScore += MAX_COMPENSATION_POINTS;
            fitReasons.add("Verified compensation meets or exceeds configured minimum (+10 pts).");
        } else if (salaryClassification == SalaryClassification.RANGE_OVERLAPS_MINIMUM) {
            rawScore += MAX_COMPENSATION_POINTS / 2.0;
            fitReasons.add("Compensation range overlaps configured minimum (+5 pts).");
        }

        int finalScore = (int) Math.max(0L, Math.min(100L, Math.round(rawScore)));
        return new JobFitResult(
                finalScore,
                List.copyOf(matchedCore),
                List.copyOf(matchedAdjacent),
                List.copyOf(missingCore),
                List.copyOf(fitReasons));
    }

    private static int scoreTitleAlignment(String title, List<String> targetRoles) {
        if (title == null || title.isBlank()) {
            return 0;
        }
        String lowerTitle = title.toLowerCase(Locale.ROOT);
        for (String role : targetRoles) {
            if (containsTerm(lowerTitle, role)) {
                return MAX_ROLE_POINTS;
            }
        }
        // Partial token overlap (excluding short generic stop words)
        Set<String> titleTokens = tokenize(lowerTitle);
        for (String role : targetRoles) {
            Set<String> roleTokens = tokenize(role.toLowerCase(Locale.ROOT));
            long matches = roleTokens.stream().filter(titleTokens::contains).count();
            if (!roleTokens.isEmpty() && matches >= Math.max(1, (roleTokens.size() + 1) / 2)) {
                return MAX_ROLE_POINTS / 2;
            }
        }
        return 0;
    }

    private static boolean containsTerm(String haystack, String term) {
        if (haystack == null || haystack.isBlank() || term == null || term.isBlank()) {
            return false;
        }
        String trimmed = term.trim();
        Pattern pattern = Pattern.compile("(?i)(?<![A-Za-z0-9])" + Pattern.quote(trimmed) + "(?![A-Za-z0-9])");
        if (pattern.matcher(haystack).find()) {
            return true;
        }
        // Also allow dot-free variant for terms like "Node.js" -> "NodeJS" or "React.js" -> "React"
        String lower = trimmed.toLowerCase(Locale.ROOT);
        if (lower.endsWith(".js") && lower.length() > 3) {
            String base = trimmed.substring(0, trimmed.length() - 3);
            Pattern alt = Pattern.compile("(?i)(?<![A-Za-z0-9])" + Pattern.quote(base) + "(?:\\.?js)?(?![A-Za-z0-9])");
            return alt.matcher(haystack).find();
        }
        return false;
    }

    private static Set<String> tokenize(String text) {
        Set<String> tokens = new LinkedHashSet<>();
        for (String part : text.split("[^a-z0-9]+")) {
            if (part.length() >= 2 && !Set.of("of", "in", "at", "to", "for", "and", "the").contains(part)) {
                tokens.add(part);
            }
        }
        return tokens;
    }

    private static List<String> cleanUnique(List<String> raw) {
        if (raw == null || raw.isEmpty()) {
            return List.of();
        }
        Set<String> seen = new LinkedHashSet<>();
        List<String> out = new ArrayList<>();
        for (String item : raw) {
            if (item != null && !item.isBlank()) {
                String trimmed = item.trim();
                if (seen.add(trimmed.toLowerCase(Locale.ROOT))) {
                    out.add(trimmed);
                }
            }
        }
        return out;
    }
}
