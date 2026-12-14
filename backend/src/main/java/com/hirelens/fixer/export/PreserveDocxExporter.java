package com.hirelens.fixer.export;

import com.hirelens.agent.fixer.FixerChangeType;
import com.hirelens.common.exception.ErrorCode;
import com.hirelens.common.exception.HireLensException;
import com.hirelens.fixer.export.ExportPreservationReport.HyperlinkAudit;
import com.hirelens.fixer.export.ExportPreservationReport.PreservationStatus;
import com.hirelens.fixer.export.ExportPreservationReport.SuggestionApplyStatus;
import com.hirelens.fixer.export.ExportPreservationReport.SuggestionPreservationStatus;
import com.hirelens.fixer.model.FixerSuggestion;
import com.hirelens.fixer.model.ResumeFixerSession;
import com.hirelens.fixer.model.SuggestionStatus;
import com.hirelens.resume.parser.ParsedDocument;
import com.hirelens.resume.parser.PoiDocxParser;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.apache.poi.xwpf.usermodel.IBodyElement;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFFooter;
import org.apache.poi.xwpf.usermodel.XWPFHeader;
import org.apache.poi.xwpf.usermodel.XWPFHyperlinkRun;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFRun;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.apache.poi.xwpf.usermodel.XWPFTableCell;
import org.apache.poi.xwpf.usermodel.XWPFTableRow;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTTc;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * Mode A (Preserve Original Design) exporter for DOCX resumes.
 * Edits a fresh copy of the original OOXML document in-place using Apache POI 5.4.0 so styles,
 * fonts, alignment, tab stops, tables, bullets, borders, and hyperlinks remain intact.
 */
@Component
public class PreserveDocxExporter {

    private static final double PARAGRAPH_EXPANSION_WARNING_RATIO = 1.30;
    private static final double TOTAL_WORD_EXPANSION_WARNING_RATIO = 1.12;

    private final PoiDocxParser docxParser;

    public PreserveDocxExporter(PoiDocxParser docxParser) {
        this.docxParser = docxParser;
    }

    public record PreservationOutcome(
            byte[] exportedBytes,
            ExportPreservationReport report) {
    }

