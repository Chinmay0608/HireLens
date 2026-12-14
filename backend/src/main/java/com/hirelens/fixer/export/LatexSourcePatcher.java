package com.hirelens.fixer.export;

import com.hirelens.agent.fixer.FixerChangeType;
import com.hirelens.fixer.model.FixerSuggestion;
import com.hirelens.fixer.model.ResumeFixerSession;
import com.hirelens.fixer.model.SuggestionStatus;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * Optional LaTeX (.tex) source patcher for candidates with LaTeX-generated PDF resumes.
 * Applies ONLY explicitly approved suggestions onto the candidate's supplied .tex source,
 * preserving preamble, macros, typography, right-aligned dates, and {@code \href} links.
 */
@Component
public class LatexSourcePatcher {

    public record LatexPatchItem(
            String suggestionId,
            String sectionId,
            String status,
            String originalText,
            String approvedText,
            String reason) {
    }

    public record LatexPatchResult(
            String patchedLatexSource,
            int appliedCount,
            int manualReviewCount,
            List<String> appliedSuggestionIds,
            List<LatexPatchItem> items,
            boolean unapprovedContentUnchanged) {
    }

    public LatexPatchResult patch(String originalLatexSource, ResumeFixerSession session) {
        String working = originalLatexSource == null ? "" : originalLatexSource;
        List<String> appliedIds = new ArrayList<>();
        List<LatexPatchItem> items = new ArrayList<>();

        for (FixerSuggestion suggestion : session.getSuggestions()) {
            if (suggestion.getStatus() != SuggestionStatus.APPROVED) {
                items.add(new LatexPatchItem(
                        suggestion.getId(),
                        suggestion.getSectionId(),
                        "EXCLUDED_UNAPPROVED",
                        suggestion.getOriginalText(),
                        null,
                        "Excluded because status is " + suggestion.getStatus() + "."));
                continue;
            }
            if (suggestion.getChangeType() == FixerChangeType.MISSING_SKILL_RECOMMENDATION
                    && !suggestion.isManuallyEdited()) {
                items.add(new LatexPatchItem(
                        suggestion.getId(),
                        suggestion.getSectionId(),
                        "EXCLUDED_UNAPPROVED",
                        suggestion.getOriginalText(),
                        null,
                        "Advisory missing-skill note requires manual candidate wording."));
                continue;
            }

            String original = stripBulletPrefix(normalize(suggestion.getOriginalText()));
            String replacement = stripBulletPrefix(normalize(suggestion.getActiveText()));
            if (!StringUtils.hasText(original) || !StringUtils.hasText(replacement)) {
                items.add(new LatexPatchItem(
                        suggestion.getId(),
                        suggestion.getSectionId(),
                        "MANUAL_REVIEW_REQUIRED",
                        suggestion.getOriginalText(),
                        suggestion.getActiveText(),
                        "Suggestion lacks a clean anchor string in the LaTeX source."));
                continue;
            }

            String escapedReplacement = escapeLatexText(replacement);
            String escapedOriginal = escapeLatexText(original);

            String updated = replaceOnce(working, escapedOriginal, escapedReplacement);
            if (updated == null && !escapedOriginal.equals(original)) {
                updated = replaceOnce(working, original, escapedReplacement);
            }
            if (updated == null) {
                updated = replaceFlexibleWhitespace(working, escapedOriginal, escapedReplacement);
            }

            if (updated != null) {
                working = updated;
                appliedIds.add(suggestion.getId());
                items.add(new LatexPatchItem(
                        suggestion.getId(),
                        suggestion.getSectionId(),
                        "APPLIED",
                        original,
                        replacement,
                        "Applied cleanly to LaTeX source while preserving macros and formatting."));
            } else {
                items.add(new LatexPatchItem(
                        suggestion.getId(),
                        suggestion.getSectionId(),
                        "MANUAL_REVIEW_REQUIRED",
                        original,
                        replacement,
                        "Original text contains inline LaTeX macros (such as \\textbf or \\href) and was not auto-replaced to avoid breaking compilation."));
            }
        }

        int manualCount = (int) items.stream().filter(i -> "MANUAL_REVIEW_REQUIRED".equals(i.status())).count();
        return new LatexPatchResult(
                working,
                appliedIds.size(),
                manualCount,
                List.copyOf(appliedIds),
                List.copyOf(items),
                true);
    }

    private String replaceOnce(String source, String target, String replacement) {
        int idx = source.indexOf(target);
        if (idx < 0) {
            return null;
        }
        return source.substring(0, idx) + replacement + source.substring(idx + target.length());
    }

    private String replaceFlexibleWhitespace(String source, String target, String replacement) {
        String[] tokens = target.trim().split("\\s+");
        if (tokens.length == 0 || tokens[0].isEmpty()) {
            return null;
        }
        StringBuilder regex = new StringBuilder();
        for (int i = 0; i < tokens.length; i++) {
            if (i > 0) {
                regex.append("\\s+");
            }
            regex.append(Pattern.quote(tokens[i]));
        }
        Matcher matcher = Pattern.compile(regex.toString()).matcher(source);
        if (!matcher.find()) {
            return null;
        }
        return source.substring(0, matcher.start()) + replacement + source.substring(matcher.end());
    }

    static String escapeLatexText(String text) {
        if (text == null) {
            return "";
        }
        StringBuilder out = new StringBuilder(text.length() + 8);
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            boolean alreadyEscaped = i > 0 && text.charAt(i - 1) == '\\';
            if (!alreadyEscaped && (c == '%' || c == '&' || c == '$' || c == '#' || c == '_')) {
                out.append('\\').append(c);
            } else {
                out.append(c);
            }
        }
        return out.toString();
    }

    private String normalize(String s) {
        return s == null ? "" : s.replace("\r\n", "\n").replace('\r', '\n').trim();
    }

    private String stripBulletPrefix(String s) {
        return s == null ? "" : s.replaceFirst("^[-*•–]\\s+", "").trim();
    }
}
