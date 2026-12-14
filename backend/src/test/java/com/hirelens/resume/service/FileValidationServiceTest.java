package com.hirelens.resume.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.hirelens.common.exception.ErrorCode;
import com.hirelens.common.exception.HireLensException;
import com.hirelens.config.ResumeIngestionProperties;
import com.hirelens.resume.TestDocumentFixtures;
import com.hirelens.resume.parser.SupportedDocumentType;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;

class FileValidationServiceTest {

    private FileValidationService validationService;

    @BeforeEach
    void setUp() {
        validationService = new FileValidationService(new ResumeIngestionProperties());
    }

    @Test
    void acceptsValidPdfSignatureRegardlessOfClientContentType() throws Exception {
        byte[] pdf = TestDocumentFixtures.createSampleResumePdf();
        MockMultipartFile file = new MockMultipartFile(
                "file", "candidate_resume.pdf", "application/octet-stream", pdf);

        FileValidationService.ValidatedFile validated = validationService.validate(file);

        assertThat(validated.documentType()).isEqualTo(SupportedDocumentType.PDF);
        assertThat(validated.canonicalMimeType()).isEqualTo("application/pdf");
    }

    @Test
    void acceptsValidDocxSignature() throws Exception {
        byte[] docx = TestDocumentFixtures.createSampleResumeDocxWithTable();
        MockMultipartFile file = new MockMultipartFile(
                "file", "candidate_resume.docx", "application/octet-stream", docx);

        FileValidationService.ValidatedFile validated = validationService.validate(file);

        assertThat(validated.documentType()).isEqualTo(SupportedDocumentType.DOCX);
        assertThat(validated.canonicalMimeType())
                .isEqualTo("application/vnd.openxmlformats-officedocument.wordprocessingml.document");
    }

    @Test
    void rejectsSpoofedPdfWithInvalidSignature() {
        MockMultipartFile spoofed = new MockMultipartFile(
                "file", "fake.pdf", "application/pdf", "Hello plain text pretending to be PDF".getBytes(StandardCharsets.UTF_8));

        assertThatThrownBy(() -> validationService.validate(spoofed))
                .isInstanceOf(HireLensException.class)
                .extracting(ex -> ((HireLensException) ex).getErrorCode())
                .isEqualTo(ErrorCode.UNSUPPORTED_MEDIA_TYPE);
    }

    @Test
    void rejectsPlainZipRenamedAsDocx() throws Exception {
        byte[] zip = TestDocumentFixtures.createPlainZipNotDocx();
        MockMultipartFile fakeDocx = new MockMultipartFile(
                "file",
                "archive.docx",
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                zip);

        assertThatThrownBy(() -> validationService.validate(fakeDocx))
                .isInstanceOf(HireLensException.class)
                .extracting(ex -> ((HireLensException) ex).getErrorCode())
                .isEqualTo(ErrorCode.UNSUPPORTED_MEDIA_TYPE);
    }

    @Test
    void rejectsEmptyFile() {
        MockMultipartFile empty = new MockMultipartFile("file", "empty.pdf", "application/pdf", new byte[0]);

        assertThatThrownBy(() -> validationService.validate(empty))
                .isInstanceOf(HireLensException.class)
                .extracting(ex -> ((HireLensException) ex).getErrorCode())
                .isEqualTo(ErrorCode.BAD_REQUEST);
    }

    @Test
    void rejectsFileExceedingConfiguredMaxSize() {
        ResumeIngestionProperties smallLimit = new ResumeIngestionProperties();
        smallLimit.setMaxFileSizeBytes(128);
        FileValidationService strictService = new FileValidationService(smallLimit);

        byte[] oversized = new byte[256];
        oversized[0] = '%';
        oversized[1] = 'P';
        oversized[2] = 'D';
        oversized[3] = 'F';
        oversized[4] = '-';
        MockMultipartFile file = new MockMultipartFile("file", "big.pdf", "application/pdf", oversized);

        assertThatThrownBy(() -> strictService.validate(file))
                .isInstanceOf(HireLensException.class)
                .extracting(ex -> ((HireLensException) ex).getErrorCode())
                .isEqualTo(ErrorCode.PAYLOAD_TOO_LARGE);
    }
}
