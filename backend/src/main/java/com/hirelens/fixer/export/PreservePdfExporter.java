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
import com.hirelens.resume.parser.PdfBoxParser;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.contentstream.operator.Operator;
import org.apache.pdfbox.cos.COSArray;
import org.apache.pdfbox.cos.COSBase;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.cos.COSNumber;
import org.apache.pdfbox.cos.COSString;
import org.apache.pdfbox.pdfparser.PDFStreamParser;
import org.apache.pdfbox.pdfwriter.ContentStreamWriter;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDResources;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.common.PDStream;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.pdmodel.font.PDSimpleFont;
import org.apache.pdfbox.pdmodel.interactive.action.PDActionURI;
import org.apache.pdfbox.pdmodel.interactive.annotation.PDAnnotation;
import org.apache.pdfbox.pdmodel.interactive.annotation.PDAnnotationLink;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.text.TextPosition;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * Mode A (Preserve Original Design) exporter for PDF resumes using Apache PDFBox 3.0.4.
 *
 * <p>Strategy:
 * <ul>
 *   <li>When 0 suggestions are approved, returns the exact original PDF bytes untouched.</li>
 *   <li>When suggestions are approved, inspects page geometry, baseline-aligned sibling columns
 *       (dates / tech stacks), clickable {@code PDAnnotationLink} bounding boxes, font subsetting,
 *       and content-stream text operators.</li>
 *   <li>Rewrites a {@code Tj}/{@code TJ} text operator in-place ONLY when:
 *     (1) the exact target segment matches cleanly on a single line,
 *     (2) the edit does not overlap any clickable hyperlink annotation,
 *     (3) the original font is a non-subsetted simple font that cleanly encodes every character
 *         of the replacement (never switching serif to sans-serif or emitting garbled glyphs),
 *     (4) the replacement fits within the available horizontal width without clipping, overflowing,
 *         colliding with right-aligned dates/links, or adding pages, and
 *     (5) post-export re-parsing confirms identical page count, identical hyperlink count, and
 *         clean selectable text with no duplicate ghost text.</li>
 *   <li>Any edit that cannot satisfy all safety checks (including LaTeX subsetted fonts like CMR10
 *       or multi-line reflow edits) is explicitly flagged as {@code MANUAL_REVIEW_REQUIRED} rather
 *       than silently corrupting the resume layout or rasterizing the PDF.</li>
 * </ul>
 */
@Component
public class PreservePdfExporter {

    private static final float SIBLING_COLUMN_GAP_PT = 16.0f;
    private static final float RIGHT_SIBLING_PADDING_PT = 8.0f;
    private static final float LINK_COLLISION_PADDING_PT = 1.0f;

    private final PdfBoxParser pdfBoxParser;

    public PreservePdfExporter(PdfBoxParser pdfBoxParser) {
        this.pdfBoxParser = pdfBoxParser;
    }

    public record PreservationOutcome(
            byte[] exportedBytes,
            ExportPreservationReport report) {
    }

