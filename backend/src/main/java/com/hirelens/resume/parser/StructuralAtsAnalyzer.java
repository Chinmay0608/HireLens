package com.hirelens.resume.parser;

import com.hirelens.common.util.TextSanitizer;
import com.hirelens.config.StructuralAtsProperties;
import com.hirelens.resume.model.ExtractedLink;
import com.hirelens.resume.model.StructuralAtsReport;
import com.hirelens.resume.model.StructuralAtsReport.ComponentScore;
import com.hirelens.resume.model.StructuralAtsReport.ScoreDeduction;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

@Component
public class StructuralAtsAnalyzer {

    public static final String DISCLAIMER =
            "Heuristic structural readability score only. It measures machine-readability and common resume "
                    + "structure conventions and does not represent any proprietary ATS vendor scoring algorithm.";

    private static final Pattern EMAIL_PATTERN =
            Pattern.compile("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}");
    private static final Pattern PHONE_PATTERN =
            Pattern.compile("(?<!\\d)(?:\\+?\\d{1,3}[\\s.-]?)?(?:\\(?\\d{3}\\)?[\\s.-]?)\\d{3}[\\s.-]?\\d{4}(?!\\d)");
    private static final Pattern BULLET_LINE_PATTERN =
            Pattern.compile("^\\s*(?:[•\\-*▪◦●]|\\d+\\.)\\s+.*");

    private static final List<String> REQUIRED_SECTIONS = List.of("EXPERIENCE", "SKILLS", "EDUCATION");
    private static final List<String> OPTIONAL_SECTIONS =
            List.of("SUMMARY", "PROJECTS", "CERTIFICATIONS", "AWARDS", "PUBLICATIONS");

    private static final Map<String, Pattern> SECTION_PATTERNS = createSectionPatterns();

    private final StructuralAtsProperties properties;

    public StructuralAtsAnalyzer(StructuralAtsProperties properties) {
        this.properties = properties;
    }

    public StructuralAtsReport analyze(ParsedDocument parsed, String requestedSeniorityProfile) {
        String profileKey = properties.resolveProfileKey(requestedSeniorityProfile);
        StructuralAtsProperties.LengthProfile profile = properties.resolveProfile(profileKey);
        StructuralAtsProperties.Weights weights = properties.getWeights();

        String text = parsed.extractedText() == null ? "" : parsed.extractedText();
        int wordCount = TextSanitizer.countWords(text);
        int pageCount = Math.max(1, parsed.pageCount());

        List<ComponentScore> componentScores = new ArrayList<>();
        List<ScoreDeduction> deductions = new ArrayList<>();
        List<String> recommendations = new ArrayList<>();
        List<String> formattingWarnings = new ArrayList<>(parsed.extractionWarnings());

        // 1. Extractable Text Quality (25 pts)
        ComponentScore textQuality = scoreExtractableTextQuality(
                parsed, text, weights.getExtractableTextQuality(), deductions, recommendations);
        componentScores.add(textQuality);

        // 2. Essential Section Coverage (25 pts)
        Set<String> detectedSections = detectSections(text);
        List<String> missingRequired = new ArrayList<>();
        List<String> missingOptional = new ArrayList<>();
        ComponentScore sectionCoverage = scoreEssentialSections(
                detectedSections,
                profile,
                weights.getEssentialSectionCoverage(),
                missingRequired,
                missingOptional,
                deductions,
                recommendations);
        componentScores.add(sectionCoverage);

        // 3. Contact Presence (15 pts — non-punitive on optional contact details or embedded annotation links)
        boolean hasEmail = EMAIL_PATTERN.matcher(text).find();
        boolean hasPhone = PHONE_PATTERN.matcher(text).find();
        List<ExtractedLink> extractedLinks = ResumeLinkNormalizer.mergeAndDeduplicate(
                parsed.extractedLinks(),
                ResumeLinkNormalizer.extractPlainTextLinks(text));
        List<String> detectedLinks = extractedLinks.stream()
                .map(ExtractedLink::url)
                .toList();
        ComponentScore contactScore = scoreContactPresence(
                hasEmail, hasPhone, detectedLinks, weights.getContactPresence(), deductions, recommendations);
        componentScores.add(contactScore);

        // 4. Length and Content Density (20 pts — configurable by seniority, no universal 1-page bias)
        ComponentScore lengthScore = scoreLengthAndDensity(
                pageCount, wordCount, profileKey, profile, weights.getLengthAndDensity(), deductions, recommendations);
        componentScores.add(lengthScore);

        // 5. Formatting Cleanliness (15 pts)
        ComponentScore formattingScore = scoreFormattingCleanliness(
                parsed, text, wordCount, weights.getFormattingCleanliness(), formattingWarnings, deductions, recommendations);
        componentScores.add(formattingScore);

        int totalScore = componentScores.stream().mapToInt(ComponentScore::earnedPoints).sum();
        totalScore = Math.max(0, Math.min(100, totalScore));

        return new StructuralAtsReport(
                totalScore,
                pageCount,
                wordCount,
                List.copyOf(detectedSections),
                List.copyOf(missingRequired),
                List.copyOf(missingOptional),
                hasEmail,
                hasPhone,
                List.copyOf(detectedLinks),
                parsed.likelyScanned(),
                List.copyOf(new LinkedHashSet<>(formattingWarnings)),
                profileKey,
                DISCLAIMER,
                List.copyOf(componentScores),
                List.copyOf(deductions),
                List.copyOf(new LinkedHashSet<>(recommendations)),
                List.copyOf(extractedLinks));
    }

