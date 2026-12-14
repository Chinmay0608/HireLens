package com.hirelens.resume;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.encryption.AccessPermission;
import org.apache.pdfbox.pdmodel.encryption.StandardProtectionPolicy;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.pdfbox.pdmodel.graphics.image.LosslessFactory;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
import org.apache.poi.wp.usermodel.HeaderFooterType;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFHeader;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.apache.poi.xwpf.usermodel.XWPFTableRow;

public final class TestDocumentFixtures {

    private TestDocumentFixtures() {
    }

    public static List<String> sampleResumeLines() {
        return List.of(
                "Alex Mercer",
                "alex.mercer.fixture@example.com | 555-019-2834 | https://linkedin.com/in/alex-mercer-fixture",
                "Professional Summary",
                "Backend software engineer focused on resilient Java services, API design, and document pipelines.",
                "Work Experience",
                "Senior Software Engineer - Example Systems (2022 - Present)",
                "- Designed distributed REST APIs using Java 21, Spring Boot, and MongoDB serving high throughput.",
                "- Reduced document ingestion latency by optimizing parser memory footprint and stream handling.",
                "- Mentored four engineers through code reviews, architecture clinics, and automated test suites.",
                "- Collaborated with product and infrastructure teams to improve reliability and observability.",
                "Software Engineer - Acme Platform (2019 - 2022)",
                "- Built microservices for job matching, search indexing, and customer reporting workflows.",
                "- Automated CI/CD test pipelines with JUnit, Maven, and containerized integration checks.",
                "- Migrated legacy batch jobs into modular Spring Boot services with structured logging.",
                "- Authored technical design documents and operational runbooks for production incidents.",
                "Technical Skills",
                "- Languages: Java 21, JavaScript, SQL, Python",
                "- Frameworks: Spring Boot 3, React, Tailwind CSS, JUnit 5",
                "- Data & Tools: MongoDB Atlas, PostgreSQL, Docker, Maven, Git",
                "Projects",
                "- Open Source Document Validator: Built signature-verified PDF and DOCX inspection toolkit.",
                "- Structured Telemetry Collector: Implemented correlation-id request tracing across web services.",
                "Education",
                "Bachelor of Science in Computer Science - Example State University (2015 - 2019)",
                "- Coursework: Distributed Systems, Algorithms, Database Internals, Software Architecture",
                "- Additional detail line to ensure realistic resume word count and content density for testing.",
                "- Delivered capstone platform handling multi-format file uploads with deterministic unit tests.",
                "- Participated in annual systems engineering symposium presenting parser security best practices.",
                "- Maintained thorough API documentation and reproducible local build guides for contributors.",
                "- Led study group covering concurrency primitives, virtual threads, and fault tolerance.");
    }

    public static byte[] createSampleResumePdf() throws IOException {
        return createPdfFromPages(List.of(sampleResumeLines()));
    }

