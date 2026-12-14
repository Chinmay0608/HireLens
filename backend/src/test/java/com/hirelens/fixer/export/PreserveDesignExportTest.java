package com.hirelens.fixer.export;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.hirelens.agent.fixer.FixerChangeType;
import com.hirelens.agent.fixer.ResumeFixerAgent;
import com.hirelens.analysis.repository.AnalysisRepository;
import com.hirelens.common.context.OwnerContext;
import com.hirelens.common.exception.ErrorCode;
import com.hirelens.common.exception.HireLensException;
import com.hirelens.config.ResumeIngestionProperties;
import com.hirelens.fixer.dto.ResumePreviewResponse;
import com.hirelens.fixer.export.ExportPreservationReport.PreservationStatus;
import com.hirelens.fixer.export.ExportPreservationReport.SuggestionApplyStatus;
import com.hirelens.fixer.export.LatexSourcePatcher.LatexPatchResult;
import com.hirelens.fixer.model.FixerSessionStatus;
import com.hirelens.fixer.model.FixerSuggestion;
import com.hirelens.fixer.model.ResumeFixerSession;
import com.hirelens.fixer.repository.ResumeFixerSessionRepository;
import com.hirelens.fixer.service.FixerSessionMutationStore;
import com.hirelens.fixer.service.ResumeFixerService;
import com.hirelens.fixer.service.ResumeFixerService.ExportedResumeFile;
import com.hirelens.fixer.service.ResumePreviewAssembler;
import com.hirelens.resume.model.Resume;
import com.hirelens.resume.parser.ParsedDocument;
import com.hirelens.resume.parser.PdfBoxParser;
import com.hirelens.resume.parser.PoiDocxParser;
import com.hirelens.resume.repository.ResumeRepository;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.pdfbox.pdmodel.interactive.action.PDActionURI;
import org.apache.pdfbox.pdmodel.interactive.annotation.PDAnnotationLink;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.text.TextPosition;
import org.apache.poi.openxml4j.opc.PackageRelationship;
import org.apache.poi.xwpf.usermodel.ParagraphAlignment;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFRelation;
import org.apache.poi.xwpf.usermodel.XWPFRun;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTHyperlink;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTR;

class PreserveDesignExportTest {

    private PdfBoxParser pdfParser;
    private PoiDocxParser docxParser;
    private PreservePdfExporter preservePdfExporter;
    private PreserveDocxExporter preserveDocxExporter;
    private LatexSourcePatcher latexPatcher;

    @BeforeEach
    void setUp() {
        ResumeIngestionProperties props = new ResumeIngestionProperties();
        pdfParser = new PdfBoxParser(props);
        docxParser = new PoiDocxParser(props);
        preservePdfExporter = new PreservePdfExporter(pdfParser);
        preserveDocxExporter = new PreserveDocxExporter(docxParser);
        latexPatcher = new LatexSourcePatcher();
    }

    @Test
    void pdfZeroApprovedEditsReturnsExactImmutableOriginalWithLayoutAndAllLinksIntact() throws Exception {
        byte[] originalPdf = createLatexStyleOnePageSerifPdf();
        byte[] snapshotCopy = originalPdf.clone();
        ResumeFixerSession session = buildSession("latex_onepage.pdf", "PDF",
                pdfParser.parse(originalPdf, "latex_onepage.pdf").extractedText(), List.of());

        PreservePdfExporter.PreservationOutcome outcome = preservePdfExporter.evaluateAndExport(originalPdf, session);

        assertThat(outcome.report().status()).isEqualTo(PreservationStatus.FULL_PRESERVATION);
        assertThat(outcome.report().originalPageCount()).isEqualTo(1);
        assertThat(outcome.report().estimatedOutputPageCount()).isEqualTo(1);
        assertThat(outcome.report().pageCountChanged()).isFalse();
        assertThat(outcome.report().hyperlinkAudit().originalLinkCount()).isEqualTo(4);
        assertThat(outcome.report().hyperlinkAudit().preservedLinkCount()).isEqualTo(4);
        assertThat(outcome.exportedBytes()).isEqualTo(snapshotCopy);
        assertThat(originalPdf).isEqualTo(snapshotCopy);
    }

