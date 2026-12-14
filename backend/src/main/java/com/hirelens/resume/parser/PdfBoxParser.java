package com.hirelens.resume.parser;

import com.hirelens.common.exception.ErrorCode;
import com.hirelens.common.exception.HireLensException;
import com.hirelens.common.util.TextSanitizer;
import com.hirelens.config.ResumeIngestionProperties;
import com.hirelens.resume.model.ExtractedLink;
import com.hirelens.resume.model.ExtractedLink.LinkRect;
import com.hirelens.resume.model.ExtractedLink.LinkSource;
import java.awt.geom.Rectangle2D;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDResources;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.encryption.InvalidPasswordException;
import org.apache.pdfbox.pdmodel.interactive.action.PDAction;
import org.apache.pdfbox.pdmodel.interactive.action.PDActionURI;
import org.apache.pdfbox.pdmodel.interactive.annotation.PDAnnotation;
import org.apache.pdfbox.pdmodel.interactive.annotation.PDAnnotationLink;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.text.PDFTextStripperByArea;
import org.springframework.stereotype.Component;

@Component
public class PdfBoxParser implements DocumentParser {

    private final ResumeIngestionProperties properties;

    public PdfBoxParser(ResumeIngestionProperties properties) {
        this.properties = properties;
    }

    @Override
    public SupportedDocumentType supportedType() {
        return SupportedDocumentType.PDF;
    }

    @Override
    public ParsedDocument parse(byte[] fileBytes, String originalFileName) {
        try (PDDocument document = Loader.loadPDF(fileBytes)) {
            if (document.isEncrypted()) {
                throw new HireLensException(
                        ErrorCode.UNPROCESSABLE_DOCUMENT,
                        "Encrypted or password-protected PDF files are not supported. Remove protection and re-upload.");
            }

            int pageCount = document.getNumberOfPages();
            if (pageCount <= 0) {
                throw new HireLensException(
                        ErrorCode.UNPROCESSABLE_DOCUMENT,
                        "PDF document contains no pages.");
            }
            if (pageCount > properties.getMaxPdfPages()) {
                throw new HireLensException(
                        ErrorCode.UNPROCESSABLE_DOCUMENT,
                        "PDF has " + pageCount + " pages, which exceeds the maximum allowed limit of "
                                + properties.getMaxPdfPages() + " pages.");
            }

            PDFTextStripper stripper = new PDFTextStripper();
            stripper.setSortByPosition(true);

            StringBuilder fullText = new StringBuilder();
            List<Integer> emptyPageNumbers = new ArrayList<>();
            List<String> warnings = new ArrayList<>();
            List<ExtractedLink> annotationLinks = new ArrayList<>();
            boolean hasEmbeddedImages = false;
            int totalNonWhitespaceChars = 0;

            for (int pageNum = 1; pageNum <= pageCount; pageNum++) {
                PDPage page = document.getPage(pageNum - 1);
                if (pageHasImageXObject(page)) {
                    hasEmbeddedImages = true;
                }

                if (annotationLinks.size() < ResumeLinkNormalizer.MAX_EXTRACTED_LINKS * 2) {
                    annotationLinks.addAll(extractPageAnnotationLinks(page, pageNum));
                }

                stripper.setStartPage(pageNum);
                stripper.setEndPage(pageNum);
                String pageRaw = stripper.getText(document);
                String pageClean = TextSanitizer.normalizeExtractedText(pageRaw);

                int pageNonWs = TextSanitizer.countNonWhitespaceChars(pageClean);
                totalNonWhitespaceChars += pageNonWs;

                if (pageNonWs < properties.getNearlyEmptyPageCharThreshold()) {
                    emptyPageNumbers.add(pageNum);
                }

                if (!pageClean.isEmpty()) {
                    if (!fullText.isEmpty()) {
                        fullText.append("\n\n");
                    }
                    fullText.append(pageClean);
                }

                if (fullText.length() > properties.getMaxExtractedChars()) {
                    throw new HireLensException(
                            ErrorCode.UNPROCESSABLE_DOCUMENT,
                            "Extracted text exceeds the maximum allowed limit of "
                                    + properties.getMaxExtractedChars() + " characters.");
                }
            }

            String normalizedText = TextSanitizer.normalizeExtractedText(fullText.toString());
            if (normalizedText.length() > properties.getMaxExtractedChars()) {
                throw new HireLensException(
                        ErrorCode.UNPROCESSABLE_DOCUMENT,
                        "Extracted text exceeds the maximum allowed limit of "
                                + properties.getMaxExtractedChars() + " characters.");
            }

            int replacementCharCount = countReplacementChars(normalizedText);
            double avgCharsPerPage = (double) totalNonWhitespaceChars / pageCount;

            boolean likelyScanned = avgCharsPerPage < properties.getScannedCharsPerPageThreshold()
                    || (hasEmbeddedImages && emptyPageNumbers.size() == pageCount);

            if (likelyScanned) {
                warnings.add("Low selectable text density (" + Math.round(avgCharsPerPage)
                        + " non-whitespace chars/page) suggests this PDF may be scanned or image-based.");
            }
            if (!emptyPageNumbers.isEmpty()) {
                warnings.add("Empty or nearly empty page(s) detected: " + emptyPageNumbers + ".");
            }
            if (replacementCharCount > 0) {
                warnings.add("Detected " + replacementCharCount
                        + " unreadable glyph replacement character(s) (possible custom font encoding issue).");
            }
            if (hasHighBrokenLineRatio(normalizedText)) {
                warnings.add("High proportion of very short fragmented lines detected; multi-column or text-box layout may affect reading order.");
            }

            List<ExtractedLink> deduplicatedAnnotationLinks =
                    ResumeLinkNormalizer.mergeAndDeduplicate(annotationLinks, List.of());

            return new ParsedDocument(
                    SupportedDocumentType.PDF,
                    normalizedText,
                    pageCount,
                    emptyPageNumbers.size(),
                    List.copyOf(emptyPageNumbers),
                    likelyScanned,
                    hasEmbeddedImages,
                    replacementCharCount,
                    0,
                    false,
                    List.copyOf(warnings),
                    deduplicatedAnnotationLinks);
        } catch (HireLensException ex) {
            throw ex;
        } catch (InvalidPasswordException ex) {
            throw new HireLensException(
                    ErrorCode.UNPROCESSABLE_DOCUMENT,
                    "Encrypted or password-protected PDF files are not supported. Remove protection and re-upload.",
                    ex);
        } catch (IOException ex) {
            throw new HireLensException(
                    ErrorCode.UNPROCESSABLE_DOCUMENT,
                    "Malformed or unreadable PDF document.",
                    ex);
        }
    }

