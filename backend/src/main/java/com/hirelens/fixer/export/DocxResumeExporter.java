package com.hirelens.fixer.export;

import com.hirelens.common.exception.ErrorCode;
import com.hirelens.common.exception.HireLensException;
import com.hirelens.fixer.service.ResumePreviewAssembler.ResumePreviewResult;
import com.hirelens.fixer.service.ResumePreviewAssembler.ResumeSectionBlock;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.List;
import org.apache.poi.xwpf.usermodel.Borders;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFRun;
import org.springframework.stereotype.Component;

/**
 * Generates clean, ATS-compatible DOCX resumes using Apache POI 5.4.0.
 * Preserves section ordering, clean typography, bullet indentation, and spacing.
 */
@Component
public class DocxResumeExporter implements ResumeDocumentExporter {

    private static final String FONT_FAMILY = "Calibri";

    @Override
    public byte[] export(ResumePreviewResult preview) {
        try (XWPFDocument document = new XWPFDocument();
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {

            List<ResumeSectionBlock> sections = preview.sections();
            if (sections.isEmpty()) {
                addBodyParagraph(document, preview.previewText(), false);
            } else {
                for (ResumeSectionBlock block : sections) {
                    if ("HEADER".equalsIgnoreCase(block.heading())) {
                        writeHeaderBlock(document, block);
                    } else {
                        addSectionHeading(document, block.heading());
                        for (String line : block.lines()) {
                            boolean isBullet = isBulletLine(line);
                            String cleaned = isBullet ? "• " + stripBulletPrefix(line) : line;
                            addBodyParagraph(document, cleaned, isBullet);
                        }
                    }
                }
            }

            document.write(out);
            return out.toByteArray();
        } catch (IOException ex) {
            throw new HireLensException(
                    ErrorCode.INTERNAL_ERROR, "Failed to generate DOCX resume export.", ex);
        }
    }

    @Override
    public String contentType() {
        return "application/vnd.openxmlformats-officedocument.wordprocessingml.document";
    }

    @Override
    public String fileExtension() {
        return "docx";
    }

    private void writeHeaderBlock(XWPFDocument document, ResumeSectionBlock block) {
        List<String> lines = block.lines();
        for (int i = 0; i < lines.size(); i++) {
            XWPFParagraph p = document.createParagraph();
            p.setSpacingBefore(0);
            p.setSpacingAfter(i == lines.size() - 1 ? 120 : 40);
            XWPFRun run = p.createRun();
            run.setFontFamily(FONT_FAMILY);
            run.setText(lines.get(i));
            if (i == 0) {
                run.setBold(true);
                run.setFontSize(16);
            } else {
                run.setFontSize(10);
                run.setColor("475569");
            }
        }
    }

    private void addSectionHeading(XWPFDocument document, String heading) {
        XWPFParagraph p = document.createParagraph();
        p.setSpacingBefore(160);
        p.setSpacingAfter(80);
        p.setBorderBottom(Borders.SINGLE);
        XWPFRun run = p.createRun();
        run.setFontFamily(FONT_FAMILY);
        run.setBold(true);
        run.setFontSize(11);
        run.setColor("1E293B");
        run.setText(heading.toUpperCase());
    }

    private void addBodyParagraph(XWPFDocument document, String text, boolean isBullet) {
        XWPFParagraph p = document.createParagraph();
        p.setSpacingBefore(20);
        p.setSpacingAfter(60);
        if (isBullet) {
            p.setIndentationLeft(360);
            p.setIndentationHanging(180);
        }
        XWPFRun run = p.createRun();
        run.setFontFamily(FONT_FAMILY);
        run.setFontSize(10);
        run.setText(text);
    }

    private boolean isBulletLine(String line) {
        return line.startsWith("- ") || line.startsWith("* ") || line.startsWith("• ")
                || line.startsWith("•") || line.startsWith("– ");
    }

    private String stripBulletPrefix(String line) {
        return line.replaceFirst("^[-*•–]\\s*", "").trim();
    }
}