    @Test
    void pdfSafeInPlaceEditPreservesOnePageSerifTypographyCenteredHeaderRightAlignedMetadataAndHyperlinks()
            throws Exception {
        byte[] originalPdf = createLatexStyleOnePageSerifPdf();
        byte[] snapshotCopy = originalPdf.clone();
        String originalText = pdfParser.parse(originalPdf, "latex_onepage.pdf").extractedText();

        Instant now = Instant.now();
        FixerSuggestion approved = new FixerSuggestion(
                "sug-1",
                "EXPERIENCE",
                "- Built REST APIs with Java 21 and Spring Boot.",
                "- Engineered REST APIs with Java 21 and Spring Boot.",
                "Stronger verb",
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
                "EXPERIENCE",
                "- Maintained database migrations for core services.",
                "- PENDING_EDIT_MUST_NOT_APPEAR",
                "Tighten wording",
                "Database reliability",
                "Maintained database migrations for core services.",
                FixerChangeType.EXPERIENCE_BULLET_REWRITE,
                85,
                true,
                false,
                now);

        FixerSuggestion rejected = new FixerSuggestion(
                "sug-3",
                "PROJECTS",
                "- Implemented PDF annotation extraction.",
                "- REJECTED_EDIT_MUST_NOT_APPEAR",
                "Clarify",
                "PDF",
                "Implemented PDF annotation extraction.",
                FixerChangeType.PROJECT_DESCRIPTION_IMPROVEMENT,
                80,
                true,
                false,
                now);
        rejected.reject(now.plusSeconds(2));

        ResumeFixerSession session = buildSession("latex_onepage.pdf", "PDF", originalText,
                List.of(approved, pending, rejected));

        PreservePdfExporter.PreservationOutcome outcome = preservePdfExporter.evaluateAndExport(originalPdf, session);

        assertThat(outcome.report().status()).isEqualTo(PreservationStatus.FULL_PRESERVATION);
        assertThat(outcome.report().canExportPdfPreserved()).isTrue();
        assertThat(outcome.report().originalPageCount()).isEqualTo(1);
        assertThat(outcome.report().estimatedOutputPageCount()).isEqualTo(1);
        assertThat(outcome.report().pageCountChanged()).isFalse();
        assertThat(outcome.report().overflowDetected()).isFalse();
        assertThat(outcome.report().hyperlinkAudit().originalLinkCount()).isEqualTo(4);
        assertThat(outcome.report().hyperlinkAudit().preservedLinkCount()).isEqualTo(4);
        assertThat(outcome.report().hyperlinkAudit().brokenLinkRisk()).isFalse();
        assertThat(outcome.exportedBytes()).isNotNull();

        // 1. Original PDF bytes were NEVER mutated
        assertThat(originalPdf).isEqualTo(snapshotCopy);

        // 2. Re-parse exported PDF: still 1 page, selectable text, all 4 hyperlinks clickable, no ghost text
        ParsedDocument exportedParsed = pdfParser.parse(outcome.exportedBytes(), "exported.pdf");
        assertThat(exportedParsed.pageCount()).isEqualTo(1);
        assertThat(exportedParsed.extractedLinks()).hasSize(4);
        assertThat(exportedParsed.extractedText())
                .contains("- Engineered REST APIs with Java 21 and Spring Boot.")
                .doesNotContain("- Built REST APIs with Java 21 and Spring Boot.")
                .contains("- Maintained database migrations for core services.")
                .contains("- Implemented PDF annotation extraction.")
                .doesNotContain("PENDING_EDIT_MUST_NOT_APPEAR")
                .doesNotContain("REJECTED_EDIT_MUST_NOT_APPEAR");

        // 3. Visual & geometric fidelity verification on the actual exported PDF:
        //    - Centered header X coordinate preserved & remains serif (Times-Bold)
        //    - Replaced bullet remains serif (Times-Roman) at exact original baseline
        //    - Right-aligned date & project tech stack stay at their exact separate right-aligned X positions (never merged!)
        List<CapturedSpan> beforeSpans = captureSpans(originalPdf);
        List<CapturedSpan> afterSpans = captureSpans(outcome.exportedBytes());

        CapturedSpan headerBefore = findSpan(beforeSpans, "Alex Synthetic");
        CapturedSpan headerAfter = findSpan(afterSpans, "Alex Synthetic");
        assertThat(headerAfter.x()).isEqualTo(headerBefore.x());
        assertThat(headerAfter.fontName()).containsIgnoringCase("Times");

        CapturedSpan dateBefore = findSpan(beforeSpans, "Jan 2023 - Present");
        CapturedSpan dateAfter = findSpan(afterSpans, "Jan 2023 - Present");
        assertThat(dateAfter.x()).isGreaterThan(400f);
        assertThat(dateAfter.x()).isEqualTo(dateBefore.x());

        CapturedSpan stackBefore = findSpan(beforeSpans, "Java 21, Spring Boot, MongoDB");
        CapturedSpan stackAfter = findSpan(afterSpans, "Java 21, Spring Boot, MongoDB");
        CapturedSpan projAfter = findSpan(afterSpans, "HireLens Engine");
        assertThat(stackAfter.x()).isEqualTo(stackBefore.x());
        assertThat(stackAfter.x() - projAfter.x()).isGreaterThan(200f);

        CapturedSpan bulletAfter = findSpan(afterSpans, "- Engineered REST APIs with Java 21 and Spring Boot.");
        assertThat(bulletAfter.fontName()).containsIgnoringCase("Times");
    }

