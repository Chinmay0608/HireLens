package com.hirelens.resume.parser;

import com.hirelens.common.exception.ErrorCode;
import com.hirelens.common.exception.HireLensException;
import com.hirelens.common.util.TextSanitizer;
import com.hirelens.config.ResumeIngestionProperties;
import com.hirelens.resume.model.ExtractedLink;
import com.hirelens.resume.model.ExtractedLink.LinkSource;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.apache.poi.ooxml.POIXMLDocumentPart;
import org.apache.poi.openxml4j.opc.PackageRelationship;
import org.apache.poi.openxml4j.opc.TargetMode;
import org.apache.poi.openxml4j.util.ZipSecureFile;
import org.apache.poi.xwpf.usermodel.IBodyElement;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFFooter;
import org.apache.poi.xwpf.usermodel.XWPFHeader;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.apache.poi.xwpf.usermodel.XWPFTableCell;
import org.apache.poi.xwpf.usermodel.XWPFTableRow;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTHyperlink;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTR;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTSimpleField;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTTc;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTText;
import org.springframework.stereotype.Component;

@Component
public class PoiDocxParser implements DocumentParser {

    private static final int ESTIMATED_WORDS_PER_PAGE = 450;
    static final int MAX_TABLE_NESTING_DEPTH = 8;
    private static final Pattern FIELD_HYPERLINK_PATTERN =
            Pattern.compile("(?i)HYPERLINK\\s+\"([^\"]+)\"");

    private final ResumeIngestionProperties properties;

    public PoiDocxParser(ResumeIngestionProperties properties) {
        this.properties = properties;
    }

    @Override
    public SupportedDocumentType supportedType() {
        return SupportedDocumentType.DOCX;
    }

    @Override
    public ParsedDocument parse(byte[] fileBytes, String originalFileName) {
        configureZipSecurityGuards();

        try (XWPFDocument document = new XWPFDocument(new ByteArrayInputStream(fileBytes))) {
            List<String> blocks = new ArrayList<>();
            List<String> warnings = new ArrayList<>();
            List<ExtractedLink> docxLinks = new ArrayList<>();
            int[] extractedChars = new int[] {0};
            int tableCount = 0;

            for (IBodyElement element : document.getBodyElements()) {
                if (element instanceof XWPFParagraph paragraph) {
                    extractParagraphHyperlinks(paragraph, docxLinks);
                    String text = TextSanitizer.normalizeExtractedText(paragraph.getText());
                    if (!text.isEmpty()) {
                        addBlockWithBudget(blocks, text, extractedChars);
                    }
                } else if (element instanceof XWPFTable table) {
                    tableCount++;
                    extractTableLines(table, blocks, docxLinks, extractedChars, 0);
                }
            }

            // Inspect headers/footers for unique lines not already present in body
            Set<String> bodySnapshot = new LinkedHashSet<>(blocks);
            List<String> headerFooterUnique = extractHeaderFooterUniqueLines(document, bodySnapshot, docxLinks);
            boolean headerFooterTextDetected = !headerFooterUnique.isEmpty();

            StringBuilder combined = new StringBuilder();
            if (headerFooterTextDetected) {
                warnings.add("Text detected in DOCX header or footer; some legacy ATS parsers skip headers and footers.");
                for (String hfLine : headerFooterUnique) {
                    appendBlock(combined, hfLine);
                }
            }
            for (String block : blocks) {
                appendBlock(combined, block);
            }

            if (tableCount > 2) {
                warnings.add("Document uses " + tableCount + " tables; complex table layouts can disrupt reading order in some parsers.");
            }

            String normalizedText = TextSanitizer.normalizeExtractedText(combined.toString());
            if (normalizedText.length() > properties.getMaxExtractedChars()) {
                throw new HireLensException(
                        ErrorCode.UNPROCESSABLE_DOCUMENT,
                        "Extracted text exceeds the maximum allowed limit of "
                                + properties.getMaxExtractedChars() + " characters.");
            }

            int replacementCharCount = countReplacementChars(normalizedText);
            if (replacementCharCount > 0) {
                warnings.add("Detected " + replacementCharCount + " unreadable replacement character(s) in extracted DOCX text.");
            }

            int pageCount = resolvePageCount(document, normalizedText);
            int emptyPages = normalizedText.isBlank() ? 1 : 0;
            List<Integer> emptyPageNumbers = normalizedText.isBlank() ? List.of(1) : List.of();

            List<ExtractedLink> deduplicatedDocxLinks =
                    ResumeLinkNormalizer.mergeAndDeduplicate(docxLinks, List.of());

            return new ParsedDocument(
                    SupportedDocumentType.DOCX,
                    normalizedText,
                    pageCount,
                    emptyPages,
                    emptyPageNumbers,
                    false,
                    !document.getAllPictures().isEmpty(),
                    replacementCharCount,
                    tableCount,
                    headerFooterTextDetected,
                    List.copyOf(warnings),
                    deduplicatedDocxLinks);
        } catch (HireLensException ex) {
            throw ex;
        } catch (IOException | RuntimeException ex) {
            throw new HireLensException(
                    ErrorCode.UNPROCESSABLE_DOCUMENT,
                    "Malformed, corrupted, or unsafe DOCX document.",
                    ex);
        }
    }