    private ComponentScore scoreExtractableTextQuality(
            ParsedDocument parsed,
            String text,
            int maxPoints,
            List<ScoreDeduction> deductions,
            List<String> recommendations) {
        int earned = maxPoints;
        int nonWsChars = TextSanitizer.countNonWhitespaceChars(text);

        if (parsed.likelyScanned()) {
            int penalty = Math.min(earned, (int) Math.round(maxPoints * 0.80));
            earned -= penalty;
            deductions.add(new ScoreDeduction(
                    "extractable_text_quality",
                    penalty,
                    "Document has very low selectable text density and appears scanned or image-based.",
                    "HIGH"));
            recommendations.add("Export your resume directly as a text-based PDF or DOCX rather than scanning an image.");
        } else if (nonWsChars < 200) {
            int penalty = Math.min(earned, 8);
            earned -= penalty;
            deductions.add(new ScoreDeduction(
                    "extractable_text_quality",
                    penalty,
                    "Very little selectable text (" + nonWsChars + " non-whitespace characters) was extracted.",
                    "HIGH"));
            recommendations.add("Verify that resume content is stored as selectable text rather than embedded graphics.");
        }

        if (parsed.emptyOrNearlyEmptyPageCount() > 0 && !parsed.likelyScanned()) {
            int penalty = Math.min(earned, Math.min(8, parsed.emptyOrNearlyEmptyPageCount() * 4));
            earned -= penalty;
            deductions.add(new ScoreDeduction(
                    "extractable_text_quality",
                    penalty,
                    "Detected " + parsed.emptyOrNearlyEmptyPageCount()
                            + " empty or nearly empty page(s): " + parsed.emptyPageNumbers() + ".",
                    "MEDIUM"));
            recommendations.add("Remove blank trailing pages or image-only pages to keep document parsing clean.");
        }

        if (parsed.replacementCharCount() > 0) {
            int penalty = Math.min(earned, parsed.replacementCharCount() >= 5 ? 6 : 3);
            earned -= penalty;
            deductions.add(new ScoreDeduction(
                    "extractable_text_quality",
                    penalty,
                    "Detected " + parsed.replacementCharCount()
                            + " unreadable glyph replacement character(s) during extraction.",
                    "MEDIUM"));
            recommendations.add("Use standard embedded fonts (e.g., Inter, Arial, Calibri, Georgia) to prevent glyph encoding loss.");
        }

        String summary = earned == maxPoints
                ? "Clean selectable text extracted cleanly across all pages."
                : "Text extraction issues reduced machine readability.";

        return new ComponentScore("extractable_text_quality", "Extractable Text Quality", earned, maxPoints, summary);
    }