    @Test
    void pdfDetectsHorizontalOverflowAndFlagsManualReviewInsteadOfCorruptingLayout() throws Exception {
        byte[] originalPdf = createLatexStyleOnePageSerifPdf();
        String originalText = pdfParser.parse(originalPdf, "latex_onepage.pdf").extractedText();

        Instant now = Instant.now();
        // Extremely long replacement that would overflow the 1-page width / collide with right margin
        FixerSuggestion overflowing = new FixerSuggestion(
                "sug-overflow",
                "EXPERIENCE",
                "- Built REST APIs with Java 21 and Spring Boot.",
                "- Architected, designed, implemented, stress-tested, and deployed resilient high-throughput multi-region REST APIs using Java 21, Spring Boot 3, MongoDB Atlas, Docker, and Nginx across distributed teams.",
                "Long rewrite",
                "Backend",
                "Built REST APIs with Java 21 and Spring Boot.",
                FixerChangeType.EXPERIENCE_BULLET_REWRITE,
                85,
                false,
                true,
                now);
        overflowing.approve(now.plusSeconds(1));

        ResumeFixerSession session = buildSession("latex_onepage.pdf", "PDF", originalText, List.of(overflowing));
        PreservePdfExporter.PreservationOutcome outcome = preservePdfExporter.evaluateAndExport(originalPdf, session);

        assertThat(outcome.report().status()).isEqualTo(PreservationStatus.MANUAL_REVIEW_REQUIRED);
        assertThat(outcome.report().overflowDetected()).isTrue();
        assertThat(outcome.report().canExportPdfPreserved()).isFalse();
        assertThat(outcome.exportedBytes()).isNull();
        assertThat(outcome.report().layoutWarnings()).anyMatch(w -> w.contains("Overflow detected"));
        assertThat(outcome.report().suggestionChecks())
                .singleElement()
                .satisfies(c -> assertThat(c.status()).isEqualTo(SuggestionApplyStatus.MANUAL_REVIEW_REQUIRED));
    }

