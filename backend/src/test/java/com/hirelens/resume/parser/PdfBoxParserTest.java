package com.hirelens.resume.parser;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.hirelens.common.exception.ErrorCode;
import com.hirelens.common.exception.HireLensException;
import com.hirelens.config.ResumeIngestionProperties;
import com.hirelens.resume.TestDocumentFixtures;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class PdfBoxParserTest {

    private PdfBoxParser parser;

    @BeforeEach
    void setUp() {
        parser = new PdfBoxParser(new ResumeIngestionProperties());
    }

    @Test
    void extractsTextAndMetadataFromValidPdf() throws Exception {
        byte[] pdf = TestDocumentFixtures.createSampleResumePdf();

        ParsedDocument parsed = parser.parse(pdf, "sample.pdf");

        assertThat(parsed.documentType()).isEqualTo(SupportedDocumentType.PDF);
        assertThat(parsed.pageCount()).isEqualTo(1);
        assertThat(parsed.likelyScanned()).isFalse();
        assertThat(parsed.emptyOrNearlyEmptyPageCount()).isZero();
        assertThat(parsed.extractedText())
                .contains("Alex Mercer")
                .contains("Work Experience")
                .contains("Technical Skills")
                .contains("Education");
    }

    @Test
    void detectsScannedImageOnlyPdf() throws Exception {
        byte[] scanned = TestDocumentFixtures.createScannedImageOnlyPdf();

        ParsedDocument parsed = parser.parse(scanned, "scanned.pdf");

        assertThat(parsed.likelyScanned()).isTrue();
        assertThat(parsed.hasEmbeddedImages()).isTrue();
        assertThat(parsed.emptyOrNearlyEmptyPageCount()).isEqualTo(1);
        assertThat(parsed.extractionWarnings()).isNotEmpty();
    }

    @Test
    void detectsBlankPdfPage() throws Exception {
        byte[] blank = TestDocumentFixtures.createBlankPdf();

        ParsedDocument parsed = parser.parse(blank, "blank.pdf");

        assertThat(parsed.extractedText()).isBlank();
        assertThat(parsed.emptyOrNearlyEmptyPageCount()).isEqualTo(1);
    }

    @Test
    void rejectsEncryptedPdf() throws Exception {
        byte[] encrypted = TestDocumentFixtures.createEncryptedPdf();

        assertThatThrownBy(() -> parser.parse(encrypted, "protected.pdf"))
                .isInstanceOf(HireLensException.class)
                .extracting(ex -> ((HireLensException) ex).getErrorCode())
                .isEqualTo(ErrorCode.UNPROCESSABLE_DOCUMENT);
    }

    @Test
    void rejectsPdfExceedingMaxPages() throws Exception {
        byte[] elevenPages = TestDocumentFixtures.createMultiPagePdf(11);

        assertThatThrownBy(() -> parser.parse(elevenPages, "too-long.pdf"))
                .isInstanceOf(HireLensException.class)
                .hasMessageContaining("exceeds the maximum allowed limit")
                .extracting(ex -> ((HireLensException) ex).getErrorCode())
                .isEqualTo(ErrorCode.UNPROCESSABLE_DOCUMENT);
    }

    @Test
    void rejectsMalformedPdfBytes() {
        byte[] malformed = "%PDF-1.7\ncorrupted-binary-stream".getBytes(StandardCharsets.UTF_8);

        assertThatThrownBy(() -> parser.parse(malformed, "corrupt.pdf"))
                .isInstanceOf(HireLensException.class)
                .extracting(ex -> ((HireLensException) ex).getErrorCode())
                .isEqualTo(ErrorCode.UNPROCESSABLE_DOCUMENT);
    }
}