    private ComponentScore scoreEssentialSections(
            Set<String> detectedSections,
            StructuralAtsProperties.LengthProfile profile,
            int maxPoints,
            List<String> missingRequired,
            List<String> missingOptional,
            List<ScoreDeduction> deductions,
            List<String> recommendations) {
        int earned = maxPoints;

        for (String required : REQUIRED_SECTIONS) {
            boolean satisfied = detectedSections.contains(required);
            if (!satisfied && "EXPERIENCE".equals(required)
                    && profile.isAllowProjectsAsExperience()
                    && detectedSections.contains("PROJECTS")) {
                satisfied = true;
            }
            if (!satisfied) {
                missingRequired.add(required);
            }
        }

        for (String optional : OPTIONAL_SECTIONS) {
            if (!detectedSections.contains(optional)) {
                missingOptional.add(optional);
            }
        }

        if (!missingRequired.isEmpty()) {
            int perMissing = Math.max(1, maxPoints / REQUIRED_SECTIONS.size());
            for (int i = 0; i < missingRequired.size(); i++) {
                String section = missingRequired.get(i);
                int penalty = (i == missingRequired.size() - 1 && missingRequired.size() == REQUIRED_SECTIONS.size())
                        ? earned
                        : Math.min(earned, perMissing);
                earned -= penalty;
                deductions.add(new ScoreDeduction(
                        "essential_section_coverage",
                        penalty,
                        "Required section heading '" + section + "' was not clearly detected.",
                        "HIGH"));
                recommendations.add("Add a clear, standard heading for '" + formatSectionName(section)
                        + "' so parsers and recruiters can locate it immediately.");
            }
        }

        String summary = missingRequired.isEmpty()
                ? "All essential resume sections detected (" + detectedSections.size() + " total sections found)."
                : "Missing required section heading(s): " + String.join(", ", missingRequired)
                        + ". Optional sections are never penalized.";

        return new ComponentScore("essential_section_coverage", "Essential Section Coverage", earned, maxPoints, summary);
    }

    private ComponentScore scoreContactPresence(
            boolean hasEmail,
            boolean hasPhone,
            List<String> detectedLinks,
            int maxPoints,
            List<ScoreDeduction> deductions,
            List<String> recommendations) {
        int earned = maxPoints;
        boolean hasSecondaryChannel = hasPhone || !detectedLinks.isEmpty();

        if (!hasEmail) {
            int penalty = Math.min(earned, 10);
            earned -= penalty;
            deductions.add(new ScoreDeduction(
                    "contact_presence",
                    penalty,
                    "No email address was detected in the extracted resume text.",
                    "HIGH"));
            recommendations.add("Include a clear, text-based email address in the main body header (not only inside an image or header box).");
        }

        if (!hasSecondaryChannel) {
            int penalty = Math.min(earned, 3);
            earned -= penalty;
            deductions.add(new ScoreDeduction(
                    "contact_presence",
                    penalty,
                    "Neither a phone number nor a professional link (e.g., LinkedIn or GitHub) was detected alongside basic contact info.",
                    "LOW"));
            recommendations.add("Optionally add a phone number or LinkedIn/GitHub profile link to give recruiters a second contact channel.");
        }

        String summary = earned == maxPoints
                ? "Primary reachability verified (optional details like street address or extra social links are never penalized)."
                : "Basic contact reachability could be improved.";

        return new ComponentScore("contact_presence", "Contact Presence", earned, maxPoints, summary);
    }