    @Test
    void pdfRejectsEditOverlappingClickableHyperlinkAndMultiLineEdit() throws Exception {
        byte[] originalPdf = createLatexStyleOnePageSerifPdf();
        String originalText = pdfParser.parse(originalPdf, "latex_onepage.pdf").extractedText();

        Instant now = Instant.now();
        // 1. Overlaps clickable LinkedIn annotation
        FixerSuggestion linkOverlap = new FixerSuggestion(
                "sug-link",
                "HEADER",
                "LinkedIn",
                "LinkedIn Profile",
                "Expand label",
                "Links",
                "LinkedIn",
                FixerChangeType.CLARITY_GRAMMAR_READABILITY,
                80,
                false,
                true,
                now);
        linkOverlap.approve(now.plusSeconds(1));

        // 2. Multi-line replacement
        FixerSuggestion multiLine = new FixerSuggestion(
                "sug-multi",
                "EXPERIENCE",
                "- Built REST APIs with Java 21 and Spring Boot.",
                "- Line one rewrite.\n- Line two rewrite.",
                "Split bullet",
                "Clarity",
                "Built REST APIs with Java 21 and Spring Boot.",
                FixerChangeType.EXPERIENCE_BULLET_REWRITE,
                80,
                false,
                true,
                now);
        multiLine.approve(now.plusSeconds(2));

        ResumeFixerSession session = buildSession("latex_onepage.pdf", "PDF", originalText,
                List.of(linkOverlap, multiLine));
        PreservePdfExporter.PreservationOutcome outcome = preservePdfExporter.evaluateAndExport(originalPdf, session);

        assertThat(outcome.report().status()).isEqualTo(PreservationStatus.MANUAL_REVIEW_REQUIRED);
        assertThat(outcome.exportedBytes()).isNull();
        assertThat(outcome.report().suggestionChecks())
                .allSatisfy(c -> assertThat(c.status()).isEqualTo(SuggestionApplyStatus.MANUAL_REVIEW_REQUIRED));
    }

    @Test
    void docxPreserveModeRetainsCenteredHeaderGeorgiaTypographyAndClickableHyperlinks() throws Exception {
        byte[] originalDocx = createStyledDocxWithHyperlinks();
        byte[] snapshotCopy = originalDocx.clone();
        String originalText = docxParser.parse(originalDocx, "styled.docx").extractedText();

        Instant now = Instant.now();
        FixerSuggestion approved = new FixerSuggestion(
                "sug-1",
                "EXPERIENCE",
                "Built Java 21 REST services.",
                "Engineered Java 21 REST services with clean modular design.",
                "Stronger verb",
                "Java 21",
                "Built Java 21 REST services.",
                FixerChangeType.EXPERIENCE_BULLET_REWRITE,
                91,
                true,
                false,
                now);
        approved.approve(now.plusSeconds(1));

        FixerSuggestion rejected = new FixerSuggestion(
                "sug-2",
                "EXPERIENCE",
                "Maintained automated integration test suites.",
                "REJECTED_DOCX_CHANGE",
                "Reword",
                "Testing",
                "Maintained automated integration test suites.",
                FixerChangeType.EXPERIENCE_BULLET_REWRITE,
                82,
                true,
                false,
                now);
        rejected.reject(now.plusSeconds(2));

        ResumeFixerSession session = buildSession("styled.docx", "DOCX", originalText, List.of(approved, rejected));
        PreserveDocxExporter.PreservationOutcome outcome = preserveDocxExporter.evaluateAndExport(originalDocx, session);

        assertThat(outcome.report().status()).isEqualTo(PreservationStatus.FULL_PRESERVATION);
        assertThat(outcome.report().canExportDocxPreserved()).isTrue();
        assertThat(outcome.report().hyperlinkAudit().originalLinkCount()).isEqualTo(2);
        assertThat(outcome.report().hyperlinkAudit().preservedLinkCount()).isEqualTo(2);
        assertThat(outcome.exportedBytes()).isNotNull();
        assertThat(originalDocx).isEqualTo(snapshotCopy);

        // Verify exported DOCX retains Georgia font, centered header alignment, clickable links, and approved-only text
        ParsedDocument exportedParsed = docxParser.parse(outcome.exportedBytes(), "styled_optimized.docx");
        assertThat(exportedParsed.extractedLinks()).hasSize(2);
        assertThat(exportedParsed.extractedText())
                .contains("Engineered Java 21 REST services with clean modular design.")
                .doesNotContain("Built Java 21 REST services.")
                .contains("Maintained automated integration test suites.")
                .doesNotContain("REJECTED_DOCX_CHANGE");

        try (XWPFDocument exportedDoc = new XWPFDocument(new ByteArrayInputStream(outcome.exportedBytes()))) {
            XWPFParagraph header = exportedDoc.getParagraphs().get(0);
            assertThat(header.getAlignment()).isEqualTo(ParagraphAlignment.CENTER);
            assertThat(header.getRuns().get(0).getFontFamily()).isEqualTo("Georgia");

            XWPFParagraph editedPara = exportedDoc.getParagraphs().stream()
                    .filter(p -> p.getText().contains("Engineered Java 21 REST services"))
                    .findFirst()
                    .orElseThrow();
            assertThat(editedPara.getRuns().get(0).getFontFamily()).isEqualTo("Georgia");
            assertThat(editedPara.getRuns().get(0).getFontSizeAsDouble()).isEqualTo(10.5);
        }
    }

