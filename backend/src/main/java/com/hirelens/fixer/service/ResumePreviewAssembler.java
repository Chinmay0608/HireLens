package com.hirelens.fixer.service;

import com.hirelens.agent.fixer.FixerChangeType;
import com.hirelens.fixer.model.FixerSuggestion;
import com.hirelens.fixer.model.ResumeFixerSession;
import com.hirelens.fixer.model.SuggestionStatus;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * Deterministic assembler that applies ONLY candidate-approved suggestions onto an immutable copy
 * of the original resume text. Pending and rejected suggestions are strictly excluded.
 * Shared by both the preview API and the PDF/DOCX exporters to guarantee preview-export parity.
 */
@Component
public class ResumePreviewAssembler {

    private static final Set<String> KNOWN_SECTION_HEADINGS = Set.of(
            "SUMMARY", "PROFESSIONAL SUMMARY", "PROFILE", "OBJECTIVE",
            "EXPERIENCE", "WORK EXPERIENCE", "PROFESSIONAL EXPERIENCE", "EMPLOYMENT",
            "PROJECTS", "KEY PROJECTS", "SELECTED PROJECTS",
            "SKILLS", "TECHNICAL SKILLS", "CORE SKILLS", "COMPETENCIES",
            "EDUCATION", "ACADEMIC BACKGROUND", "CERTIFICATIONS", "LICENSES & CERTIFICATIONS",
            "PUBLICATIONS", "AWARDS", "HONORS", "LEADERSHIP", "VOLUNTEER");

    public record ResumeSectionBlock(
            String heading,
            List<String> lines) {
    }

    public record ResumePreviewResult(
            String sessionId,
            String analysisId,
            String resumeId,
            String originalFileName,
            String jobTitle,
            int revisionNumber,
            String previewText,
            List<ResumeSectionBlock> sections,
            int totalSuggestions,
            int approvedCount,
            int pendingCount,
            int rejectedCount,
            int appliedSuggestionCount,
            List<String> appliedSuggestionIds,
            boolean originalResumeUnchanged) {
    }

    public ResumePreviewResult assemble(ResumeFixerSession session) {
        String workingText = normalizeLineEndings(session.getOriginalResumeText());

        int approvedCount = 0;
        int pendingCount = 0;
        int rejectedCount = 0;
        List<String> appliedIds = new ArrayList<>();

        for (FixerSuggestion suggestion : session.getSuggestions()) {
            if (suggestion.getStatus() == SuggestionStatus.APPROVED) {
                approvedCount++;
                // Advisory missing-skill notes are only inserted if the candidate manually edited them
                // to supply truthful self-confirmed wording; unedited advisory notes are never auto-injected.
                if (suggestion.getChangeType() == FixerChangeType.MISSING_SKILL_RECOMMENDATION
                        && !suggestion.isManuallyEdited()) {
                    continue;
                }
                String updated = applyApprovedSuggestion(workingText, suggestion);
                if (!updated.equals(workingText)) {
                    workingText = updated;
                    appliedIds.add(suggestion.getId());
                }
            } else if (suggestion.getStatus() == SuggestionStatus.REJECTED) {
                rejectedCount++;
            } else {
                pendingCount++;
            }
        }

        String cleanedText = cleanupSpacing(workingText);
        List<ResumeSectionBlock> blocks = parseSectionBlocks(cleanedText);

        return new ResumePreviewResult(
                session.getId(),
                session.getAnalysisId(),
                session.getResumeId(),
                session.getOriginalFileName(),
                session.getJobTitle(),
                session.getRevisionNumber(),
                cleanedText,
                blocks,
                session.getSuggestions().size(),
                approvedCount,
                pendingCount,
                rejectedCount,
                appliedIds.size(),
                List.copyOf(appliedIds),
                true);
    }

