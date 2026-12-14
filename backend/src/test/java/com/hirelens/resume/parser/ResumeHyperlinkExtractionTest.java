package com.hirelens.resume.parser;

import static org.assertj.core.api.Assertions.assertThat;

import com.hirelens.config.ResumeIngestionProperties;
import com.hirelens.config.StructuralAtsProperties;
import com.hirelens.resume.model.ExtractedLink;
import com.hirelens.resume.model.ExtractedLink.LinkSource;
import com.hirelens.resume.model.StructuralAtsReport;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.List;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.pdfbox.pdmodel.interactive.action.PDActionGoTo;
import org.apache.pdfbox.pdmodel.interactive.action.PDActionURI;
import org.apache.pdfbox.pdmodel.interactive.annotation.PDAnnotationLink;
import org.apache.pdfbox.pdmodel.interactive.annotation.PDAnnotationText;
import org.apache.pdfbox.pdmodel.interactive.documentnavigation.destination.PDPageFitDestination;
import org.apache.poi.openxml4j.opc.PackageRelationship;
import org.apache.poi.openxml4j.opc.TargetMode;
import org.apache.poi.wp.usermodel.HeaderFooterType;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFHeader;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFRelation;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTHyperlink;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTR;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTSimpleField;

class ResumeHyperlinkExtractionTest {

    private PdfBoxParser pdfParser;
    private PoiDocxParser docxParser;
    private StructuralAtsAnalyzer atsAnalyzer;

    @BeforeEach
    void setUp() {
        ResumeIngestionProperties ingestionProperties = new ResumeIngestionProperties();
        pdfParser = new PdfBoxParser(ingestionProperties);
        docxParser = new PoiDocxParser(ingestionProperties);
        atsAnalyzer = new StructuralAtsAnalyzer(new StructuralAtsProperties());
    }

    @Test
    void extractsAllSevenClickablePdfUriAnnotationsWithLabelsRectsAndNoAtsPenalty() throws Exception {
        byte[] pdf = createPdfWithSevenAnnotations();

        ParsedDocument parsed = pdfParser.parse(pdf, "annotated-resume.pdf");
        StructuralAtsReport report = atsAnalyzer.analyze(parsed, "MID_LEVEL");

        assertThat(parsed.extractedLinks()).hasSize(7);
        assertThat(report.detectedLinks()).containsExactly(
                "https://linkedin.com/in/candidate-synth",
                "https://github.com/candidate-synth",
                "https://leetcode.com/u/candidate-synth",
                "https://github.com/candidate-synth/hirelens-demo",
                "https://github.com/candidate-synth/distributed-cache",
                "https://certs.example.org/verify/ABC-123",
                "https://arxiv.org/abs/2501.00001");
        assertThat(report.extractedLinks()).hasSize(7);

        // Verify labels associated from nearby text without inventing any labels
        assertThat(report.extractedLinks())
                .extracting(ExtractedLink::label)
                .containsExactly(
                        "LinkedIn",
                        "GitHub",
                        "LeetCode",
                        "[Github]",
                        "[Github]",
                        "[Certificate]",
                        "[Paper]");

        assertThat(report.extractedLinks()).allSatisfy(link -> {
            assertThat(link.source()).isEqualTo(LinkSource.PDF_ANNOTATION);
            assertThat(link.pageNumber()).isEqualTo(1);
            assertThat(link.rect()).isNotNull();
            assertThat(link.rect().width()).isGreaterThan(0);
            assertThat(link.rect().height()).isGreaterThan(0);
        });

        // No phone number, only email + embedded annotation links -> full 15/15 Contact Presence (zero penalty)
        assertThat(report.hasEmail()).isTrue();
        assertThat(report.hasPhone()).isFalse();
        assertThat(report.componentScores())
                .filteredOn(c -> "contact_presence".equals(c.key()))
                .singleElement()
                .satisfies(c -> assertThat(c.earnedPoints()).isEqualTo(c.maxPoints()));
        assertThat(report.deductions())
                .noneMatch(d -> "contact_presence".equals(d.componentKey()));
    }

    @Test
    void extractsPlainTextUrlsFromPdfWithoutAnnotations() throws Exception {
        byte[] pdf = createSimpleTextPdf(List.of(
                "Jane Candidate",
                "jane.candidate@example.com | www.linkedin.com/in/jane-candidate | github.com/jane-candidate",
                "Portfolio: https://jane.example.dev/projects.",
                "Experience",
                "- Built Java 21 backend APIs.",
                "Skills",
                "- Java, Spring Boot, MongoDB",
                "Education",
                "- B.S. Computer Science"));

        ParsedDocument parsed = pdfParser.parse(pdf, "plain-text-links.pdf");
        StructuralAtsReport report = atsAnalyzer.analyze(parsed, "MID_LEVEL");

        assertThat(parsed.extractedLinks()).isEmpty();
        assertThat(report.detectedLinks()).containsExactly(
                "https://www.linkedin.com/in/jane-candidate",
                "https://github.com/jane-candidate",
                "https://jane.example.dev/projects");
        assertThat(report.extractedLinks()).allSatisfy(link -> {
            assertThat(link.source()).isEqualTo(LinkSource.PLAIN_TEXT);
            assertThat(link.label()).isNull();
        });
    }