    @Test
    void latexSourcePatcherAppliesOnlyApprovedEditsWhilePreservingMacrosAndHrefLinks() {
        String tex = """
                \\documentclass[10pt]{article}
                \\begin{document}
                \\begin{center}
                  {\\Large \\textbf{Alex Synthetic}}\\\\
                  \\href{https://linkedin.com/in/alex}{LinkedIn} $|$ \\href{https://github.com/alex}{GitHub}
                \\end{center}
                \\section*{Experience}
                \\textbf{Backend Engineer} \\hfill Jan 2023 -- Present
                \\begin{itemize}
                  \\item Built REST APIs with Java 21 and improved latency by 25\\%.
                  \\item Maintained database migrations for core services.
                \\end{itemize}
                \\end{document}
                """;

        Instant now = Instant.now();
        FixerSuggestion approved = new FixerSuggestion(
                "sug-1",
                "EXPERIENCE",
                "- Built REST APIs with Java 21 and improved latency by 25%.",
                "- Engineered resilient REST APIs with Java 21 and reduced latency by 25%.",
                "Stronger verb",
                "Java 21",
                "Built REST APIs with Java 21 and improved latency by 25%.",
                FixerChangeType.EXPERIENCE_BULLET_REWRITE,
                92,
                true,
                false,
                now);
        approved.approve(now.plusSeconds(1));

        FixerSuggestion pending = new FixerSuggestion(
                "sug-2",
                "EXPERIENCE",
                "- Maintained database migrations for core services.",
                "- PENDING_TEX_SHOULD_NOT_APPLY",
                "Reword",
                "DB",
                "Maintained database migrations for core services.",
                FixerChangeType.EXPERIENCE_BULLET_REWRITE,
                80,
                true,
                false,
                now);

        ResumeFixerSession session = buildSession("resume.pdf", "PDF", "", List.of(approved, pending));
        LatexPatchResult result = latexPatcher.patch(tex, session);

        assertThat(result.appliedCount()).isEqualTo(1);
        assertThat(result.manualReviewCount()).isZero();
        assertThat(result.patchedLatexSource())
                .contains("\\href{https://linkedin.com/in/alex}{LinkedIn}")
                .contains("\\hfill Jan 2023 -- Present")
                .contains("Engineered resilient REST APIs with Java 21 and reduced latency by 25\\%.")
                .contains("Maintained database migrations for core services.")
                .doesNotContain("PENDING_TEX_SHOULD_NOT_APPLY");
    }

