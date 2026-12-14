package com.hirelens.fixer.export;

import com.hirelens.common.exception.ErrorCode;
import com.hirelens.common.exception.HireLensException;
import com.hirelens.fixer.service.ResumePreviewAssembler.ResumePreviewResult;
import com.hirelens.fixer.service.ResumePreviewAssembler.ResumeSectionBlock;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.springframework.stereotype.Component;

/**
 * Generates clean, ATS-friendly, multi-page PDF documents using Apache PDFBox 3.0.4.
 * Sanitizes characters to WinAnsi-safe equivalents so arbitrary resume text never triggers encoding errors.
 */
@Component
public class PdfResumeExporter implements ResumeDocumentExporter {

    private static final float MARGIN_X = 54f;
    private static final float MARGIN_TOP = 54f;
    private static final float MARGIN_BOTTOM = 54f;
    private static final float BODY_FONT_SIZE = 10f;
    private static final float BODY_LEADING = 14f;
    private static final float SECTION_FONT_SIZE = 11f;
    private static final float HEADER_NAME_SIZE = 16f;
    private static final float BULLET_INDENT = 14f;

    @Override
    public byte[] export(ResumePreviewResult preview) {
        try (PDDocument document = new PDDocument();
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {

            PDFont regular = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
            PDFont bold = new PDType1Font(Standard14Fonts.FontName.HELVETICA_BOLD);

            PageWriter writer = new PageWriter(document, regular, bold);
            try {
                List<ResumeSectionBlock> sections = preview.sections();
                if (sections.isEmpty()) {
                    writer.writeWrappedParagraph(preview.previewText(), regular, BODY_FONT_SIZE, 0f, BODY_LEADING);
                } else {
                    for (ResumeSectionBlock block : sections) {
                        if ("HEADER".equalsIgnoreCase(block.heading())) {
                            writeHeaderBlock(writer, block, regular, bold);
                        } else {
                            writer.writeSectionHeading(block.heading());
                            for (String line : block.lines()) {
                                boolean isBullet = isBulletLine(line);
                                String text = isBullet ? "- " + stripBulletPrefix(line) : line;
                                float indent = isBullet ? BULLET_INDENT : 0f;
                                writer.writeWrappedParagraph(text, regular, BODY_FONT_SIZE, indent, BODY_LEADING);
                            }
                            writer.advance(6f);
                        }
                    }
                }
            } finally {
                writer.close();
            }

            document.save(out);
            return out.toByteArray();
        } catch (IOException ex) {
            throw new HireLensException(
                    ErrorCode.INTERNAL_ERROR, "Failed to generate PDF resume export.", ex);
        }
    }

    @Override
    public String contentType() {
        return "application/pdf";
    }

    @Override
    public String fileExtension() {
        return "pdf";
    }

    private void writeHeaderBlock(
            PageWriter writer, ResumeSectionBlock block, PDFont regular, PDFont bold) throws IOException {
        List<String> lines = block.lines();
        for (int i = 0; i < lines.size(); i++) {
            if (i == 0) {
                writer.writeWrappedParagraph(lines.get(i), bold, HEADER_NAME_SIZE, 0f, 20f);
            } else {
                writer.writeWrappedParagraph(lines.get(i), regular, 9.5f, 0f, 13f);
            }
        }
        writer.advance(8f);
    }

    private boolean isBulletLine(String line) {
        return line.startsWith("- ") || line.startsWith("* ") || line.startsWith("• ")
                || line.startsWith("•") || line.startsWith("– ");
    }

    private String stripBulletPrefix(String line) {
        return line.replaceFirst("^[-*•–]\\s*", "").trim();
    }

    static String sanitizeForWinAnsi(String text) {
        if (text == null) {
            return "";
        }
        String replaced = text
                .replace("\u2022", "-")
                .replace("\u2013", "-")
                .replace("\u2014", "-")
                .replace("\u2018", "'")
                .replace("\u2019", "'")
                .replace("\u201C", "\"")
                .replace("\u201D", "\"")
                .replace("\u2192", "->")
                .replace("\u00A0", " ")
                .replace("\t", "    ");
        StringBuilder safe = new StringBuilder(replaced.length());
        for (int i = 0; i < replaced.length(); i++) {
            char c = replaced.charAt(i);
            if (c >= 32 && c <= 126) {
                safe.append(c);
            } else if (c >= 160 && c <= 255) {
                safe.append(c);
            } else if (c == '\n') {
                safe.append(' ');
            }
        }
        return safe.toString().trim();
    }

    private static final class PageWriter {
        private final PDDocument document;
        private final PDFont bold;
        private PDPage currentPage;
        private PDPageContentStream contentStream;
        private float cursorY;
        private float usableWidth;

        PageWriter(PDDocument document, PDFont regular, PDFont bold) throws IOException {
            this.document = document;
            this.bold = bold;
            startNewPage();
        }

        private void startNewPage() throws IOException {
            if (contentStream != null) {
                contentStream.close();
            }
            currentPage = new PDPage(PDRectangle.LETTER);
            document.addPage(currentPage);
            contentStream = new PDPageContentStream(document, currentPage);
            cursorY = currentPage.getMediaBox().getHeight() - MARGIN_TOP;
            usableWidth = currentPage.getMediaBox().getWidth() - (2 * MARGIN_X);
        }

        void writeSectionHeading(String heading) throws IOException {
            String safeHeading = sanitizeForWinAnsi(heading).toUpperCase();
            if (safeHeading.isEmpty()) {
                return;
            }
            ensureSpace(28f);
            cursorY -= 4f;
            contentStream.beginText();
            contentStream.setFont(bold, SECTION_FONT_SIZE);
            contentStream.newLineAtOffset(MARGIN_X, cursorY);
            contentStream.showText(safeHeading);
            contentStream.endText();

            cursorY -= 4f;
            contentStream.setLineWidth(0.6f);
            contentStream.moveTo(MARGIN_X, cursorY);
            contentStream.lineTo(MARGIN_X + usableWidth, cursorY);
            contentStream.stroke();
            cursorY -= 12f;
        }

        void writeWrappedParagraph(
                String text, PDFont font, float fontSize, float indent, float leading) throws IOException {
            String safe = sanitizeForWinAnsi(text);
            if (safe.isEmpty()) {
                return;
            }
            float maxWidth = usableWidth - indent;
            List<String> wrapped = wrapText(safe, font, fontSize, maxWidth);
            for (String line : wrapped) {
                ensureSpace(leading);
                contentStream.beginText();
                contentStream.setFont(font, fontSize);
                contentStream.newLineAtOffset(MARGIN_X + indent, cursorY);
                contentStream.showText(line);
                contentStream.endText();
                cursorY -= leading;
            }
        }

        void advance(float delta) {
            cursorY -= delta;
        }

        void close() throws IOException {
            if (contentStream != null) {
                contentStream.close();
                contentStream = null;
            }
        }

        private void ensureSpace(float requiredHeight) throws IOException {
            if (cursorY - requiredHeight < MARGIN_BOTTOM) {
                startNewPage();
            }
        }

        private List<String> wrapText(String text, PDFont font, float fontSize, float maxWidth) throws IOException {
            List<String> lines = new ArrayList<>();
            String[] words = text.split("\\s+");
            StringBuilder current = new StringBuilder();
            for (String word : words) {
                String candidate = current.isEmpty() ? word : current + " " + word;
                float width = (font.getStringWidth(candidate) / 1000f) * fontSize;
                if (width <= maxWidth) {
                    current = new StringBuilder(candidate);
                } else {
                    if (!current.isEmpty()) {
                        lines.add(current.toString());
                    }
                    current = new StringBuilder(word);
                }
            }
            if (!current.isEmpty()) {
                lines.add(current.toString());
            }
            return lines;
        }
    }
}
