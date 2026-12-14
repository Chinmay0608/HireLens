package com.hirelens.resume.controller;

import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.notNullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.hirelens.resume.TestDocumentFixtures;
import com.hirelens.resume.model.Resume;
import com.hirelens.resume.repository.ResumeRepository;
import com.hirelens.resume.service.ResumeDeletionPolicyHandler;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("local")
class ResumeControllerIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private ResumeRepository resumeRepository;

    @MockitoBean
    private ResumeDeletionPolicyHandler deletionPolicyHandler;

    @Test
    void uploadListGetAndDeletePdfResumeFlow() throws Exception {
        String generatedId = new ObjectId().toHexString();
        AtomicReference<Resume> stored = new AtomicReference<>();

        when(resumeRepository.existsByOwnerIdAndContentHash(any(), any())).thenReturn(false);
        when(resumeRepository.save(any(Resume.class))).thenAnswer(inv -> {
            Resume r = inv.getArgument(0);
            r.setId(generatedId);
            r.setCreatedAt(Instant.now());
            stored.set(r);
            return r;
        });

        byte[] pdfBytes = TestDocumentFixtures.createSampleResumePdf();
        MockMultipartFile pdfFile = new MockMultipartFile(
                "file", "alex_mercer_resume.pdf", "application/pdf", pdfBytes);

        // 1. Upload PDF
        mockMvc.perform(multipart("/api/v1/resumes")
                        .file(pdfFile)
                        .param("seniorityProfile", "MID_LEVEL"))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", "/api/v1/resumes/" + generatedId))
                .andExpect(jsonPath("$.id").value(generatedId))
                .andExpect(jsonPath("$.documentType").value("PDF"))
                .andExpect(jsonPath("$.contentHash", notNullValue()))
                .andExpect(jsonPath("$.extractedText", notNullValue()))
                .andExpect(jsonPath("$.structuralAtsReport.structuralScore").isNumber())
                .andExpect(jsonPath("$.structuralAtsReport.isLikelyScanned").value(false))
                .andExpect(jsonPath("$.structuralAtsReport.componentScores", hasSize(5)));

        // 2. List Resumes (must NOT include extractedText)
        when(resumeRepository.findSummariesByOwnerIdOrderByCreatedAtDesc(eq("local-default-user"), any()))
                .thenReturn(List.of(stored.get()));
        when(resumeRepository.countByOwnerId("local-default-user")).thenReturn(1L);

        mockMvc.perform(get("/api/v1/resumes"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalCount").value(1))
                .andExpect(jsonPath("$.items[0].id").value(generatedId))
                .andExpect(jsonPath("$.items[0].extractedText").doesNotExist());

        // 3. Get Detail
        when(resumeRepository.findByIdAndOwnerId(generatedId, "local-default-user"))
                .thenReturn(Optional.of(stored.get()));

        mockMvc.perform(get("/api/v1/resumes/" + generatedId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(generatedId))
                .andExpect(jsonPath("$.extractedText").isString());

        // 4. Delete Resume (default preserve policy)
        when(deletionPolicyHandler.handleReferencingAnalyses(any(), eq(false), any())).thenReturn(0L);
        when(resumeRepository.deleteByIdAndOwnerId(generatedId, "local-default-user")).thenReturn(1L);

        mockMvc.perform(delete("/api/v1/resumes/" + generatedId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.deletedResumeId").value(generatedId))
                .andExpect(jsonPath("$.deletionMode").value("PRESERVE_ANALYSES"));
    }

    @Test
    void uploadDocxResumeSucceeds() throws Exception {
        String generatedId = new ObjectId().toHexString();
        when(resumeRepository.existsByOwnerIdAndContentHash(any(), any())).thenReturn(false);
        when(resumeRepository.save(any(Resume.class))).thenAnswer(inv -> {
            Resume r = inv.getArgument(0);
            r.setId(generatedId);
            r.setCreatedAt(Instant.now());
            return r;
        });

        byte[] docxBytes = TestDocumentFixtures.createSampleResumeDocxWithTable();
        MockMultipartFile docxFile = new MockMultipartFile(
                "file",
                "alex_mercer_resume.docx",
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                docxBytes);

        mockMvc.perform(multipart("/api/v1/resumes").file(docxFile))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.documentType").value("DOCX"))
                .andExpect(jsonPath("$.structuralAtsReport.structuralScore").isNumber());
    }

    @Test
    void validationErrorsReturnRfc7807ProblemDetail() throws Exception {
        // Invalid ObjectId
        mockMvc.perform(get("/api/v1/resumes/not-a-valid-id"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("INVALID_IDENTIFIER"))
                .andExpect(jsonPath("$.correlationId").exists());

        // Spoofed file signature
        MockMultipartFile spoofed = new MockMultipartFile(
                "file", "spoof.pdf", "application/pdf", "not-a-pdf".getBytes(StandardCharsets.UTF_8));
        mockMvc.perform(multipart("/api/v1/resumes").file(spoofed))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(jsonPath("$.errorCode").value("UNSUPPORTED_MEDIA_TYPE"));

        // Scanned image-only PDF (0 selectable text)
        MockMultipartFile scanned = new MockMultipartFile(
                "file", "scanned.pdf", "application/pdf", TestDocumentFixtures.createScannedImageOnlyPdf());
        mockMvc.perform(multipart("/api/v1/resumes").file(scanned))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.errorCode").value("UNPROCESSABLE_DOCUMENT"));

        // Encrypted PDF
        MockMultipartFile encrypted = new MockMultipartFile(
                "file", "locked.pdf", "application/pdf", TestDocumentFixtures.createEncryptedPdf());
        mockMvc.perform(multipart("/api/v1/resumes").file(encrypted))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.errorCode").value("UNPROCESSABLE_DOCUMENT"));
    }
}