    @Test
    void mergesAnnotationLinksAndPlainTextLinksAndDeduplicatesCanonicalVariants() throws Exception {
        byte[] pdf;
        try (PDDocument doc = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            PDPage page = new PDPage();
            doc.addPage(page);
            PDType1Font font = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
            try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
                drawText(cs, font, 10, 50, 740, "Alex Synth | alex@example.com");
                drawText(cs, font, 10, 50, 720, "GitHub");
                drawText(cs, font, 10, 120, 720, "GitHubMirror");
                drawText(cs, font, 10, 50, 700, "Also visible in text: http://www.github.com/alex-synth/ and https://blog.example.dev/post");
            }

            // Duplicate variants across annotations + plain text (https vs http, www vs bare, trailing slash)
            addUriLink(page, 48, 717, 40, 14, "https://github.com/alex-synth/");
            addUriLink(page, 118, 717, 68, 14, "http://www.github.com/alex-synth");
            // Annotation on empty space -> must NOT invent a label
            addUriLink(page, 400, 500, 40, 14, "https://portfolio.example.dev");

            doc.save(out);
            pdf = out.toByteArray();
        }

        ParsedDocument parsed = pdfParser.parse(pdf, "mixed-dedup.pdf");
        StructuralAtsReport report = atsAnalyzer.analyze(parsed, "MID_LEVEL");

        assertThat(report.detectedLinks()).containsExactly(
                "https://github.com/alex-synth",
                "https://portfolio.example.dev",
                "https://blog.example.dev/post");
        assertThat(report.extractedLinks()).hasSize(3);

        ExtractedLink github = report.extractedLinks().get(0);
        assertThat(github.source()).isEqualTo(LinkSource.PDF_ANNOTATION);
        assertThat(github.label()).isEqualTo("GitHub");
        assertThat(github.pageNumber()).isEqualTo(1);

        // No nearby text under rectangle -> label MUST be null (never invented!)
        ExtractedLink emptyRectLink = report.extractedLinks().get(1);
        assertThat(emptyRectLink.url()).isEqualTo("https://portfolio.example.dev");
        assertThat(emptyRectLink.label()).isNull();