    public PreservationOutcome evaluateAndExport(byte[] originalDocxBytes, ResumeFixerSession session) {
        if (originalDocxBytes == null || originalDocxBytes.length == 0) {
            throw new HireLensException(
                    ErrorCode.CONFLICT,
                    "Original DOCX binary is unavailable for this resume. Re-upload the original DOCX to use Preserve Original Design mode, or choose ATS-Friendly Template mode.");
        }

        ParsedDocument originalParsed = docxParser.parse(originalDocxBytes, session.getOriginalFileName());
        int originalPageCount = Math.max(1, originalParsed.pageCount());
        int originalLinkCount = originalParsed.extractedLinks().size();
        int originalWordCount = countWords(originalParsed.extractedText());

        List<SuggestionPreservationStatus> checks = new ArrayList<>();
        List<FixerSuggestion> approvedEdits = new ArrayList<>();
        for (FixerSuggestion suggestion : session.getSuggestions()) {
            if (suggestion.getStatus() != SuggestionStatus.APPROVED) {
                checks.add(new SuggestionPreservationStatus(
                        suggestion.getId(),
                        suggestion.getSectionId(),
                        suggestion.getOriginalText(),
                        null,
                        SuggestionApplyStatus.EXCLUDED_UNAPPROVED,
                        "Excluded because status is " + suggestion.getStatus() + "."));
                continue;
            }
            if (suggestion.getChangeType() == FixerChangeType.MISSING_SKILL_RECOMMENDATION
                    && !suggestion.isManuallyEdited()) {
                checks.add(new SuggestionPreservationStatus(
                        suggestion.getId(),
                        suggestion.getSectionId(),
                        suggestion.getOriginalText(),
                        null,
                        SuggestionApplyStatus.EXCLUDED_UNAPPROVED,
                        "Advisory missing-skill note requires manual candidate wording before insertion."));
                continue;
            }
            approvedEdits.add(suggestion);
        }

        // Zero approved edits -> return exact untouched immutable original DOCX bytes
        if (approvedEdits.isEmpty()) {
            HyperlinkAudit linkAudit = new HyperlinkAudit(
                    originalLinkCount,
                    originalLinkCount,
                    false,
                    originalLinkCount > 0
                            ? "All " + originalLinkCount + " embedded DOCX hyperlink(s) preserved untouched."
                            : "Original DOCX contains no embedded hyperlinks.");
            ExportPreservationReport report = new ExportPreservationReport(
                    ExportMode.PRESERVE_ORIGINAL_DESIGN,
                    "DOCX",
                    true,
                    PreservationStatus.FULL_PRESERVATION,
                    true,
                    false,
                    true,
                    originalPageCount,
                    originalPageCount,
                    false,
                    false,
                    true,
                    linkAudit,
                    List.of(),
                    List.copyOf(checks));
            return new PreservationOutcome(originalDocxBytes.clone(), report);
        }

        List<String> layoutWarnings = new ArrayList<>();
        boolean overflowDetected = false;
        boolean anyManualReview = false;

        byte[] outputBytes;
        try (XWPFDocument document = new XWPFDocument(new ByteArrayInputStream(originalDocxBytes));
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {

            List<XWPFParagraph> allParagraphs = collectAllParagraphs(document);

            for (FixerSuggestion suggestion : approvedEdits) {
                String original = normalizeText(suggestion.getOriginalText());
                String replacement = normalizeText(suggestion.getActiveText());
                if (!StringUtils.hasText(original) || !StringUtils.hasText(replacement)) {
                    anyManualReview = true;
                    checks.add(new SuggestionPreservationStatus(
                            suggestion.getId(),
                            suggestion.getSectionId(),
                            suggestion.getOriginalText(),
                            suggestion.getActiveText(),
                            SuggestionApplyStatus.MANUAL_REVIEW_REQUIRED,
                            "Approved edit has no exact original anchor text to replace safely without altering layout."));
                    continue;
                }

                ParagraphEditResult editResult = applyInPlaceToParagraphs(allParagraphs, original, replacement);
                if (editResult.applied()) {
                    checks.add(new SuggestionPreservationStatus(
                            suggestion.getId(),
                            suggestion.getSectionId(),
                            original,
                            replacement,
                            SuggestionApplyStatus.APPLIED_IN_PLACE,
                            "Applied in-place while preserving paragraph styles, alignment, fonts, and hyperlinks."));
                    if (editResult.expansionRatio() > PARAGRAPH_EXPANSION_WARNING_RATIO
                            && replacement.length() - original.length() >= 30) {
                        overflowDetected = true;
                        layoutWarnings.add("Approved edit '" + suggestion.getId()
                                + "' expands paragraph text by "
                                + Math.round((editResult.expansionRatio() - 1.0) * 100)
                                + "% — verify line wrapping does not push content onto an extra page.");
                    }
                } else {
                    anyManualReview = true;
                    checks.add(new SuggestionPreservationStatus(
                            suggestion.getId(),
                            suggestion.getSectionId(),
                            original,
                            replacement,
                            SuggestionApplyStatus.MANUAL_REVIEW_REQUIRED,
                            editResult.failureReason()));
                }
            }

            document.write(out);
            outputBytes = out.toByteArray();
        } catch (IOException ex) {
            throw new HireLensException(
                    ErrorCode.INTERNAL_ERROR,
                    "Failed to process original DOCX while preserving layout.",
                    ex);
        }

        // Verify hyperlinks and word/page expansion on exported DOCX bytes
        ParsedDocument exportedParsed = docxParser.parse(outputBytes, session.getOriginalFileName());
        int preservedLinkCount = exportedParsed.extractedLinks().size();
        boolean brokenLinkRisk = preservedLinkCount < originalLinkCount;
        if (brokenLinkRisk) {
            anyManualReview = true;
            layoutWarnings.add("Hyperlink verification detected " + preservedLinkCount
                    + " of " + originalLinkCount + " original DOCX hyperlinks after edit.");
        }

        int exportedWordCount = countWords(exportedParsed.extractedText());
        int estimatedOutputPages = originalPageCount;
        if (originalWordCount > 0
                && (double) exportedWordCount / originalWordCount > TOTAL_WORD_EXPANSION_WARNING_RATIO
                && exportedWordCount - originalWordCount >= 35) {
            overflowDetected = true;
            estimatedOutputPages = Math.max(originalPageCount + 1, exportedParsed.pageCount());
            layoutWarnings.add("Approved edits increased resume word count from " + originalWordCount
                    + " to " + exportedWordCount
                    + " words, which may expand a tight layout from " + originalPageCount
                    + " to " + estimatedOutputPages + " pages.");
        }
        boolean pageCountChanged = estimatedOutputPages != originalPageCount;

        if (anyManualReview) {
            layoutWarnings.add("One or more approved edits could not be safely applied in-place without risking broken hyperlinks or layout changes. Review flagged items below.");
        }

        HyperlinkAudit linkAudit = new HyperlinkAudit(
                originalLinkCount,
                preservedLinkCount,
                brokenLinkRisk,
                brokenLinkRisk
                        ? "Expected " + originalLinkCount + " DOCX hyperlink(s), found " + preservedLinkCount + "."
                        : (originalLinkCount > 0
                                ? "All " + preservedLinkCount + " DOCX hyperlink(s) verified intact."
                                : "Original DOCX contains no embedded hyperlinks."));

        PreservationStatus status = anyManualReview
                ? PreservationStatus.MANUAL_REVIEW_REQUIRED
                : PreservationStatus.FULL_PRESERVATION;

        ExportPreservationReport report = new ExportPreservationReport(
                ExportMode.PRESERVE_ORIGINAL_DESIGN,
                "DOCX",
                true,
                status,
                !anyManualReview,
                false,
                !anyManualReview,
                originalPageCount,
                estimatedOutputPages,
                pageCountChanged,
                overflowDetected,
                true,
                linkAudit,
                List.copyOf(layoutWarnings),
                List.copyOf(checks));

        return new PreservationOutcome(anyManualReview ? null : outputBytes, report);
    }

    private record ParagraphEditResult(boolean applied, double expansionRatio, String failureReason) {}

    private ParagraphEditResult applyInPlaceToParagraphs(
            List<XWPFParagraph> paragraphs, String original, String replacement) {
        String cleanOriginal = stripBulletPrefix(original);
        String cleanReplacement = stripBulletPrefix(replacement);

        for (XWPFParagraph paragraph : paragraphs) {
            String paraText = paragraph.getText();
            if (!StringUtils.hasText(paraText)) {
                continue;
            }

            // Try exact match first, then bullet-stripped match, then flexible whitespace match within this single paragraph
            MatchSpan match = findSpan(paraText, original);
            String effectiveReplacement = replacement;
            if (match == null && !cleanOriginal.equals(original)) {
                match = findSpan(paraText, cleanOriginal);
                if (match != null) {
                    effectiveReplacement = cleanReplacement;
                }
            }
            if (match == null) {
                match = findFlexibleWhitespaceSpan(paraText, cleanOriginal);
                if (match != null) {
                    effectiveReplacement = cleanReplacement;
                }
            }
            if (match == null) {
                continue;
            }

            // Map matched span across paragraph runs, refusing to touch any XWPFHyperlinkRun
            List<XWPFRun> runs = paragraph.getRuns();
            if (runs == null || runs.isEmpty()) {
                return new ParagraphEditResult(false, 1.0,
                        "Matched paragraph contains complex XML fields without directly editable text runs; flagged for manual review.");
            }

            int cursor = 0;
            List<RunSlice> slices = new ArrayList<>();
            boolean overlapsHyperlink = false;
            for (XWPFRun run : runs) {
                String runText = run.text();
                if (runText == null) {
                    runText = "";
                }
                int runStart = cursor;
                int runEnd = cursor + runText.length();
                cursor = runEnd;

                if (runEnd > match.start() && runStart < match.end()) {
                    if (run instanceof XWPFHyperlinkRun) {
                        overlapsHyperlink = true;
                        break;
                    }
                    slices.add(new RunSlice(run, runText, runStart, runEnd));
                }
            }

            if (overlapsHyperlink) {
                return new ParagraphEditResult(false, 1.0,
                        "Approved edit overlaps a clickable DOCX hyperlink run; flagged for manual review so the link destination is preserved.");
            }
            if (slices.isEmpty()) {
                return new ParagraphEditResult(false, 1.0,
                        "Matched text sits inside a hyperlink or unsupported OOXML element; flagged for manual review.");
            }

            // Replace text across the matched runs while keeping exact run styling and untouched surrounding runs
            for (int i = 0; i < slices.size(); i++) {
                RunSlice slice = slices.get(i);
                int localStart = Math.max(0, match.start() - slice.start());
                int localEnd = Math.min(slice.text().length(), match.end() - slice.start());
                String prefix = slice.text().substring(0, localStart);
                String suffix = slice.text().substring(localEnd);
                String updatedRunText = (i == 0)
                        ? prefix + effectiveReplacement + suffix
                        : prefix + suffix;
                setRunTextPreservingStyle(slice.run(), updatedRunText);
            }

            double ratio = original.isEmpty() ? 1.0 : (double) effectiveReplacement.length() / original.length();
            return new ParagraphEditResult(true, ratio, null);
        }

        return new ParagraphEditResult(false, 1.0,
                "Could not locate exact original text within a single DOCX paragraph (may span multiple paragraphs or complex XML); flagged for manual review to avoid altering layout.");
    }

    private void setRunTextPreservingStyle(XWPFRun run, String newText) {
        int existingCount = run.getCTR().sizeOfTArray();
        for (int i = existingCount - 1; i >= 1; i--) {
            run.getCTR().removeT(i);
        }
        run.setText(newText, 0);
    }

    private List<XWPFParagraph> collectAllParagraphs(XWPFDocument document) {
        List<XWPFParagraph> paragraphs = new ArrayList<>();
        for (IBodyElement el : document.getBodyElements()) {
            if (el instanceof XWPFParagraph p) {
                paragraphs.add(p);
            } else if (el instanceof XWPFTable table) {
                collectTableParagraphs(table, paragraphs, 0);
            }
        }
        for (XWPFHeader header : document.getHeaderList()) {
            paragraphs.addAll(header.getParagraphs());
        }
        for (XWPFFooter footer : document.getFooterList()) {
            paragraphs.addAll(footer.getParagraphs());
        }
        return paragraphs;
    }

    private void collectTableParagraphs(XWPFTable table, List<XWPFParagraph> out, int depth) {
        if (depth > 8) {
            return;
        }
        Set<CTTc> visited = Collections.newSetFromMap(new IdentityHashMap<>());
        for (XWPFTableRow row : table.getRows()) {
            for (XWPFTableCell cell : row.getTableCells()) {
                if (cell.getCTTc() != null && !visited.add(cell.getCTTc())) {
                    continue;
                }
                for (IBodyElement el : cell.getBodyElements()) {
                    if (el instanceof XWPFParagraph p) {
                        out.add(p);
                    } else if (el instanceof XWPFTable nested) {
                        collectTableParagraphs(nested, out, depth + 1);
                    }
                }
            }
        }
    }

    private record MatchSpan(int start, int end) {}

    private record RunSlice(XWPFRun run, String text, int start, int end) {}

    private MatchSpan findSpan(String haystack, String needle) {
        int idx = haystack.indexOf(needle);
        return idx >= 0 ? new MatchSpan(idx, idx + needle.length()) : null;
    }

    private MatchSpan findFlexibleWhitespaceSpan(String haystack, String needle) {
        String[] tokens = needle.trim().split("\\s+");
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
        Matcher m = Pattern.compile(regex.toString()).matcher(haystack);
        return m.find() ? new MatchSpan(m.start(), m.end()) : null;
    }

    private String normalizeText(String raw) {
        return raw == null ? "" : raw.replace("\r\n", "\n").replace('\r', '\n').trim();
    }

    private String stripBulletPrefix(String line) {
        return line == null ? "" : line.replaceFirst("^[-*•–]\\s+", "").trim();
    }

    private int countWords(String text) {
        if (!StringUtils.hasText(text)) {
            return 0;
        }
        return text.trim().split("\\s+").length;
    }
}