    private void configureZipSecurityGuards() {
        ZipSecureFile.setMinInflateRatio(properties.getDocxMinInflateRatio());
        ZipSecureFile.setMaxEntrySize(properties.getDocxMaxEntrySizeBytes());
        ZipSecureFile.setMaxTextSize(Math.max(properties.getMaxExtractedChars() * 2L, 1_048_576L));
    }

    private void extractTableLines(
            XWPFTable table,
            List<String> blocks,
            List<ExtractedLink> docxLinks,
            int[] extractedChars,
            int depth) {
        if (depth > MAX_TABLE_NESTING_DEPTH) {
            throw new HireLensException(
                    ErrorCode.UNPROCESSABLE_DOCUMENT,
                    "DOCX table nesting exceeds the maximum supported depth (" + MAX_TABLE_NESTING_DEPTH + ").");
        }
        // Track underlying CTTc XML nodes by identity to avoid duplicating horizontally/vertically merged cells
        Set<CTTc> visitedCells = Collections.newSetFromMap(new IdentityHashMap<>());

        for (XWPFTableRow row : table.getRows()) {
            List<String> rowValues = new ArrayList<>();
            for (XWPFTableCell cell : row.getTableCells()) {
                if (cell.getCTTc() != null && !visitedCells.add(cell.getCTTc())) {
                    continue;
                }
                List<String> cellParts = new ArrayList<>();
                for (IBodyElement cellElement : cell.getBodyElements()) {
                    if (cellElement instanceof XWPFParagraph p) {
                        extractParagraphHyperlinks(p, docxLinks);
                        String pText = TextSanitizer.normalizeExtractedText(p.getText());
                        if (!pText.isEmpty()) {
                            cellParts.add(pText);
                        }
                    } else if (cellElement instanceof XWPFTable nestedTable) {
                        extractTableLines(nestedTable, cellParts, docxLinks, extractedChars, depth + 1);
                    }
                }
                String cellText = String.join("\n", cellParts).trim();
                if (!cellText.isEmpty()) {
                    rowValues.add(cellText);
                }
            }
            if (!rowValues.isEmpty()) {
                addBlockWithBudget(blocks, String.join(" | ", rowValues), extractedChars);
            }
        }
    }

    private void addBlockWithBudget(List<String> blocks, String text, int[] extractedChars) {
        extractedChars[0] += text.length() + 1;
        if (extractedChars[0] > properties.getMaxExtractedChars() + 512) {
            throw new HireLensException(
                    ErrorCode.UNPROCESSABLE_DOCUMENT,
                    "Extracted text exceeds the maximum allowed limit of "
                            + properties.getMaxExtractedChars() + " characters.");
        }
        blocks.add(text);
    }

    private List<String> extractHeaderFooterUniqueLines(
            XWPFDocument document, Set<String> bodyBlocks, List<ExtractedLink> docxLinks) {
        Set<String> seen = new LinkedHashSet<>(bodyBlocks);
        List<String> unique = new ArrayList<>();

        for (XWPFHeader header : document.getHeaderList()) {
            for (XWPFParagraph p : header.getParagraphs()) {
                extractParagraphHyperlinks(p, docxLinks);
                String text = TextSanitizer.normalizeExtractedText(p.getText());
                if (!text.isEmpty() && seen.add(text)) {
                    unique.add(text);
                }
            }
        }
        for (XWPFFooter footer : document.getFooterList()) {
            for (XWPFParagraph p : footer.getParagraphs()) {
                extractParagraphHyperlinks(p, docxLinks);
                String text = TextSanitizer.normalizeExtractedText(p.getText());
                if (!text.isEmpty() && seen.add(text)) {
                    unique.add(text);
                }
            }
        }
        return unique;
    }