    private List<ExtractedLink> extractPageAnnotationLinks(PDPage page, int pageNum) {
        List<PDAnnotation> annotations;
        try {
            annotations = page.getAnnotations();
        } catch (IOException | RuntimeException ex) {
            return List.of();
        }
        if (annotations == null || annotations.isEmpty()) {
            return List.of();
        }

        record RawAnnotationLink(String normalizedUrl, LinkRect rect, Rectangle2D areaRect, String regionName) {}

        PDRectangle cropBox = page.getCropBox();
        int rotation = Math.floorMod(page.getRotation(), 360);
        List<RawAnnotationLink> candidates = new ArrayList<>();
        PDFTextStripperByArea areaStripper = null;
        int regionIndex = 0;

        for (PDAnnotation annotation : annotations) {
            if (!(annotation instanceof PDAnnotationLink linkAnnotation)) {
                continue;
            }
            PDAction action;
            try {
                action = linkAnnotation.getAction();
            } catch (RuntimeException ex) {
                continue;
            }
            if (!(action instanceof PDActionURI uriAction)) {
                continue;
            }
            String rawUri;
            try {
                rawUri = uriAction.getURI();
            } catch (RuntimeException ex) {
                continue;
            }
            Optional<String> normalizedOpt = ResumeLinkNormalizer.normalizeAndValidate(rawUri);
            if (normalizedOpt.isEmpty()) {
                continue;
            }

            PDRectangle pdRect = linkAnnotation.getRectangle();
            LinkRect linkRect = toLinkRect(pdRect);
            Rectangle2D areaRect = toStripperRegion(pdRect, cropBox, rotation);
            String regionName = null;
            if (areaRect != null) {
                if (areaStripper == null) {
                    try {
                        areaStripper = new PDFTextStripperByArea();
                        areaStripper.setSortByPosition(true);
                    } catch (IOException | RuntimeException ex) {
                        areaStripper = null;
                    }
                }
                if (areaStripper != null) {
                    regionName = "link_" + (regionIndex++);
                    areaStripper.addRegion(regionName, areaRect);
                }
            }

            candidates.add(new RawAnnotationLink(normalizedOpt.get(), linkRect, areaRect, regionName));
            if (candidates.size() >= ResumeLinkNormalizer.MAX_EXTRACTED_LINKS * 2) {
                break;
            }
        }

        if (candidates.isEmpty()) {
            return List.of();
        }

        boolean regionsExtracted = false;
        if (areaStripper != null) {
            try {
                areaStripper.extractRegions(page);
                regionsExtracted = true;
            } catch (IOException | RuntimeException ex) {
                regionsExtracted = false;
            }
        }

        List<ExtractedLink> results = new ArrayList<>(candidates.size());
        for (RawAnnotationLink raw : candidates) {
            String rawLabel = (regionsExtracted && raw.regionName() != null)
                    ? areaStripper.getTextForRegion(raw.regionName())
                    : null;
            String label = ResumeLinkNormalizer.cleanLabel(rawLabel, raw.normalizedUrl());
            results.add(new ExtractedLink(
                    raw.normalizedUrl(),
                    label,
                    LinkSource.PDF_ANNOTATION,
                    pageNum,
                    raw.rect()));
        }
        return results;
    }