    @Test
    void serviceDefaultsToPreserveOriginalDesignBlocksUnsafePdfAndAllowsExplicitAtsTemplateAndOriginalDownload()
            throws Exception {
        byte[] originalPdf = createLatexStyleOnePageSerifPdf();
        String originalText = pdfParser.parse(originalPdf, "latex_onepage.pdf").extractedText();

        String sessionId = new ObjectId().toHexString();
        String resumeId = new ObjectId().toHexString();

        Resume resume = new Resume("owner-A", "latex_onepage.pdf", "application/pdf", "PDF",
                originalPdf.length, "hash-1", originalText, null);
        resume.setId(resumeId);
        resume.setOriginalFileBytes(originalPdf);

        Instant now = Instant.now();
        FixerSuggestion overflowing = new FixerSuggestion(
                "sug-overflow",
                "EXPERIENCE",
                "- Built REST APIs with Java 21 and Spring Boot.",
                "- Architected, designed, implemented, stress-tested, and deployed resilient high-throughput multi-region REST APIs using Java 21, Spring Boot 3, MongoDB Atlas, Docker, and Nginx across distributed teams.",
                "Long rewrite",
                "Backend",
                "Built REST APIs with Java 21 and Spring Boot.",
                FixerChangeType.EXPERIENCE_BULLET_REWRITE,
                85,
                false,
                true,
                now);
        overflowing.approve(now.plusSeconds(1));

        ResumeFixerSession session = buildSession("latex_onepage.pdf", "PDF", originalText, List.of(overflowing));
        session.setId(sessionId);
        session.setOwnerId("owner-A");
        session.setResumeId(resumeId);

        ResumeFixerSessionRepository sessionRepo = mock(ResumeFixerSessionRepository.class);
        ResumeRepository resumeRepo = mock(ResumeRepository.class);
        OwnerContext ownerContext = mock(OwnerContext.class);
        when(ownerContext.getCurrentOwnerId()).thenReturn("owner-A");
        when(sessionRepo.findByIdAndOwnerId(sessionId, "owner-A")).thenReturn(Optional.of(session));
        when(resumeRepo.findByIdAndOwnerId(resumeId, "owner-A")).thenReturn(Optional.of(resume));

        ResumeFixerService service = new ResumeFixerService(
                sessionRepo,
                mock(FixerSessionMutationStore.class),
                mock(AnalysisRepository.class),
                resumeRepo,
                ownerContext,
                mock(ResumeFixerAgent.class),
                new ResumePreviewAssembler(),
                new PdfResumeExporter(),
                new DocxResumeExporter());

        // 1. Default preview uses PRESERVE_ORIGINAL_DESIGN and flags overflow
        ResumePreviewResponse defaultPreview = service.previewSession(sessionId);
        assertThat(defaultPreview.exportMode()).isEqualTo(ExportMode.PRESERVE_ORIGINAL_DESIGN);
        assertThat(defaultPreview.preservationReport().status()).isEqualTo(PreservationStatus.MANUAL_REVIEW_REQUIRED);
        assertThat(defaultPreview.preservationReport().overflowDetected()).isTrue();

        // 2. Default exportPdf blocks silent corruption with 409 CONFLICT
        assertThatThrownBy(() -> service.exportPdf(sessionId))
                .isInstanceOf(HireLensException.class)
                .extracting(ex -> ((HireLensException) ex).getErrorCode())
                .isEqualTo(ErrorCode.CONFLICT);

        // 3. Explicit Mode B preview warns original layout will NOT be preserved, and Mode B export succeeds
        ResumePreviewResponse atsPreview = service.previewSession(sessionId, ExportMode.ATS_FRIENDLY_TEMPLATE);
        assertThat(atsPreview.exportMode()).isEqualTo(ExportMode.ATS_FRIENDLY_TEMPLATE);
        assertThat(atsPreview.preservationReport().status()).isEqualTo(PreservationStatus.ATS_TEMPLATE_REBUILD);
        assertThat(atsPreview.preservationReport().layoutWarnings())
                .anyMatch(w -> w.contains("will NOT be preserved"));

        ExportedResumeFile atsFile = service.exportPdf(sessionId, ExportMode.ATS_FRIENDLY_TEMPLATE);
        assertThat(atsFile.fileName()).endsWith("_ats_template.pdf");
        assertThat(atsFile.content().length).isGreaterThan(500);

        // 4. Download untouched original returns byte-for-byte identical source PDF
        ExportedResumeFile origFile = service.exportOriginal(sessionId);
        assertThat(Arrays.equals(origFile.content(), originalPdf)).isTrue();
    }

    private ResumeFixerSession buildSession(
            String fileName, String docType, String originalText, List<FixerSuggestion> suggestions) {
        ResumeFixerSession session = new ResumeFixerSession();
        session.setId(new ObjectId().toHexString());
        session.setOwnerId("owner-A");
        session.setAnalysisId(new ObjectId().toHexString());
        session.setResumeId(new ObjectId().toHexString());
        session.setOriginalFileName(fileName);
        session.setOriginalDocumentType(docType);
        session.setOriginalPageCount(1);
        session.setOriginalResumeText(originalText);
        session.setSessionStatus(FixerSessionStatus.ACTIVE);
        session.setSuggestions(suggestions);
        return session;
    }