    private String applyApprovedSuggestion(String document, FixerSuggestion suggestion) {
        String replacement = normalizeLineEndings(suggestion.getActiveText()).trim();
        if (!StringUtils.hasText(replacement)) {
            return document;
        }

        String original = normalizeLineEndings(suggestion.getOriginalText()).trim();
        if (StringUtils.hasText(original)) {
            // 1. Exact literal match first (preserves surrounding bullets and indentation)
            int exactIdx = document.indexOf(original);
            if (exactIdx >= 0) {
                return document.substring(0, exactIdx)
                        + replacement
                        + document.substring(exactIdx + original.length());
            }

            // 2. Flexible whitespace match (handles minor PDF line-wrap differences)
            String regex = buildFlexibleWhitespaceRegex(original);
            Matcher matcher = Pattern.compile(regex, Pattern.CASE_INSENSITIVE).matcher(document);
            if (matcher.find()) {
                return document.substring(0, matcher.start())
                        + replacement
                        + document.substring(matcher.end());
            }

            // Never silently append a duplicate copy when an originalText anchor was supplied but did not match
            return document;
        }

        // 3. Only append under matching section heading when candidate approved an explicitly additive edit (blank originalText)
        return appendUnderSection(document, suggestion.getSectionId(), replacement);
    }

    private String appendUnderSection(String document, String sectionId, String textToInsert) {
        if (!StringUtils.hasText(sectionId)) {
            return document + "\n" + textToInsert;
        }
        String target = sectionId.trim().toUpperCase(Locale.ROOT);
        String[] lines = document.split("\n", -1);
        int headingLineIdx = -1;
        for (int i = 0; i < lines.length; i++) {
            String normalized = normalizeHeadingKey(lines[i]);
            if (normalized.equals(target) || normalized.contains(target)) {
                headingLineIdx = i;
                break;
            }
        }

        if (headingLineIdx < 0) {
            return document + "\n\n" + target + "\n" + textToInsert;
        }

        int insertIdx = lines.length;
        for (int i = headingLineIdx + 1; i < lines.length; i++) {
            if (isSectionHeading(lines[i])) {
                insertIdx = i;
                break;
            }
        }

        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < lines.length; i++) {
            if (i == insertIdx) {
                sb.append(textToInsert).append("\n");
            }
            sb.append(lines[i]);
            if (i < lines.length - 1) {
                sb.append("\n");
            }
        }
        if (insertIdx == lines.length) {
            sb.append("\n").append(textToInsert);
        }
        return sb.toString();
    }

    public List<ResumeSectionBlock> parseSectionBlocks(String text) {
        List<ResumeSectionBlock> blocks = new ArrayList<>();
        if (!StringUtils.hasText(text)) {
            return blocks;
        }
        String currentHeading = "HEADER";
        List<String> currentLines = new ArrayList<>();

        for (String rawLine : text.split("\n")) {
            String line = rawLine.trim();
            if (line.isEmpty()) {
                continue;
            }
            if (isSectionHeading(line)) {
                if (!currentLines.isEmpty() || !"HEADER".equals(currentHeading)) {
                    blocks.add(new ResumeSectionBlock(currentHeading, List.copyOf(currentLines)));
                }
                currentHeading = line.replaceAll(":$", "").trim();
                currentLines = new ArrayList<>();
            } else {
                currentLines.add(line);
            }
        }
        if (!currentLines.isEmpty() || !"HEADER".equals(currentHeading)) {
            blocks.add(new ResumeSectionBlock(currentHeading, List.copyOf(currentLines)));
        }
        return blocks;
    }

    private boolean isSectionHeading(String line) {
        String trimmed = line == null ? "" : line.trim();
        if (trimmed.isEmpty() || trimmed.length() > 45) {
            return false;
        }
        if (trimmed.startsWith("-") || trimmed.startsWith("*") || trimmed.startsWith("•")) {
            return false;
        }
        String key = normalizeHeadingKey(trimmed);
        return KNOWN_SECTION_HEADINGS.contains(key);
    }

    private String normalizeHeadingKey(String line) {
        return line == null
                ? ""
                : line.trim().replaceAll(":$", "").replaceAll("\\s+", " ").toUpperCase(Locale.ROOT);
    }

    private String buildFlexibleWhitespaceRegex(String original) {
        String[] tokens = original.trim().split("\\s+");
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < tokens.length; i++) {
            if (i > 0) {
                sb.append("\\s+");
            }
            sb.append(Pattern.quote(tokens[i]));
        }
        return sb.toString();
    }

    private String normalizeLineEndings(String text) {
        if (text == null) {
            return "";
        }
        return text.replace("\r\n", "\n").replace('\r', '\n');
    }

    private String cleanupSpacing(String text) {
        return text.replaceAll("\\n{3,}", "\n\n").trim();
    }
}