    public static byte[] createPdfFromPages(List<List<String>> pages) throws IOException {
        try (PDDocument doc = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            PDType1Font font = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
            for (List<String> lines : pages) {
                PDPage page = new PDPage();
                doc.addPage(page);
                try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
                    cs.beginText();
                    cs.setFont(font, 10);
                    cs.setLeading(13.5f);
                    cs.newLineAtOffset(45, 740);
                    for (String line : lines) {
                        cs.showText(line);
                        cs.newLine();
                    }
                    cs.endText();
                }
            }
            doc.save(out);
            return out.toByteArray();
        }
    }

    public static byte[] createBlankPdf() throws IOException {
        try (PDDocument doc = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            doc.addPage(new PDPage());
            doc.save(out);
            return out.toByteArray();
        }
    }

    public static byte[] createScannedImageOnlyPdf() throws IOException {
        try (PDDocument doc = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            PDPage page = new PDPage();
            doc.addPage(page);

            BufferedImage img = new BufferedImage(120, 60, BufferedImage.TYPE_INT_RGB);
            Graphics2D g = img.createGraphics();
            g.setColor(Color.WHITE);
            g.fillRect(0, 0, 120, 60);
            g.setColor(Color.DARK_GRAY);
            g.drawRect(5, 5, 110, 50);
            g.dispose();

            PDImageXObject pdImage = LosslessFactory.createFromImage(doc, img);
            try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
                cs.drawImage(pdImage, 50, 650);
            }
            doc.save(out);
            return out.toByteArray();
        }
    }

    public static byte[] createLowTextScannedPdf() throws IOException {
        try (PDDocument doc = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            PDPage page = new PDPage();
            doc.addPage(page);

            BufferedImage img = new BufferedImage(80, 40, BufferedImage.TYPE_INT_RGB);
            PDImageXObject pdImage = LosslessFactory.createFromImage(doc, img);
            PDType1Font font = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
            try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
                cs.drawImage(pdImage, 50, 650);
                cs.beginText();
                cs.setFont(font, 10);
                cs.newLineAtOffset(50, 620);
                cs.showText("Alex Mercer Resume Page 1");
                cs.endText();
            }
            doc.save(out);
            return out.toByteArray();
        }
    }

    public static byte[] createMultiPagePdf(int pageCount) throws IOException {
        List<List<String>> pages = new java.util.ArrayList<>();
        for (int i = 1; i <= pageCount; i++) {
            pages.add(List.of(
                    "Alex Mercer - Page " + i,
                    "Experience",
                    "- Delivered scalable distributed services and maintainable platform tooling on page " + i + "."));
        }
        return createPdfFromPages(pages);
    }

    public static byte[] createEncryptedPdf() throws IOException {
        try (PDDocument doc = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            PDPage page = new PDPage();
            doc.addPage(page);
            PDType1Font font = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
            try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
                cs.beginText();
                cs.setFont(font, 11);
                cs.newLineAtOffset(50, 720);
                cs.showText("Confidential protected resume fixture");
                cs.endText();
            }
            AccessPermission permissions = new AccessPermission();
            StandardProtectionPolicy policy = new StandardProtectionPolicy("owner-secret", "user-secret", permissions);
            policy.setEncryptionKeyLength(128);
            doc.protect(policy);
            doc.save(out);
            return out.toByteArray();
        }
    }

    public static byte[] createSampleResumeDocxWithTable() throws IOException {
        try (XWPFDocument doc = new XWPFDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            for (String line : sampleResumeLines()) {
                XWPFParagraph p = doc.createParagraph();
                p.createRun().setText(line);
            }

            XWPFTable table = doc.createTable(2, 2);
            XWPFTableRow row0 = table.getRow(0);
            row0.getCell(0).setText("Certification");
            row0.getCell(1).setText("Year");
            XWPFTableRow row1 = table.getRow(1);
            row1.getCell(0).setText("Cloud Architecture Practitioner");
            row1.getCell(1).setText("2024");

            doc.write(out);
            return out.toByteArray();
        }
    }

    public static byte[] createDocxWithHeaderContact() throws IOException {
        try (XWPFDocument doc = new XWPFDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            XWPFHeader header = doc.createHeader(HeaderFooterType.DEFAULT);
            header.createParagraph().createRun().setText("header.only.contact@example.com");

            XWPFParagraph p1 = doc.createParagraph();
            p1.createRun().setText("Experience");
            XWPFParagraph p2 = doc.createParagraph();
            p2.createRun().setText("- Built backend Java services with strong test coverage.");

            doc.write(out);
            return out.toByteArray();
        }
    }

    public static byte[] createEmptyDocx() throws IOException {
        try (XWPFDocument doc = new XWPFDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            doc.createParagraph();
            doc.write(out);
            return out.toByteArray();
        }
    }

    public static byte[] createPlainZipNotDocx() throws IOException {
        try (ByteArrayOutputStream out = new ByteArrayOutputStream();
             ZipOutputStream zos = new ZipOutputStream(out)) {
            zos.putNextEntry(new ZipEntry("readme.txt"));
            zos.write("Not a Word document".getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();
            zos.finish();
            return out.toByteArray();
        }
    }
}