    /**
     * Synthesizes a 1-page LaTeX-style serif resume PDF featuring a centered header, horizontal
     * section rules, right-aligned dates & project technology stacks, and 4 clickable PDF URI annotations.
     */
    private byte[] createLatexStyleOnePageSerifPdf() throws IOException {
        try (PDDocument doc = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            PDPage page = new PDPage(PDRectangle.LETTER);
            doc.addPage(page);
            PDType1Font serifRegular = new PDType1Font(Standard14Fonts.FontName.TIMES_ROMAN);
            PDType1Font serifBold = new PDType1Font(Standard14Fonts.FontName.TIMES_BOLD);
            PDType1Font serifItalic = new PDType1Font(Standard14Fonts.FontName.TIMES_ITALIC);

            float pageWidth = page.getMediaBox().getWidth();
            try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
                // Centered header
                String name = "Alex Synthetic";
                float nameW = (serifBold.getStringWidth(name) / 1000f) * 16f;
                draw(cs, serifBold, 16f, (pageWidth - nameW) / 2f, 750f, name);

                draw(cs, serifRegular, 10f, 155f, 732f, "alex@example.invalid");
                draw(cs, serifRegular, 10f, 270f, 732f, "LinkedIn");
                draw(cs, serifRegular, 10f, 330f, 732f, "GitHub");

                // Section 1: Experience + horizontal rule
                draw(cs, serifBold, 11f, 45f, 702f, "EXPERIENCE");
                cs.setLineWidth(0.7f);
                cs.moveTo(45f, 698f);
                cs.lineTo(pageWidth - 45f, 698f);
                cs.stroke();

                draw(cs, serifBold, 10f, 45f, 682f, "Backend Engineer, Acme Corp");
                draw(cs, serifItalic, 10f, 480f, 682f, "Jan 2023 - Present");
                draw(cs, serifRegular, 10f, 55f, 666f, "- Built REST APIs with Java 21 and Spring Boot.");
                draw(cs, serifRegular, 10f, 55f, 650f, "- Maintained database migrations for core services.");

                // Section 2: Projects + horizontal rule + right-aligned tech stack + [Github] link
                draw(cs, serifBold, 11f, 45f, 622f, "PROJECTS");
                cs.moveTo(45f, 618f);
                cs.lineTo(pageWidth - 45f, 618f);
                cs.stroke();

                draw(cs, serifBold, 10f, 45f, 602f, "HireLens Engine");
                draw(cs, serifRegular, 10f, 140f, 602f, "[Github]");
                draw(cs, serifItalic, 10f, 430f, 602f, "Java 21, Spring Boot, MongoDB");
                draw(cs, serifRegular, 10f, 55f, 586f, "- Implemented PDF annotation extraction.");

                // Section 3: Publications + [Paper] link
                draw(cs, serifBold, 11f, 45f, 558f, "PUBLICATIONS");
                cs.moveTo(45f, 554f);
                cs.lineTo(pageWidth - 45f, 554f);
                cs.stroke();
                draw(cs, serifRegular, 10f, 45f, 538f, "Document Fidelity Study");
                draw(cs, serifRegular, 10f, 175f, 538f, "[Paper]");
            }

            addUriLink(page, 268f, 729f, 45f, 14f, "https://linkedin.com/in/alex-synthetic");
            addUriLink(page, 328f, 729f, 40f, 14f, "https://github.com/alex-synthetic");
            addUriLink(page, 138f, 599f, 44f, 14f, "https://github.com/alex-synthetic/hirelens");
            addUriLink(page, 173f, 535f, 40f, 14f, "https://arxiv.org/abs/2501.00001");

            doc.save(out);
            return out.toByteArray();
        }
    }

    private byte[] createStyledDocxWithHyperlinks() throws IOException {
        try (XWPFDocument doc = new XWPFDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            XWPFParagraph header = doc.createParagraph();
            header.setAlignment(ParagraphAlignment.CENTER);
            XWPFRun nameRun = header.createRun();
            nameRun.setFontFamily("Georgia");
            nameRun.setFontSize(16);
            nameRun.setBold(true);
            nameRun.setText("Alex Synthetic");

            XWPFParagraph contact = doc.createParagraph();
            contact.setAlignment(ParagraphAlignment.CENTER);
            XWPFRun emailRun = contact.createRun();
            emailRun.setFontFamily("Georgia");
            emailRun.setFontSize(10);
            emailRun.setText("alex@example.invalid | ");
            addDocxHyperlink(contact, "https://linkedin.com/in/alex-synthetic", "LinkedIn");
            XWPFRun sepRun = contact.createRun();
            sepRun.setFontFamily("Georgia");
            sepRun.setFontSize(10);
            sepRun.setText(" | ");
            addDocxHyperlink(contact, "https://github.com/alex-synthetic", "[Github]");

            XWPFParagraph expHeading = doc.createParagraph();
            XWPFRun hRun = expHeading.createRun();
            hRun.setFontFamily("Georgia");
            hRun.setBold(true);
            hRun.setText("EXPERIENCE");

            XWPFParagraph bullet1 = doc.createParagraph();
            XWPFRun b1 = bullet1.createRun();
            b1.setFontFamily("Georgia");
            b1.setFontSize(10.5);
            b1.setText("Built Java 21 REST services.");

            XWPFParagraph bullet2 = doc.createParagraph();
            XWPFRun b2 = bullet2.createRun();
            b2.setFontFamily("Georgia");
            b2.setFontSize(10.5);
            b2.setText("Maintained automated integration test suites.");

            doc.write(out);
            return out.toByteArray();
        }
    }

    private void addDocxHyperlink(XWPFParagraph paragraph, String url, String label) {
        PackageRelationship rel = paragraph.getPart().getPackagePart()
                .addExternalRelationship(url, XWPFRelation.HYPERLINK.getRelation());
        CTHyperlink ctLink = paragraph.getCTP().addNewHyperlink();
        ctLink.setId(rel.getId());
        CTR r = ctLink.addNewR();
        r.addNewT().setStringValue(label);
    }

    private void draw(PDPageContentStream cs, PDType1Font font, float size, float x, float y, String text)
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

    private record CapturedSpan(String text, float x, String fontName) {}

    private List<CapturedSpan> captureSpans(byte[] pdfBytes) throws IOException {
        List<CapturedSpan> spans = new ArrayList<>();
        try (PDDocument doc = Loader.loadPDF(pdfBytes)) {
            PDFTextStripper stripper = new PDFTextStripper() {
                @Override
                protected void writeString(String text, List<TextPosition> textPositions) {
                    if (textPositions == null || textPositions.isEmpty()) {
                        return;
                    }
                    List<List<TextPosition>> groups = new ArrayList<>();
                    List<TextPosition> current = new ArrayList<>();
                    for (TextPosition tp : textPositions) {
                        if (!current.isEmpty()) {
                            TextPosition prev = current.get(current.size() - 1);
                            if (tp.getXDirAdj() - prev.getEndX() > 16f) {
                                groups.add(current);
                                current = new ArrayList<>();
                            }
                        }
                        current.add(tp);
                    }
                    if (!current.isEmpty()) {
                        groups.add(current);
                    }
                    for (List<TextPosition> g : groups) {
                        StringBuilder sb = new StringBuilder();
                        for (TextPosition tp : g) {
                            sb.append(tp.getUnicode());
                        }
                        String trimmed = sb.toString().trim();
                        if (!trimmed.isEmpty()) {
                            spans.add(new CapturedSpan(
                                    trimmed,
                                    Math.round(g.get(0).getXDirAdj() * 10f) / 10f,
                                    g.get(0).getFont().getName()));
                        }
                    }
                }
            };
            stripper.setSortByPosition(true);
            stripper.getText(doc);
        }
        return spans;
    }

    private CapturedSpan findSpan(List<CapturedSpan> spans, String target) {
        return spans.stream()
                .filter(s -> s.text().equals(target))
                .findFirst()
                .orElseThrow(() -> new AssertionError("Span not found: " + target + " in " + spans));
    }
}