        ExtractedLink plainBlog = report.extractedLinks().get(2);
        assertThat(plainBlog.source()).isEqualTo(LinkSource.PLAIN_TEXT);
        assertThat(plainBlog.label()).isNull();
    }

    @Test
    void ignoresNonUriPdfAnnotationsAndRejectsMalformedOrUnsafeUrls() throws Exception {
        byte[] pdf;
        try (PDDocument doc = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            PDPage page = new PDPage();
            doc.addPage(page);
            PDType1Font font = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
            try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
                drawText(cs, font, 10, 50, 740, "SafeResume | safe@example.com");
                drawText(cs, font, 10, 50, 720, "LinkedIn");
                drawText(cs, font, 10, 50, 700, "Bad links: javascript:alert(1) data:text/html,hi file:///etc/passwd");
            }

            // 1. Non-URI sticky note annotation
            PDAnnotationText textNote = new PDAnnotationText();
            textNote.setRectangle(new PDRectangle(50, 650, 20, 20));
            textNote.setContents("Internal reviewer note");
            page.getAnnotations().add(textNote);

            // 2. Internal GoTo link annotation (non-URI)
            PDAnnotationLink goToLink = new PDAnnotationLink();
            goToLink.setRectangle(new PDRectangle(50, 620, 60, 14));
            PDActionGoTo goTo = new PDActionGoTo();
            PDPageFitDestination dest = new PDPageFitDestination();
            dest.setPage(page);
            goTo.setDestination(dest);
            goToLink.setAction(goTo);
            page.getAnnotations().add(goToLink);

            // 3. Link annotation with null action
            PDAnnotationLink nullActionLink = new PDAnnotationLink();
            nullActionLink.setRectangle(new PDRectangle(50, 600, 60, 14));
            page.getAnnotations().add(nullActionLink);

            // 4. Unsafe / malformed URI annotations
            addUriLink(page, 50, 580, 60, 14, "javascript:alert(document.cookie)");
            addUriLink(page, 50, 560, 60, 14, "data:text/html,<script>alert(1)</script>");
            addUriLink(page, 50, 540, 60, 14, "file:///etc/passwd");
            addUriLink(page, 50, 520, 60, 14, "vbscript:msgbox(1)");
            addUriLink(page, 50, 500, 60, 14, "ftp://files.example.com/resume.pdf");
            addUriLink(page, 50, 480, 60, 14, "mailto:safe@example.com");
            addUriLink(page, 50, 460, 60, 14, "https://user:secret@example.com/private");
            addUriLink(page, 50, 440, 60, 14, "https://bad host with spaces/path");
            addUriLink(page, 50, 420, 60, 14, "https://evil.example.com/\r\ninjected");
            addUriLink(page, 50, 400, 60, 14, "not a valid url at all");

            // 5. One legitimate safe URI annotation
            addUriLink(page, 48, 717, 48, 14, "https://LinkedIn.com:443/in/safe-candidate/");

            doc.save(out);
            pdf = out.toByteArray();
        }

        ParsedDocument parsed = pdfParser.parse(pdf, "mixed-unsafe.pdf");
        StructuralAtsReport report = atsAnalyzer.analyze(parsed, "MID_LEVEL");

        assertThat(report.detectedLinks()).containsExactly("https://linkedin.com/in/safe-candidate");
        assertThat(report.extractedLinks()).singleElement().satisfies(link -> {
            assertThat(link.url()).isEqualTo("https://linkedin.com/in/safe-candidate");
            assertThat(link.label()).isEqualTo("LinkedIn");
            assertThat(link.source()).isEqualTo(LinkSource.PDF_ANNOTATION);
        });
    }

    @Test
    void handlesPdfWithNoLinksGracefully() throws Exception {
        byte[] pdf = createSimpleTextPdf(List.of(
                "No Links Candidate",
                "nolinks@example.com | 555-123-4567",
                "Experience",
                "- Built enterprise Java services.",
                "Skills",
                "- Java, SQL, Docker",
                "Education",
                "- B.S. Computer Science"));

        ParsedDocument parsed = pdfParser.parse(pdf, "no-links.pdf");
        StructuralAtsReport report = atsAnalyzer.analyze(parsed, "MID_LEVEL");

        assertThat(parsed.extractedLinks()).isEmpty();
        assertThat(report.detectedLinks()).isEmpty();
        assertThat(report.extractedLinks()).isEmpty();
    }

    @Test
    void extractsDocxHyperlinksFromBodyTablesHeadersAndSimpleFieldsAndFiltersUnsafeOnes() throws Exception {
        byte[] docx;
        try (XWPFDocument doc = new XWPFDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            // Header hyperlink
            XWPFHeader header = doc.createHeader(HeaderFooterType.DEFAULT);
            XWPFParagraph headerPara = header.createParagraph();
            addDocxHyperlink(headerPara, "https://linkedin.com/in/docx-candidate", "LinkedIn");

            // Body hyperlink + unsafe hyperlink
            XWPFParagraph bodyPara = doc.createParagraph();
            bodyPara.createRun().setText("Candidate Name | candidate@example.com | ");
            addDocxHyperlink(bodyPara, "https://github.com/docx-candidate", "GitHub");
            addDocxHyperlink(bodyPara, "javascript:alert(1)", "EvilLink");

            // Simple field HYPERLINK in body
            XWPFParagraph fieldPara = doc.createParagraph();
            CTSimpleField fld = fieldPara.getCTP().addNewFldSimple();
            fld.setInstr("HYPERLINK \"https://arxiv.org/abs/2502.12345\"");
            CTR fldRun = fld.addNewR();
            fldRun.addNewT().setStringValue("[Paper]");

            // Table cell hyperlink (including duplicate of GitHub to test deduplication)
            XWPFTable table = doc.createTable(1, 2);
            XWPFParagraph cell0 = table.getRow(0).getCell(0).getParagraphs().get(0);
            addDocxHyperlink(cell0, "https://certs.example.org/docx-cert", "[Certificate]");
            XWPFParagraph cell1 = table.getRow(0).getCell(1).getParagraphs().get(0);
            addDocxHyperlink(cell1, "http://www.github.com/docx-candidate/", "GitHub Dup");

            // Plain-text URL in body
            XWPFParagraph plainPara = doc.createParagraph();
            plainPara.createRun().setText("Portfolio: https://docx-portfolio.example.dev");

            doc.write(out);
            docx = out.toByteArray();
        }

        ParsedDocument parsed = docxParser.parse(docx, "hyperlinks.docx");
        StructuralAtsReport report = atsAnalyzer.analyze(parsed, "MID_LEVEL");

        assertThat(report.detectedLinks()).containsExactly(
                "https://github.com/docx-candidate",
                "https://arxiv.org/abs/2502.12345",
                "https://certs.example.org/docx-cert",
                "https://linkedin.com/in/docx-candidate",
                "https://docx-portfolio.example.dev");

        assertThat(report.extractedLinks())
                .filteredOn(l -> l.source() == LinkSource.DOCX_HYPERLINK)
                .extracting(ExtractedLink::label)
                .containsExactly("GitHub", "[Paper]", "[Certificate]", "LinkedIn");

        assertThat(report.extractedLinks())
                .filteredOn(l -> "https://docx-portfolio.example.dev".equals(l.url()))
                .singleElement()
                .satisfies(l -> assertThat(l.source()).isEqualTo(LinkSource.PLAIN_TEXT));
    }

    private byte[] createPdfWithSevenAnnotations() throws IOException {
        try (PDDocument doc = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            PDPage page = new PDPage();
            doc.addPage(page);
            PDType1Font font = new PDType1Font(Standard14Fonts.FontName.HELVETICA);

            try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
                drawText(cs, font, 12, 50, 750, "Candidate Name");
                drawText(cs, font, 10, 50, 732, "candidate.synth@example.com");
                drawText(cs, font, 10, 50, 714, "LinkedIn");
                drawText(cs, font, 10, 120, 714, "GitHub");
                drawText(cs, font, 10, 180, 714, "LeetCode");

                drawText(cs, font, 10, 50, 685, "Work Experience");
                drawText(cs, font, 10, 50, 668, "- Built Java 21 Spring Boot services and document ingestion pipelines.");
                drawText(cs, font, 10, 50, 652, "Projects");
                drawText(cs, font, 10, 50, 635, "HireLens Demo");
                drawText(cs, font, 10, 140, 635, "[Github]");
                drawText(cs, font, 10, 50, 618, "Distributed Cache");
                drawText(cs, font, 10, 150, 618, "[Github]");
                drawText(cs, font, 10, 50, 595, "Certifications");
                drawText(cs, font, 10, 50, 578, "Cloud Practitioner");
                drawText(cs, font, 10, 150, 578, "[Certificate]");
                drawText(cs, font, 10, 50, 555, "Publications");
                drawText(cs, font, 10, 50, 538, "Systems Research");
                drawText(cs, font, 10, 150, 538, "[Paper]");
                drawText(cs, font, 10, 50, 510, "Technical Skills");
                drawText(cs, font, 10, 50, 493, "- Java 21, Spring Boot, MongoDB, Docker, React");
                drawText(cs, font, 10, 50, 470, "Education");
                drawText(cs, font, 10, 50, 453, "- B.S. Computer Science");
            }

            addUriLink(page, 48, 711, 45, 14, "https://linkedin.com/in/candidate-synth");
            addUriLink(page, 118, 711, 38, 14, "https://github.com/candidate-synth");
            addUriLink(page, 178, 711, 50, 14, "https://leetcode.com/u/candidate-synth");
            addUriLink(page, 138, 632, 44, 14, "https://github.com/candidate-synth/hirelens-demo");
            addUriLink(page, 148, 615, 44, 14, "https://github.com/candidate-synth/distributed-cache");
            addUriLink(page, 148, 575, 62, 14, "https://certs.example.org/verify/ABC-123");
            addUriLink(page, 148, 535, 42, 14, "https://arxiv.org/abs/2501.00001");

            doc.save(out);
            return out.toByteArray();
        }
    }

    private byte[] createSimpleTextPdf(List<String> lines) throws IOException {
        try (PDDocument doc = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            PDPage page = new PDPage();
            doc.addPage(page);
            PDType1Font font = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
            try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
                float y = 740;
                for (String line : lines) {
                    drawText(cs, font, 10, 50, y, line);
                    y -= 15;
                }
            }
            doc.save(out);
            return out.toByteArray();
        }
    }

    private void drawText(PDPageContentStream cs, PDType1Font font, float size, float x, float y, String text)
            throws IOException {
        cs.beginText();
        cs.setFont(font, size);
        cs.newLineAtOffset(x, y);
        cs.showText(text);
        cs.endText();
    }

    private void addUriLink(PDPage page, float x, float y, float w, float h, String uri) throws IOException {
        PDAnnotationLink link = new PDAnnotationLink();
        link.setRectangle(new PDRectangle(x, y, w, h));
        PDActionURI action = new PDActionURI();
        action.setURI(uri);
        link.setAction(action);
        page.getAnnotations().add(link);
    }

    private void addDocxHyperlink(XWPFParagraph paragraph, String url, String label) {
        PackageRelationship rel = paragraph.getPart().getPackagePart().addExternalRelationship(
                url, XWPFRelation.HYPERLINK.getRelation());
        assertThat(rel.getTargetMode()).isEqualTo(TargetMode.EXTERNAL);
        CTHyperlink ctHyperlink = paragraph.getCTP().addNewHyperlink();
        ctHyperlink.setId(rel.getId());
        CTR run = ctHyperlink.addNewR();
        run.addNewT().setStringValue(label);
    }
}