    private LinkRect toLinkRect(PDRectangle rect) {
        if (rect == null || rect.getWidth() <= 0 || rect.getHeight() <= 0) {
            return null;
        }
        return new LinkRect(
                round2(rect.getLowerLeftX()),
                round2(rect.getLowerLeftY()),
                round2(rect.getWidth()),
                round2(rect.getHeight()));
    }

    private Rectangle2D toStripperRegion(PDRectangle rect, PDRectangle cropBox, int rotation) {
        if (rect == null || cropBox == null || rect.getWidth() <= 0 || rect.getHeight() <= 0) {
            return null;
        }
        // Small padding helps capture glyphs on tight LaTeX/Word link boxes without pulling unrelated lines
        double padX = 2.0;
        double padY = 1.5;

        double x;
        double y;
        double w;
        double h;

        if (rotation == 90) {
            x = rect.getLowerLeftY() - cropBox.getLowerLeftY();
            y = rect.getLowerLeftX() - cropBox.getLowerLeftX();
            w = rect.getHeight();
            h = rect.getWidth();
        } else if (rotation == 180) {
            x = cropBox.getUpperRightX() - rect.getUpperRightX();
            y = rect.getLowerLeftY() - cropBox.getLowerLeftY();
            w = rect.getWidth();
            h = rect.getHeight();
        } else if (rotation == 270) {
            x = cropBox.getUpperRightY() - rect.getUpperRightY();
            y = cropBox.getUpperRightX() - rect.getUpperRightX();
            w = rect.getHeight();
            h = rect.getWidth();
        } else {
            x = rect.getLowerLeftX() - cropBox.getLowerLeftX();
            y = cropBox.getUpperRightY() - rect.getUpperRightY();
            w = rect.getWidth();
            h = rect.getHeight();
        }

        return new Rectangle2D.Double(
                Math.max(0.0, x - padX),
                Math.max(0.0, y - padY),
                w + (2.0 * padX),
                h + (2.0 * padY));
    }

    private double round2(double value) {
        return Math.round(value * 100.0) / 100.0;
    }

    private boolean pageHasImageXObject(PDPage page) {
        PDResources resources = page.getResources();
        if (resources == null) {
            return false;
        }
        for (COSName name : resources.getXObjectNames()) {
            if (resources.isImageXObject(name)) {
                return true;
            }
        }
        return false;
    }

    private int countReplacementChars(String text) {
        int count = 0;
        for (int i = 0; i < text.length(); i++) {
            if (text.charAt(i) == '\uFFFD') {
                count++;
            }
        }
        return count;
    }

    private boolean hasHighBrokenLineRatio(String text) {
        if (text.isBlank()) {
            return false;
        }
        String[] lines = text.split("\n");
        if (lines.length < 15) {
            return false;
        }
        int veryShortLines = 0;
        int nonEmptyLines = 0;
        for (String line : lines) {
            String trimmed = line.trim();
            if (!trimmed.isEmpty()) {
                nonEmptyLines++;
                if (trimmed.length() <= 3) {
                    veryShortLines++;
                }
            }
        }
        return nonEmptyLines >= 15 && ((double) veryShortLines / nonEmptyLines) > 0.25;
    }
}
