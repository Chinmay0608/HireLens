package com.hirelens.fixer.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hirelens.agent.fixer.FixerChangeType;
import com.hirelens.agent.fixer.ResumeFixerPlan;
import com.hirelens.agent.fixer.ResumeFixerPlan.GeneratedSuggestion;
import com.hirelens.ai.AiException;
import com.hirelens.ai.AiException.AiFailureReason;
import com.hirelens.ai.AiExecutionMetadata;
import com.hirelens.ai.AiGateway;
import com.hirelens.ai.AiRequest;
import com.hirelens.ai.AiResponse;
import com.hirelens.analysis.model.Analysis;
import com.hirelens.analysis.model.AnalysisStatus;
import com.hirelens.analysis.repository.AnalysisRepository;
import com.hirelens.fixer.dto.CreateFixerSessionRequest;
import com.hirelens.fixer.dto.UpdateSuggestionRequest;
import com.hirelens.fixer.model.FixerSessionStatus;
import com.hirelens.fixer.model.FixerSuggestion;
import com.hirelens.fixer.model.ResumeFixerSession;
import com.hirelens.fixer.repository.ResumeFixerSessionRepository;
import com.hirelens.fixer.service.FixerSessionMutationStore;
import com.hirelens.resume.model.Resume;
import com.hirelens.resume.repository.ResumeRepository;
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
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("local")
class ResumeFixerControllerIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @MockitoBean
    private AnalysisRepository analysisRepository;

    @MockitoBean
    private ResumeRepository resumeRepository;

    @MockitoBean
    private ResumeFixerSessionRepository sessionRepository;

    @MockitoBean
    private FixerSessionMutationStore mutationStore;

    @MockitoBean
    private AiGateway aiGateway;

    @Test
    void fullFixerLifecycleGenerateApproveEditPreviewAndExportPdfAndDocxWithCorsHeader() throws Exception {
        String analysisId = new ObjectId().toHexString();
        String resumeId = new ObjectId().toHexString();
        String sessionId = new ObjectId().toHexString();

        Resume resume = new Resume(
                "local-default-user",
                "candidate_cv.pdf",
                "application/pdf",
                "PDF",
                2048L,
                "hash-1",
                "Alex Mercer\nSUMMARY\nJava backend engineer.\nEXPERIENCE\n- Built REST APIs with Java 21.",
                null);
        resume.setId(resumeId);

        Analysis analysis = new Analysis();
        analysis.setId(analysisId);
        analysis.setOwnerId("local-default-user");
        analysis.setResumeId(resumeId);
        analysis.setJobTitle("Senior Java Backend Engineer");
        analysis.setJobDescription("Hiring Senior Java 21 Spring Boot Backend Engineer.");
        analysis.setAnalysisStatus(AnalysisStatus.COMPLETED);

        when(analysisRepository.findByIdAndOwnerId(analysisId, "local-default-user"))
                .thenReturn(Optional.of(analysis));
        when(resumeRepository.findByIdAndOwnerId(resumeId, "local-default-user"))
                .thenReturn(Optional.of(resume));

        AiExecutionMetadata meta = new AiExecutionMetadata(
                "google-gemini", "gemini-3.1-flash-lite", "v1", 700L, 350, 180, 530, 1, "SUCCESS");
        ResumeFixerPlan plan = new ResumeFixerPlan(
                "Clarified summary and experience bullet.",
                List.of(new GeneratedSuggestion(
                        "EXPERIENCE",
                        "- Built REST APIs with Java 21.",
                        "- Architected scalable REST APIs using Java 21.",
                        "Stronger action verb",
                        "Java 21 REST APIs",
                        "Built REST APIs with Java 21.",
                        FixerChangeType.EXPERIENCE_BULLET_REWRITE,
                        90,
                        true,
                        false)),
                List.of());
        when(aiGateway.executeStructured(any(AiRequest.class), eq(ResumeFixerPlan.class)))
                .thenReturn(new AiResponse<>(plan, meta));

        AtomicReference<ResumeFixerSession> savedRef = new AtomicReference<>();
        when(sessionRepository.save(any(ResumeFixerSession.class))).thenAnswer(inv -> {
            ResumeFixerSession s = inv.getArgument(0);
            if (s.getId() == null) {
                s.setId(sessionId);
            }
            savedRef.set(s);
            return s;
        });
        when(sessionRepository.findByIdAndOwnerId(sessionId, "local-default-user"))
                .thenAnswer(inv -> Optional.ofNullable(savedRef.get()));
        when(mutationStore.editSuggestion(anyString(), anyString(), anyString(), anyString(), anyBoolean(), anyList(), any()))
                .thenAnswer(inv -> {
                    ResumeFixerSession s = savedRef.get();
                    String sugId = inv.getArgument(2);
                    String updatedText = inv.getArgument(3);
                    boolean approve = inv.getArgument(4);
                    Instant now = inv.getArgument(6);
                    s.getSuggestions().stream()
                            .filter(item -> item.getId().equals(sugId))
                            .findFirst().orElseThrow()
                            .editText(updatedText, approve, now);
                    s.setRevisionNumber(s.getRevisionNumber() + 1);
                    return Optional.of(s);
                });

        // 1. Generate session
        mockMvc.perform(post("/api/v1/fixer/sessions")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateFixerSessionRequest(analysisId))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(sessionId))
                .andExpect(jsonPath("$.sessionStatus").value("ACTIVE"))
                .andExpect(jsonPath("$.progress.total").value(1))
                .andExpect(jsonPath("$.progress.pending").value(1));

        // 2. Manual edit & approve
        mockMvc.perform(patch("/api/v1/fixer/sessions/" + sessionId + "/suggestions/sug-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new UpdateSuggestionRequest("- Delivered reliable REST APIs with Java 21.", true))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.suggestions[0].status").value("APPROVED"))
                .andExpect(jsonPath("$.suggestions[0].manuallyEdited").value(true))
                .andExpect(jsonPath("$.revisionNumber").value(2));

        // 3. Preview
        mockMvc.perform(get("/api/v1/fixer/sessions/" + sessionId + "/preview"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.appliedSuggestionCount").value(1))
                .andExpect(jsonPath("$.originalResumeUnchanged").value(true));

        // 4. Export PDF in explicit ATS_FRIENDLY_TEMPLATE mode (mocked resume has no original binary; verify CORS exposes Content-Disposition)
        MvcResult pdfRes = mockMvc.perform(get("/api/v1/fixer/sessions/" + sessionId + "/export/pdf")
                        .param("mode", "ATS_FRIENDLY_TEMPLATE")
                        .header("Origin", "http://localhost:5173"))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.APPLICATION_PDF))
                .andExpect(header().string("Content-Disposition", containsString("candidate_cv_ats_template.pdf")))
                .andExpect(header().string("Access-Control-Expose-Headers", containsString("Content-Disposition")))
                .andReturn();
        assertThat(new String(pdfRes.getResponse().getContentAsByteArray(), 0, 5, StandardCharsets.US_ASCII))
                .isEqualTo("%PDF-");

        // 5. Export DOCX in explicit ATS_FRIENDLY_TEMPLATE mode
        MvcResult docxRes = mockMvc.perform(get("/api/v1/fixer/sessions/" + sessionId + "/export/docx")
                        .param("mode", "ATS_FRIENDLY_TEMPLATE")
                        .header("Origin", "http://localhost:5173"))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Disposition", containsString("candidate_cv_ats_template.docx")))
                .andExpect(header().string("Access-Control-Expose-Headers", containsString("Content-Disposition")))
                .andReturn();
        byte[] docxBytes = docxRes.getResponse().getContentAsByteArray();
        assertThat(docxBytes[0]).isEqualTo((byte) 'P');
        assertThat(docxBytes[1]).isEqualTo((byte) 'K');
    }

    @Test
    void returns409ConflictOnInvalidatedSessionForApproveRejectEditPreviewAndExports() throws Exception {
        String sessionId = new ObjectId().toHexString();
        ResumeFixerSession invalidated = new ResumeFixerSession();
        invalidated.setId(sessionId);
        invalidated.setOwnerId("local-default-user");
        invalidated.setSessionStatus(FixerSessionStatus.INVALIDATED);
        invalidated.setResumeDeleted(true);
        invalidated.setInvalidatedAt(Instant.now());
        invalidated.setInvalidationReason("Source resume was deleted.");
        FixerSuggestion scrubbed = new FixerSuggestion();
        scrubbed.setId("sug-1");
        invalidated.setSuggestions(List.of(scrubbed));

        when(sessionRepository.findByIdAndOwnerId(sessionId, "local-default-user"))
                .thenReturn(Optional.of(invalidated));

        mockMvc.perform(get("/api/v1/fixer/sessions/" + sessionId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sessionStatus").value("INVALIDATED"))
                .andExpect(jsonPath("$.resumeDeleted").value(true));

        mockMvc.perform(post("/api/v1/fixer/sessions/" + sessionId + "/suggestions/sug-1/approve"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("CONFLICT"));

        mockMvc.perform(post("/api/v1/fixer/sessions/" + sessionId + "/suggestions/sug-1/reject"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("CONFLICT"));

        mockMvc.perform(patch("/api/v1/fixer/sessions/" + sessionId + "/suggestions/sug-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new UpdateSuggestionRequest("Updated", true))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("CONFLICT"));

        mockMvc.perform(get("/api/v1/fixer/sessions/" + sessionId + "/preview"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("CONFLICT"));

        mockMvc.perform(get("/api/v1/fixer/sessions/" + sessionId + "/export/pdf"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("CONFLICT"));

        mockMvc.perform(get("/api/v1/fixer/sessions/" + sessionId + "/export/docx"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("CONFLICT"));
    }

    @Test
    void mapsGeminiTimeoutAndRateLimitErrorsToRfc7807Responses() throws Exception {
        String analysisId = new ObjectId().toHexString();
        String resumeId = new ObjectId().toHexString();

        Resume resume = new Resume(
                "local-default-user", "cv.pdf", "application/pdf", "PDF", 1024L, "h",
                "Alex Mercer\nEXPERIENCE\n- Java 21 Spring Boot APIs.", null);
        resume.setId(resumeId);

        Analysis analysis = new Analysis();
        analysis.setId(analysisId);
        analysis.setOwnerId("local-default-user");
        analysis.setResumeId(resumeId);
        analysis.setJobDescription("Java 21 Spring Boot backend role.");
        analysis.setAnalysisStatus(AnalysisStatus.COMPLETED);

        when(analysisRepository.findByIdAndOwnerId(analysisId, "local-default-user"))
                .thenReturn(Optional.of(analysis));
        when(resumeRepository.findByIdAndOwnerId(resumeId, "local-default-user"))
                .thenReturn(Optional.of(resume));

        // Timeout -> 504 AI_TIMEOUT
        when(aiGateway.executeStructured(any(AiRequest.class), eq(ResumeFixerPlan.class)))
                .thenThrow(new AiException(AiFailureReason.TIMEOUT, "Gemini request timed out", true));

        mockMvc.perform(post("/api/v1/fixer/sessions")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateFixerSessionRequest(analysisId))))
                .andExpect(status().isGatewayTimeout())
                .andExpect(jsonPath("$.errorCode").value("AI_TIMEOUT"));

        // Rate limited -> 429 AI_RATE_LIMITED
        when(aiGateway.executeStructured(any(AiRequest.class), eq(ResumeFixerPlan.class)))
                .thenThrow(new AiException(AiFailureReason.RATE_LIMITED, "Quota reached", true));

        mockMvc.perform(post("/api/v1/fixer/sessions")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateFixerSessionRequest(analysisId))))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.errorCode").value("AI_RATE_LIMITED"));
    }

    @Test
    void returnsNotFoundForMissingOrCrossOwnerSessionAndBadRequestForInvalidId() throws Exception {
        String otherOwnersSessionId = new ObjectId().toHexString();
        when(sessionRepository.findByIdAndOwnerId(otherOwnersSessionId, "local-default-user"))
                .thenReturn(Optional.empty());

        mockMvc.perform(get("/api/v1/fixer/sessions/" + otherOwnersSessionId))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode").value("RESOURCE_NOT_FOUND"));

        mockMvc.perform(get("/api/v1/fixer/sessions/not-a-valid-object-id"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("INVALID_IDENTIFIER"));
    }
}