    private ComponentScore scoreLengthAndDensity(
            int pageCount,
            int wordCount,
            String profileKey,
            StructuralAtsProperties.LengthProfile profile,
            int maxPoints,
            List<ScoreDeduction> deductions,
            List<String> recommendations) {
        int earned = maxPoints;

        if (pageCount < profile.getMinPages()) {
            int penalty = Math.min(earned, 4);
            earned -= penalty;
            deductions.add(new ScoreDeduction(
                    "length_and_density",
                    penalty,
                    "Resume is " + pageCount + " page(s), shorter than the typical " + profile.getMinPages()
                            + "–" + profile.getMaxPages() + " page expectation for profile " + profileKey + ".",
                    "LOW"));
            recommendations.add("Consider expanding key scope, outcomes, and leadership context appropriate for a "
                    + profileKey.replace('_', ' ').toLowerCase(Locale.ROOT) + " profile.");
        } else if (pageCount > profile.getMaxPages()) {
            int overflow = pageCount - profile.getMaxPages();
            int penalty = Math.min(earned, Math.min(10, overflow * 4));
            earned -= penalty;
            deductions.add(new ScoreDeduction(
                    "length_and_density",
                    penalty,
                    "Resume is " + pageCount + " pages, above the configured " + profile.getMinPages()
                            + "–" + profile.getMaxPages() + " page range for profile " + profileKey + ".",
                    "MEDIUM"));
            recommendations.add("Trim older or repetitive bullets so length stays within "
                    + profile.getMinPages() + "–" + profile.getMaxPages() + " pages for "
                    + profileKey.replace('_', ' ').toLowerCase(Locale.ROOT) + " roles (or switch seniority profile if appropriate).");
        }

        if (wordCount < profile.getMinWords()) {
            int penalty = Math.min(earned, wordCount < (profile.getMinWords() / 2) ? 10 : 6);
            earned -= penalty;
            deductions.add(new ScoreDeduction(
                    "length_and_density",
                    penalty,
                    "Word count (" + wordCount + ") is below the expected minimum of " + profile.getMinWords()
                            + " words for profile " + profileKey + ".",
                    "MEDIUM"));
            recommendations.add("Add concrete role responsibilities, technologies used, and outcomes to avoid an overly sparse resume.");
        } else if (wordCount > profile.getMaxWords()) {
            int penalty = Math.min(earned, wordCount > (profile.getMaxWords() * 1.4) ? 10 : 5);
            earned -= penalty;
            deductions.add(new ScoreDeduction(
                    "length_and_density",
                    penalty,
                    "Word count (" + wordCount + ") exceeds the expected ceiling of " + profile.getMaxWords()
                            + " words for profile " + profileKey + " (dense wall of text risk).",
                    "MEDIUM"));
            recommendations.add("Tighten verbose descriptions into concise, scannable bullet points.");
        }

        String summary = earned == maxPoints
                ? "Length (" + pageCount + " page(s), " + wordCount + " words) aligns well with the " + profileKey + " profile."
                : "Length or word density falls outside the configured " + profileKey + " profile range.";

        return new ComponentScore("length_and_density", "Length and Content Density", earned, maxPoints, summary);
    }