    private void extractParagraphHyperlinks(XWPFParagraph paragraph, List<ExtractedLink> docxLinks) {
        if (paragraph == null || paragraph.getCTP() == null
                || docxLinks.size() >= ResumeLinkNormalizer.MAX_EXTRACTED_LINKS * 2) {
            return;
        }
        POIXMLDocumentPart part = paragraph.getPart();

        // 1. Standard OOXML <w:hyperlink r:id="..."> elements
        for (CTHyperlink ctHyperlink : paragraph.getCTP().getHyperlinkList()) {
            if (docxLinks.size() >= ResumeLinkNormalizer.MAX_EXTRACTED_LINKS * 2) {
                break;
            }
            String relId = ctHyperlink.getId();
            if (relId == null || relId.isBlank() || part == null || part.getPackagePart() == null) {
                continue;
            }
            PackageRelationship relationship;
            try {
                relationship = part.getPackagePart().getRelationship(relId);
            } catch (RuntimeException ex) {
                continue;
            }
            if (relationship == null
                    || relationship.getTargetMode() != TargetMode.EXTERNAL
                    || relationship.getTargetURI() == null) {
                continue;
            }
            String rawTarget = relationship.getTargetURI().toString();
            Optional<String> normalized = ResumeLinkNormalizer.normalizeAndValidate(rawTarget);
            if (normalized.isEmpty()) {
                continue;
            }
            String rawLabel = extractRunsText(ctHyperlink.getRList());
            String label = ResumeLinkNormalizer.cleanLabel(rawLabel, normalized.get());
            docxLinks.add(new ExtractedLink(normalized.get(), label, LinkSource.DOCX_HYPERLINK, null, null));
        }

        // 2. Legacy/Word simple hyperlink fields (<w:fldSimple w:instr='HYPERLINK "https://..."'>)
        for (CTSimpleField fld : paragraph.getCTP().getFldSimpleList()) {
            if (docxLinks.size() >= ResumeLinkNormalizer.MAX_EXTRACTED_LINKS * 2) {
                break;
            }
            String instr = fld.getInstr();
            if (instr == null || instr.isBlank()) {
                continue;
            }
            Matcher matcher = FIELD_HYPERLINK_PATTERN.matcher(instr);
            if (!matcher.find()) {
                continue;
            }
            Optional<String> normalized = ResumeLinkNormalizer.normalizeAndValidate(matcher.group(1));
            if (normalized.isEmpty()) {
                continue;
            }
            String rawLabel = extractRunsText(fld.getRList());
            String label = ResumeLinkNormalizer.cleanLabel(rawLabel, normalized.get());
            docxLinks.add(new ExtractedLink(normalized.get(), label, LinkSource.DOCX_HYPERLINK, null, null));
        }
    }

    private String extractRunsText(List<CTR> runs) {
        if (runs == null || runs.isEmpty()) {
            return null;
        }
        StringBuilder sb = new StringBuilder();
        for (CTR run : runs) {
            for (CTText t : run.getTList()) {
                if (t != null && t.getStringValue() != null) {
                    sb.append(t.getStringValue());
                }
            }
        }
        return sb.toString();
    }

    private void appendBlock(StringBuilder sb, String block) {
        if (sb.length() + block.length() + 1 > properties.getMaxExtractedChars() + 512) {
            throw new HireLensException(
                    ErrorCode.UNPROCESSABLE_DOCUMENT,
                    "Extracted text exceeds the maximum allowed limit of "
                            + properties.getMaxExtractedChars() + " characters.");
        }
        if (!sb.isEmpty()) {
            sb.append('\n');
        }
        sb.append(block);
    }

    private int resolvePageCount(XWPFDocument document, String normalizedText) {
        try {
            if (document.getProperties() != null
                    && document.getProperties().getExtendedProperties() != null
                    && document.getProperties().getExtendedProperties().getUnderlyingProperties() != null) {
                int metadataPages = document.getProperties()
                        .getExtendedProperties()
                        .getUnderlyingProperties()
                        .getPages();
                if (metadataPages > 0) {
                    return metadataPages;
                }
            }
        } catch (RuntimeException ignored) {
            // Fall back to word-count estimate when OOXML metadata lacks page count
        }
        int words = TextSanitizer.countWords(normalizedText);
        return Math.max(1, (int) Math.ceil((double) words / ESTIMATED_WORDS_PER_PAGE));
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
}
