package com.hirelens.fixer.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.hirelens.agent.fixer.FixerChangeType;
import com.hirelens.config.ResumeIngestionProperties;
import com.hirelens.fixer.export.DocxResumeExporter;
import com.hirelens.fixer.export.PdfResumeExporter;
import com.hirelens.fixer.model.FixerSuggestion;
import com.hirelens.fixer.model.ResumeFixerSession;
import com.hirelens.fixer.service.ResumePreviewAssembler.ResumePreviewResult;
import com.hirelens.resume.parser.ParsedDocument;
import com.hirelens.resume.parser.PdfBoxParser;
import com.hirelens.resume.parser.PoiDocxParser;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

class ResumePreviewAssemblerAndExportTest {

    private static final String ORIGINAL_RESUME = """
            Alex Mercer
            alex.mercer@example.com | github.com/alexmercer

            SUMMARY
            Backend engineer working on Java and Spring Boot services.

            EXPERIENCE
            Senior Software Engineer, Acme Corp (2021 - Present)
            - Built REST APIs with Java 21 and Spring Boot.
            - Reviewed code for teammates.

            SKILLS
            Java 21, Spring Boot, MongoDB, Docker
            """;

    private final ResumePreviewAssembler assembler = new ResumePreviewAssembler();
    private final PdfResumeExporter pdfExporter = new PdfResumeExporter();
    private final DocxResumeExporter docxExporter = new DocxResumeExporter();
    private final ResumeIngestionProperties ingestionProperties = new ResumeIngestionProperties();
    private final PdfBoxParser pdfParser = new PdfBoxParser(ingestionProperties);
    private final PoiDocxParser docxParser = new PoiDocxParser(ingestionProperties);

    @Test
    void appliesOnlyApprovedChangesAndExcludesPendingAndRejectedFromPreviewAndExports() {
        Instant now = Instant.now();
        FixerSuggestion approved = new FixerSuggestion(
                "sug-1",
                "EXPERIENCE",
                "- Built REST APIs with Java 21 and Spring Boot.",
                "- Architected production REST APIs with Java 21 and Spring Boot -> clean modular services.",
                "Stronger action verb",
                "Java 21 APIs",
                "Built REST APIs with Java 21 and Spring Boot.",
                FixerChangeType.EXPERIENCE_BULLET_REWRITE,
                92,
                true,
                false,
                now);
        approved.approve(now.plusSeconds(1));

        FixerSuggestion pending = new FixerSuggestion(
                "sug-2",
                "SUMMARY",
                "Backend engineer working on Java and Spring Boot services.",
                "PENDING_SHOULD_NOT_APPEAR_IN_EXPORT",
                "Tighten summary",
                "Summary alignment",
                "Backend engineer working on Java and Spring Boot services.",
                FixerChangeType.SUMMARY_IMPROVEMENT,
                85,
                true,
                false,
                now);

        FixerSuggestion rejected = new FixerSuggestion(
                "sug-3",
                "EXPERIENCE",
                "- Reviewed code for teammates.",
                "REJECTED_SHOULD_NOT_APPEAR_IN_EXPORT",
                "Clarify mentoring",
                "Mentorship",
                "Reviewed code for teammates.",
                FixerChangeType.EXPERIENCE_BULLET_REWRITE,
                80,
                true,
                false,
                now);
        rejected.reject(now.plusSeconds(2));

        ResumeFixerSession session = new ResumeFixerSession();
        session.setId("677000000000000000000001");
        session.setAnalysisId("677000000000000000000002");
        session.setResumeId("677000000000000000000003");
        session.setOriginalFileName("alex_resume.pdf");
        session.setJobTitle("Senior Java Backend Engineer");
        session.setOriginalResumeText(ORIGINAL_RESUME);
        session.setSuggestions(List.of(approved, pending, rejected));

        // 1. Deterministic Preview check
        ResumePreviewResult preview = assembler.assemble(session);
        assertThat(preview.approvedCount()).isEqualTo(1);
        assertThat(preview.pendingCount()).isEqualTo(1);
        assertThat(preview.rejectedCount()).isEqualTo(1);
        assertThat(preview.appliedSuggestionCount()).isEqualTo(1);
        assertThat(preview.appliedSuggestionIds()).containsExactly("sug-1");
        assertThat(preview.originalResumeUnchanged()).isTrue();
        assertThat(preview.previewText()).contains("Architected production REST APIs with Java 21 and Spring Boot");
        assertThat(preview.previewText()).contains("Backend engineer working on Java and Spring Boot services.");
        assertThat(preview.previewText()).contains("Reviewed code for teammates.");
        assertThat(preview.previewText()).doesNotContain("PENDING_SHOULD_NOT_APPEAR_IN_EXPORT");
        assertThat(preview.previewText()).doesNotContain("REJECTED_SHOULD_NOT_APPEAR_IN_EXPORT");

        // 2. PDF export check — valid PDF magic bytes & round-trip parseable by PdfBoxParser
        byte[] pdfBytes = pdfExporter.export(preview);
        assertThat(pdfBytes.length).isGreaterThan(500);
        assertThat(new String(pdfBytes, 0, 5, StandardCharsets.US_ASCII)).isEqualTo("%PDF-");
        ParsedDocument parsedPdf = pdfParser.parse(pdfBytes, "alex_resume_optimized.pdf");
        assertThat(parsedPdf.extractedText()).contains("Architected production REST APIs with Java 21 and Spring Boot");
        assertThat(parsedPdf.extractedText()).doesNotContain("PENDING_SHOULD_NOT_APPEAR_IN_EXPORT");
        assertThat(parsedPdf.extractedText()).doesNotContain("REJECTED_SHOULD_NOT_APPEAR_IN_EXPORT");

        // 3. DOCX export check — valid ZIP/OOXML magic bytes & round-trip parseable by PoiDocxParser
        byte[] docxBytes = docxExporter.export(preview);
        assertThat(docxBytes.length).isGreaterThan(500);
        assertThat(docxBytes[0]).isEqualTo((byte) 'P');
        assertThat(docxBytes[1]).isEqualTo((byte) 'K');
        ParsedDocument parsedDocx = docxParser.parse(docxBytes, "alex_resume_optimized.docx");
        assertThat(parsedDocx.extractedText()).contains("Architected production REST APIs with Java 21 and Spring Boot");
        assertThat(parsedDocx.extractedText()).doesNotContain("PENDING_SHOULD_NOT_APPEAR_IN_EXPORT");
        assertThat(parsedDocx.extractedText()).doesNotContain("REJECTED_SHOULD_NOT_APPEAR_IN_EXPORT");
    }

    @Test
    void handlesUnicodePunctuationSafelyDuringPdfExport() {
        ResumeFixerSession session = new ResumeFixerSession();
        session.setId("677000000000000000000009");
        session.setOriginalResumeText("Alex Mercer\nEXPERIENCE\n• Delivered “reliable” APIs — fast → clean.");
        session.setSuggestions(List.of());

        ResumePreviewResult preview = assembler.assemble(session);
        byte[] pdfBytes = pdfExporter.export(preview);
        ParsedDocument parsedPdf = pdfParser.parse(pdfBytes, "unicode_safe.pdf");
        assertThat(parsedPdf.extractedText()).contains("Delivered \"reliable\" APIs - fast -> clean.");
    }
}