    private ComponentScore scoreFormattingCleanliness(
            ParsedDocument parsed,
            String text,
            int wordCount,
            int maxPoints,
            List<String> formattingWarnings,
            List<ScoreDeduction> deductions,
            List<String> recommendations) {
        int earned = maxPoints;

        if (parsed.headerFooterTextDetected()) {
            int penalty = Math.min(earned, 3);
            earned -= penalty;
            deductions.add(new ScoreDeduction(
                    "formatting_cleanliness",
                    penalty,
                    "Text was placed in DOCX headers or footers, which some ATS parsers overlook.",
                    "LOW"));
            recommendations.add("Move contact details and important headings out of document headers/footers into the main body.");
        }

        if (parsed.tableCount() > 2) {
            int penalty = Math.min(earned, parsed.tableCount() >= 5 ? 6 : 3);
            earned -= penalty;
            deductions.add(new ScoreDeduction(
                    "formatting_cleanliness",
                    penalty,
                    "Heavy table usage (" + parsed.tableCount() + " tables) can scramble reading order during text extraction.",
                    "MEDIUM"));
            recommendations.add("Replace layout tables with standard single-column headings and bullet lists where practical.");
        }

        boolean hasBullets = false;
        int longParagraphLines = 0;
        for (String line : text.split("\n")) {
            String trimmed = line.trim();
            if (BULLET_LINE_PATTERN.matcher(trimmed).matches()) {
                hasBullets = true;
            }
            if (trimmed.length() > 380) {
                longParagraphLines++;
            }
        }

        if (wordCount >= 180 && !hasBullets) {
            int penalty = Math.min(earned, 3);
            earned -= penalty;
            formattingWarnings.add("No standard bullet-point lines detected; prose blocks are harder to scan quickly.");
            deductions.add(new ScoreDeduction(
                    "formatting_cleanliness",
                    penalty,
                    "No standard bullet points detected in a resume of " + wordCount + " words.",
                    "LOW"));
            recommendations.add("Use standard bullet characters (- or •) under experience and project entries for scannability.");
        }

        if (longParagraphLines >= 3) {
            int penalty = Math.min(earned, 4);
            earned -= penalty;
            formattingWarnings.add("Detected " + longParagraphLines + " very long dense paragraph block(s) (>380 chars).");
            deductions.add(new ScoreDeduction(
                    "formatting_cleanliness",
                    penalty,
                    "Detected " + longParagraphLines + " overly dense unbroken text block(s).",
                    "LOW"));
            recommendations.add("Break dense multi-sentence paragraphs into concise 1–2 line bullet points.");
        }

        String summary = earned == maxPoints
                ? "Clean structure with readable formatting and minimal parser friction."
                : "Minor structural formatting issues may affect readability or parse order.";

        return new ComponentScore("formatting_cleanliness", "Formatting Cleanliness", earned, maxPoints, summary);
    }

    public Set<String> detectSections(String text) {
        Set<String> found = new LinkedHashSet<>();
        if (text == null || text.isBlank()) {
            return found;
        }
        String[] lines = text.split("\n");
        for (String rawLine : lines) {
            String line = rawLine.trim();
            if (line.isEmpty() || line.length() > 65) {
                continue;
            }
            String candidate = line.replaceAll("^[^A-Za-z]+|[:|\\-–—\\s]+$", "").trim();
            if (candidate.isEmpty() || candidate.split("\\s+").length > 5) {
                continue;
            }
            for (Map.Entry<String, Pattern> entry : SECTION_PATTERNS.entrySet()) {
                if (entry.getValue().matcher(candidate).matches()) {
                    found.add(entry.getKey());
                }
            }
        }
        return found;
    }

    private String formatSectionName(String canonical) {
        String lower = canonical.toLowerCase(Locale.ROOT);
        return Character.toUpperCase(lower.charAt(0)) + lower.substring(1);
    }

    private static Map<String, Pattern> createSectionPatterns() {
        Map<String, Pattern> map = new LinkedHashMap<>();
        map.put("SUMMARY", Pattern.compile("(?i)^(professional\\s+summary|executive\\s+summary|summary|profile|about\\s+me|objective|career\\s+objective)$"));
        map.put("EXPERIENCE", Pattern.compile("(?i)^(experience|work\\s+experience|professional\\s+experience|employment\\s+history|career\\s+history|relevant\\s+experience|work\\s+history|internships?)$"));
        map.put("SKILLS", Pattern.compile("(?i)^(skills|technical\\s+skills|core\\s+skills|core\\s+competencies|competencies|technologies|tech\\s+stack|skills\\s*&\\s*technologies|tools\\s*&\\s*technologies)$"));
        map.put("EDUCATION", Pattern.compile("(?i)^(education|academic\\s+background|academic\\s+qualifications|qualifications|degrees?)$"));
        map.put("PROJECTS", Pattern.compile("(?i)^(projects|key\\s+projects|personal\\s+projects|selected\\s+projects|academic\\s+projects|notable\\s+projects)$"));
        map.put("CERTIFICATIONS", Pattern.compile("(?i)^(certifications?|licenses?\\s*&\\s*certifications?|credentials?)$"));
        map.put("AWARDS", Pattern.compile("(?i)^(awards?|honors?|honors?\\s*&\\s*awards?|achievements?)$"));
        map.put("PUBLICATIONS", Pattern.compile("(?i)^(publications?|research|papers?)$"));
        return map;
    }
}