    public PreservationOutcome evaluateAndExport(byte[] originalPdfBytes, ResumeFixerSession session) {
        if (originalPdfBytes == null || originalPdfBytes.length == 0) {
            throw new HireLensException(
                    ErrorCode.CONFLICT,
                    "Original PDF binary is unavailable for this resume. Re-upload the original PDF to use Preserve Original Design mode, or choose ATS-Friendly Template mode.");
        }

        ParsedDocument originalParsed = pdfBoxParser.parse(originalPdfBytes, session.getOriginalFileName());
        int originalPageCount = Math.max(1, originalParsed.pageCount());
        int originalLinkCount = originalParsed.extractedLinks().size();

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

        // Zero approved edits -> return exact immutable original PDF bytes untouched
        if (approvedEdits.isEmpty()) {
            HyperlinkAudit linkAudit = new HyperlinkAudit(
                    originalLinkCount,
                    originalLinkCount,
                    false,
                    originalLinkCount > 0
                            ? "All " + originalLinkCount + " clickable PDF hyperlink annotation(s) preserved untouched."
                            : "Original PDF contains no embedded URI annotations.");
            ExportPreservationReport report = new ExportPreservationReport(
                    ExportMode.PRESERVE_ORIGINAL_DESIGN,
                    "PDF",
                    true,
                    PreservationStatus.FULL_PRESERVATION,
                    true,
                    true,
                    false,
                    originalPageCount,
                    originalPageCount,
                    false,
                    false,
                    true,
                    linkAudit,
                    List.of(),
                    List.copyOf(checks));
            return new PreservationOutcome(originalPdfBytes.clone(), report);
        }

        List<String> layoutWarnings = new ArrayList<>();
        boolean overflowDetected = false;
        boolean anyManualReview = false;
        List<AppliedReplacement> plannedReplacements = new ArrayList<>();

        byte[] candidateExportBytes = null;

        try (PDDocument document = Loader.loadPDF(originalPdfBytes);
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {

            Map<Integer, List<TextSegment>> segmentsByPage = extractLayoutSegments(document);
            Map<Integer, List<PDRectangle>> linkRectsByPage = extractLinkRectangles(document);
            Map<Integer, Float> rightEdgeByPage = computeContentRightEdges(document, segmentsByPage);

            for (FixerSuggestion suggestion : approvedEdits) {
                String original = normalizeSingleSpace(suggestion.getOriginalText());
                String replacement = normalizeSingleSpace(suggestion.getActiveText());

                if (!StringUtils.hasText(original) || !StringUtils.hasText(replacement)) {
                    anyManualReview = true;
                    checks.add(new SuggestionPreservationStatus(
                            suggestion.getId(),
                            suggestion.getSectionId(),
                            suggestion.getOriginalText(),
                            suggestion.getActiveText(),
                            SuggestionApplyStatus.MANUAL_REVIEW_REQUIRED,
                            "Approved edit has no exact original line anchor to update safely in-place."));
                    continue;
                }

                if (suggestion.getActiveText().contains("\n")) {
                    anyManualReview = true;
                    overflowDetected = true;
                    layoutWarnings.add("Approved edit '" + suggestion.getId()
                            + "' spans multiple lines, which cannot be reflowed in a fixed-coordinate PDF without altering vertical spacing or page count.");
                    checks.add(new SuggestionPreservationStatus(
                            suggestion.getId(),
                            suggestion.getSectionId(),
                            original,
                            replacement,
                            SuggestionApplyStatus.MANUAL_REVIEW_REQUIRED,
                            "Multi-line replacement cannot be safely reflowed in a fixed-coordinate PDF without risking layout shift or page overflow. Apply in your original LaTeX/DOCX source."));
                    continue;
                }

                TextSegment matched = findMatchingSegment(segmentsByPage, original);
                if (matched == null) {
                    anyManualReview = true;
                    checks.add(new SuggestionPreservationStatus(
                            suggestion.getId(),
                            suggestion.getSectionId(),
                            original,
                            replacement,
                            SuggestionApplyStatus.MANUAL_REVIEW_REQUIRED,
                            "Original text spans multiple visual PDF lines or styled segments and cannot be replaced cleanly in-place without reflowing the layout. Apply via LaTeX (.tex) source patcher or manual edit."));
                    continue;
                }

                // 1. Hyperlink collision guard
                List<PDRectangle> pageLinks = linkRectsByPage.getOrDefault(matched.pageIndex(), List.of());
                if (overlapsAnyLink(matched, pageLinks)) {
                    anyManualReview = true;
                    layoutWarnings.add("Approved edit '" + suggestion.getId()
                            + "' overlaps an embedded clickable hyperlink annotation on page "
                            + matched.pageNumber() + " and was blocked to protect link integrity.");
                    checks.add(new SuggestionPreservationStatus(
                            suggestion.getId(),
                            suggestion.getSectionId(),
                            original,
                            replacement,
                            SuggestionApplyStatus.MANUAL_REVIEW_REQUIRED,
                            "Target line overlaps a clickable PDF hyperlink annotation; flagged for manual review so link destination and bounding box are not broken."));
                    continue;
                }

                // 2. Font subsetting & encodability guard (critical for LaTeX-compiled PDFs!)
                PDFont font = matched.font();
                if (!isSafeInPlaceEditableFont(font)) {
                    anyManualReview = true;
                    String fontLabel = font != null && font.getName() != null ? font.getName() : "embedded custom font";
                    layoutWarnings.add("Page " + matched.pageNumber() + " uses subsetted/custom font '"
                            + fontLabel + "' (common in LaTeX PDFs). In-place PDF editing is blocked to prevent typography mismatch or broken glyphs.");
                    checks.add(new SuggestionPreservationStatus(
                            suggestion.getId(),
                            suggestion.getSectionId(),
                            original,
                            replacement,
                            SuggestionApplyStatus.MANUAL_REVIEW_REQUIRED,
                            "Original PDF uses subsetted/custom font '" + fontLabel
                                    + "' that cannot safely encode arbitrary replacement text in-place without changing typography. Use the optional LaTeX (.tex) patcher or update your original source file."));
                    continue;
                }

                String effectiveReplacement = buildEffectiveReplacement(matched.text(), original, replacement);
                byte[] encodedReplacement;
                float replacementWidth;
                try {
                    encodedReplacement = font.encode(effectiveReplacement);
                    replacementWidth = (font.getStringWidth(effectiveReplacement) / 1000f) * matched.fontSize();
                } catch (IOException | IllegalArgumentException ex) {
                    anyManualReview = true;
                    checks.add(new SuggestionPreservationStatus(
                            suggestion.getId(),
                            suggestion.getSectionId(),
                            original,
                            replacement,
                            SuggestionApplyStatus.MANUAL_REVIEW_REQUIRED,
                            "Original PDF font cannot encode all characters in the approved replacement without switching fonts; flagged for manual review."));
                    continue;
                }

                // 3. Horizontal width / right-aligned sibling collision / overflow guard
                Float rightSiblingX = findNearestRightSiblingX(
                        segmentsByPage.getOrDefault(matched.pageIndex(), List.of()), matched);
                float maxAllowedX = rightSiblingX != null
                        ? rightSiblingX - RIGHT_SIBLING_PADDING_PT
                        : rightEdgeByPage.getOrDefault(matched.pageIndex(), matched.maxX() + 20f);
                float availableWidth = Math.max(0f, maxAllowedX - matched.minX());

                if (replacementWidth > availableWidth + 0.5f) {
                    anyManualReview = true;
                    overflowDetected = true;
                    String boundaryDesc = rightSiblingX != null
                            ? "right-aligned column (date/tech stack/link)"
                            : "page right margin";
                    layoutWarnings.add("Overflow detected for '" + suggestion.getId() + "' on page "
                            + matched.pageNumber() + ": replacement needs " + Math.round(replacementWidth)
                            + "pt, exceeding available " + Math.round(availableWidth)
                            + "pt before " + boundaryDesc + ".");
                    checks.add(new SuggestionPreservationStatus(
                            suggestion.getId(),
                            suggestion.getSectionId(),
                            original,
                            replacement,
                            SuggestionApplyStatus.MANUAL_REVIEW_REQUIRED,
                            "Replacement text (" + Math.round(replacementWidth) + "pt) exceeds available single-line width ("
                                    + Math.round(availableWidth) + "pt before " + boundaryDesc
                                    + "). Shorten the edit or apply it in your original LaTeX/DOCX source."));
                    continue;
                }

                // 4. Content-stream operator replacement (in-place, selectable, non-rasterized)
                PDPage page = document.getPage(matched.pageIndex());
                boolean rewritten = rewriteSingleTextOperatorInStream(
                        document, page, matched.text(), encodedReplacement, font);
                if (!rewritten) {
                    anyManualReview = true;
                    checks.add(new SuggestionPreservationStatus(
                            suggestion.getId(),
                            suggestion.getSectionId(),
                            original,
                            replacement,
                            SuggestionApplyStatus.MANUAL_REVIEW_REQUIRED,
                            "Text is split across multiple low-level PDF drawing operators and cannot be rewritten safely in-place without risking visual misalignment. Apply via LaTeX (.tex) source or manual edit."));
                    continue;
                }

                plannedReplacements.add(new AppliedReplacement(
                        suggestion.getId(), matched.text(), effectiveReplacement));
                checks.add(new SuggestionPreservationStatus(
                        suggestion.getId(),
                        suggestion.getSectionId(),
                        original,
                        effectiveReplacement,
                        SuggestionApplyStatus.APPLIED_IN_PLACE,
                        "Applied in-place on page " + matched.pageNumber()
                                + " using original font (" + font.getName() + ", "
                                + Math.round(matched.fontSize() * 10.0) / 10.0
                                + "pt) within original line bounds."));
            }

            if (!anyManualReview) {
                document.save(out);
                candidateExportBytes = out.toByteArray();
            }
        } catch (IOException ex) {
            throw new HireLensException(
                    ErrorCode.INTERNAL_ERROR,
                    "Failed to inspect or preserve original PDF layout.",
                    ex);
        }

        // 5. Post-export verification: page count, clickable hyperlinks, selectable text parity
        int outputPageCount = originalPageCount;
        int preservedLinkCount = originalLinkCount;
        boolean brokenLinkRisk = false;

        if (!anyManualReview && candidateExportBytes != null) {
            ParsedDocument verifiedExport = pdfBoxParser.parse(candidateExportBytes, session.getOriginalFileName());
            outputPageCount = Math.max(1, verifiedExport.pageCount());
            preservedLinkCount = verifiedExport.extractedLinks().size();

            if (outputPageCount != originalPageCount) {
                anyManualReview = true;
                overflowDetected = true;
                layoutWarnings.add("Post-export check detected page count changed from "
                        + originalPageCount + " to " + outputPageCount + "; export blocked to protect layout.");
            }
            if (preservedLinkCount < originalLinkCount) {
                anyManualReview = true;
                brokenLinkRisk = true;
                layoutWarnings.add("Post-export check detected hyperlink count dropped from "
                        + originalLinkCount + " to " + preservedLinkCount + "; export blocked.");
            }

            String exportedText = verifiedExport.extractedText();
            for (AppliedReplacement rep : plannedReplacements) {
                if (!exportedText.contains(rep.replacementText())) {
                    anyManualReview = true;
                    layoutWarnings.add("Post-export selectable-text verification could not confirm approved edit '"
                            + rep.suggestionId() + "' cleanly.");
                }
                if (!rep.originalText().equals(rep.replacementText())
                        && exportedText.contains(rep.originalText())) {
                    anyManualReview = true;
                    layoutWarnings.add("Post-export check detected leftover original text for '"
                            + rep.suggestionId() + "'; flagged for manual review.");
                }
            }
        }

        HyperlinkAudit linkAudit = new HyperlinkAudit(
                originalLinkCount,
                preservedLinkCount,
                brokenLinkRisk,
                brokenLinkRisk
                        ? "Expected " + originalLinkCount + " PDF hyperlink annotation(s), verified " + preservedLinkCount + "."
                        : (originalLinkCount > 0
                                ? "All " + preservedLinkCount + " clickable PDF hyperlink annotation(s) preserved intact."
                                : "Original PDF contains no embedded URI annotations."));

        PreservationStatus status = anyManualReview
                ? PreservationStatus.MANUAL_REVIEW_REQUIRED
                : PreservationStatus.FULL_PRESERVATION;

        ExportPreservationReport report = new ExportPreservationReport(
                ExportMode.PRESERVE_ORIGINAL_DESIGN,
                "PDF",
                true,
                status,
                !anyManualReview,
                !anyManualReview,
                false,
                originalPageCount,
                outputPageCount,
                outputPageCount != originalPageCount,
                overflowDetected,
                true,
                linkAudit,
                List.copyOf(layoutWarnings),
                List.copyOf(checks));

        return new PreservationOutcome(anyManualReview ? null : candidateExportBytes, report);
    }

    private record AppliedReplacement(String suggestionId, String originalText, String replacementText) {}

    private record TextSegment(
            int pageIndex,
            int pageNumber,
            String text,
            float minX,
            float maxX,
            float baselineY,
            float minY,
            float maxY,
            PDFont font,
            float fontSize) {}

    private Map<Integer, List<TextSegment>> extractLayoutSegments(PDDocument document) throws IOException {
        Map<Integer, List<TextSegment>> byPage = new HashMap<>();
        for (int p = 0; p < document.getNumberOfPages(); p++) {
            PDPage page = document.getPage(p);
            PDRectangle cropBox = page.getCropBox();
            int pageIndex = p;
            int pageNum = p + 1;
            List<TextSegment> segments = new ArrayList<>();

            PDFTextStripper collector = new PDFTextStripper() {
                @Override
                protected void writeString(String text, List<TextPosition> textPositions) {
                    if (textPositions == null || textPositions.isEmpty()) {
                        return;
                    }
                    // Split into distinct horizontal segments whenever a column gap exists (preserves right-aligned dates/tech stacks!)
                    List<List<TextPosition>> groups = new ArrayList<>();
                    List<TextPosition> current = new ArrayList<>();
                    for (TextPosition tp : textPositions) {
                        if (!current.isEmpty()) {
                            TextPosition prev = current.get(current.size() - 1);
                            float gap = tp.getXDirAdj() - prev.getEndX();
                            float threshold = Math.max(SIBLING_COLUMN_GAP_PT, prev.getFontSizeInPt() * 1.8f);
                            if (gap > threshold) {
                                groups.add(current);
                                current = new ArrayList<>();
                            }
                        }
                        current.add(tp);
                    }
                    if (!current.isEmpty()) {
                        groups.add(current);
                    }

                    for (List<TextPosition> group : groups) {
                        StringBuilder sb = new StringBuilder();
                        float minX = Float.MAX_VALUE;
                        float maxX = Float.MIN_VALUE;
                        float baselineY = 0f;
                        float maxHeight = 0f;
                        PDFont firstFont = null;
                        float fontSize = 10f;

                        for (TextPosition tp : group) {
                            sb.append(tp.getUnicode());
                            if (!tp.getUnicode().isBlank()) {
                                minX = Math.min(minX, tp.getXDirAdj());
                                maxX = Math.max(maxX, tp.getEndX());
                                baselineY = cropBox.getUpperRightY() - tp.getYDirAdj();
                                maxHeight = Math.max(maxHeight, tp.getHeightDir());
                                if (firstFont == null && tp.getFont() != null) {
                                    firstFont = tp.getFont();
                                    fontSize = tp.getFontSizeInPt() > 0 ? tp.getFontSizeInPt() : 10f;
                                }
                            }
                        }
                        String segText = sb.toString().trim();
                        if (!segText.isEmpty() && minX < Float.MAX_VALUE && firstFont != null) {
                            float minY = baselineY - (fontSize * 0.25f);
                            float maxY = baselineY + Math.max(maxHeight, fontSize * 0.85f);
                            segments.add(new TextSegment(
                                    pageIndex, pageNum, segText, minX, maxX, baselineY, minY, maxY, firstFont, fontSize));
                        }
                    }
                }
            };
            collector.setSortByPosition(true);
            collector.setStartPage(pageNum);
            collector.setEndPage(pageNum);
            collector.getText(document);
            byPage.put(pageIndex, segments);
        }
        return byPage;
    }

    private Map<Integer, List<PDRectangle>> extractLinkRectangles(PDDocument document) {
        Map<Integer, List<PDRectangle>> map = new HashMap<>();
        for (int p = 0; p < document.getNumberOfPages(); p++) {
            List<PDRectangle> rects = new ArrayList<>();
            try {
                for (PDAnnotation ann : document.getPage(p).getAnnotations()) {
                    if (ann instanceof PDAnnotationLink link
                            && link.getAction() instanceof PDActionURI
                            && link.getRectangle() != null) {
                        rects.add(link.getRectangle());
                    }
                }
            } catch (IOException | RuntimeException ignored) {
                // Ignore malformed annotations
            }
            map.put(p, rects);
        }
        return map;
    }

    private Map<Integer, Float> computeContentRightEdges(
            PDDocument document, Map<Integer, List<TextSegment>> segmentsByPage) {
        Map<Integer, Float> rightEdges = new HashMap<>();
        for (int p = 0; p < document.getNumberOfPages(); p++) {
            PDRectangle cropBox = document.getPage(p).getCropBox();
            List<TextSegment> segs = segmentsByPage.getOrDefault(p, List.of());
            float minLeft = segs.stream().map(TextSegment::minX).min(Float::compare).orElse(36f);
            float maxRight = segs.stream().map(TextSegment::maxX).max(Float::compare).orElse(cropBox.getWidth() - 36f);
            float symmetricRight = cropBox.getWidth() - Math.max(18f, Math.min(minLeft, 54f));
            rightEdges.put(p, Math.min(cropBox.getWidth() - 18f, Math.max(maxRight, symmetricRight)));
        }
        return rightEdges;
    }

    private TextSegment findMatchingSegment(
            Map<Integer, List<TextSegment>> segmentsByPage, String original) {
        String cleanOriginal = stripBulletPrefix(original);
        for (List<TextSegment> segs : segmentsByPage.values()) {
            for (TextSegment seg : segs) {
                String segNorm = normalizeSingleSpace(seg.text());
                if (segNorm.equals(original) || segNorm.contains(original)) {
                    return seg;
                }
                if (!cleanOriginal.isEmpty() && (segNorm.equals(cleanOriginal) || segNorm.contains(cleanOriginal))) {
                    return seg;
                }
            }
        }
        return null;
    }

    private String buildEffectiveReplacement(String segmentText, String original, String replacement) {
        String segNorm = normalizeSingleSpace(segmentText);
        if (segNorm.contains(original)) {
            return segNorm.replace(original, replacement);
        }
        String cleanOriginal = stripBulletPrefix(original);
        String cleanReplacement = stripBulletPrefix(replacement);
        if (!cleanOriginal.isEmpty() && segNorm.contains(cleanOriginal)) {
            return segNorm.replace(cleanOriginal, cleanReplacement);
        }
        return replacement;
    }

    private boolean overlapsAnyLink(TextSegment seg, List<PDRectangle> links) {
        for (PDRectangle r : links) {
            boolean xOverlap = seg.minX() <= (r.getUpperRightX() + LINK_COLLISION_PADDING_PT)
                    && seg.maxX() >= (r.getLowerLeftX() - LINK_COLLISION_PADDING_PT);
            boolean yOverlap = seg.minY() <= (r.getUpperRightY() + LINK_COLLISION_PADDING_PT)
                    && seg.maxY() >= (r.getLowerLeftY() - LINK_COLLISION_PADDING_PT);
            if (xOverlap && yOverlap) {
                return true;
            }
        }
        return false;
    }

    private Float findNearestRightSiblingX(List<TextSegment> pageSegments, TextSegment target) {
        float yTolerance = Math.max(4.0f, target.fontSize() * 0.6f);
        return pageSegments.stream()
                .filter(other -> other != target)
                .filter(other -> Math.abs(other.baselineY() - target.baselineY()) <= yTolerance)
                .filter(other -> other.minX() > target.maxX() + 4.0f)
                .map(TextSegment::minX)
                .min(Comparator.naturalOrder())
                .orElse(null);
    }

    /**
     * Only non-subsetted simple fonts (Standard-14 / WinAnsi) can have raw content-stream strings
     * safely re-encoded in-place without risking missing subset glyphs or typography mismatch.
     * Embedded subsetted fonts (e.g., LaTeX {@code ABCDEF+CMR10} or CID Type0 fonts) return false.
     */
    private boolean isSafeInPlaceEditableFont(PDFont font) {
        if (!(font instanceof PDSimpleFont)) {
            return false;
        }
        String name = font.getName();
        if (name == null) {
            return false;
        }
        // Embedded subsetted font names follow the PDF spec prefix "XXXXXX+FontName"
        if (font.isEmbedded() && name.length() > 7 && name.charAt(6) == '+') {
            return false;
        }
        if (font.isEmbedded()) {
            // Even non-prefixed embedded custom fonts may omit glyphs for arbitrary edits
            String upper = name.toUpperCase(Locale.ROOT);
            boolean standard14 = upper.contains("HELVETICA")
                    || upper.contains("TIMES")
                    || upper.contains("COURIER");
            return standard14;
        }
        return true;
    }

    private boolean rewriteSingleTextOperatorInStream(
            PDDocument document,
            PDPage page,
            String targetSegmentText,
            byte[] encodedReplacement,
            PDFont expectedFont) throws IOException {
        PDFStreamParser parser = new PDFStreamParser(page);
        List<Object> tokens = parser.parse();
        PDResources resources = page.getResources();
        PDFont activeFont = null;
        String targetNorm = normalizeSingleSpace(targetSegmentText);

        boolean replaced = false;
        for (int i = 0; i < tokens.size(); i++) {
            Object token = tokens.get(i);
            if (!(token instanceof Operator op)) {
                continue;
            }
            String opName = op.getName();
            if ("Tf".equals(opName) && i >= 2 && tokens.get(i - 2) instanceof COSName fontKey && resources != null) {
                try {
                    activeFont = resources.getFont(fontKey);
                } catch (IOException ignored) {
                    activeFont = null;
                }
                continue;
            }
            if ("Tj".equals(opName) && i >= 1 && tokens.get(i - 1) instanceof COSString cosStr) {
                String decoded = decodeCosString(cosStr, activeFont != null ? activeFont : expectedFont);
                if (normalizeSingleSpace(decoded).equals(targetNorm)) {
                    tokens.set(i - 1, new COSString(encodedReplacement));
                    replaced = true;
                    break;
                }
            } else if ("TJ".equals(opName) && i >= 1 && tokens.get(i - 1) instanceof COSArray cosArray) {
                String decoded = decodeCosArray(cosArray, activeFont != null ? activeFont : expectedFont);
                if (normalizeSingleSpace(decoded).equals(targetNorm)) {
                    COSArray replacementArray = new COSArray();
                    replacementArray.add(new COSString(encodedReplacement));
                    tokens.set(i - 1, replacementArray);
                    replaced = true;
                    break;
                }
            }
        }

        if (!replaced) {
            return false;
        }

        PDStream updatedStream = new PDStream(document);
        try (OutputStream os = updatedStream.createOutputStream(COSName.FLATE_DECODE)) {
            ContentStreamWriter writer = new ContentStreamWriter(os);
            writer.writeTokens(tokens);
        }
        page.setContents(updatedStream);
        return true;
    }

    private String decodeCosString(COSString cosString, PDFont font) {
        if (font == null) {
            return cosString.getString();
        }
        try {
            byte[] bytes = cosString.getBytes();
            StringBuilder sb = new StringBuilder();
            for (byte b : bytes) {
                String uni = font.toUnicode(b & 0xFF);
                if (uni != null) {
                    sb.append(uni);
                }
            }
            return sb.length() > 0 ? sb.toString() : cosString.getString();
        } catch (RuntimeException ex) {
            return cosString.getString();
        }
    }

    private String decodeCosArray(COSArray array, PDFont font) {
        StringBuilder sb = new StringBuilder();
        for (COSBase item : array) {
            if (item instanceof COSString cs) {
                sb.append(decodeCosString(cs, font));
            } else if (item instanceof COSNumber num && num.floatValue() < -150f) {
                sb.append(' ');
            }
        }
        return sb.toString();
    }

    private String normalizeSingleSpace(String s) {
        if (s == null) {
            return "";
        }
        return s.replace("\r\n", " ").replace('\n', ' ').replace('\r', ' ').replaceAll("\\s+", " ").trim();
    }

    private String stripBulletPrefix(String line) {
        return line == null ? "" : line.replaceFirst("^[-*•–]\\s+", "").trim();
    }
}
