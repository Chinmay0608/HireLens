package com.hirelens.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.hirelens.agent.fixer.FixerChangeType;
import com.hirelens.agent.fixer.ResumeFixerPlan;
import com.hirelens.agent.fixer.ResumeFixerPlan.GeneratedSuggestion;
import com.hirelens.agent.fixer.ResumeFixerPlan.MissingSkillGuidance;
import com.hirelens.ai.AiExecutionMetadata;
import com.hirelens.ai.AiGateway;
import com.hirelens.ai.AiRequest;
import com.hirelens.ai.AiResponse;
import com.hirelens.analysis.dto.CreateAnalysisRequest;
import com.hirelens.analysis.dto.CreateMultiAgentAnalysisRequest;
import com.hirelens.analysis.model.Analysis;
import com.hirelens.analysis.model.AnalysisStatus;
import com.hirelens.analysis.repository.AnalysisRepository;
import com.hirelens.auth.dto.RegisterRequest;
import com.hirelens.auth.repository.UserRepository;
import com.hirelens.fixer.dto.CreateFixerSessionRequest;
import com.hirelens.fixer.dto.UpdateSuggestionRequest;
import com.hirelens.fixer.repository.ResumeFixerSessionRepository;
import com.hirelens.resume.TestDocumentFixtures;
import com.hirelens.resume.repository.ResumeRepository;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = {
    "hirelens.auth.enabled=true",
    "hirelens.auth.jwt.secret=hirelens-isolation-test-secret-key-32bytes-minimum!",
    "hirelens.auth.jwt.issuer=hirelens-isolation-test",
    "hirelens.auth.jwt.expiration-minutes=60"
})
@EnabledIfEnvironmentVariable(named = "MONGODB_URI", matches = ".+")
class MultiUserIsolationMongoIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private ResumeRepository resumeRepository;

    @Autowired
    private AnalysisRepository analysisRepository;

    @Autowired
    private ResumeFixerSessionRepository fixerSessionRepository;

    @MockitoBean
    private AiGateway aiGateway;

    @Test
    void enforcesStrictOwnershipIsolationAcrossResumesAnalysesFixerExportsAndDeletes() throws Exception {
        String runTag = UUID.randomUUID().toString().substring(0, 8);
        String userAEmail = "isolation-a-" + runTag + "@hirelens-test.local";
        String userBEmail = "isolation-b-" + runTag + "@hirelens-test.local";

        String userAId = null;
        String userBId = null;
        String userAResumeId = null;
        String userAAnalysisId = null;
        String userASessionId = null;

        try {
            // 1. Register User A and User B against real MongoDB Atlas
            MvcResult regA = mockMvc.perform(post("/api/v1/auth/register")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(
                                    new RegisterRequest(userAEmail, "UserAPass!2026", "User A"))))
                    .andExpect(status().isCreated())
                    .andReturn();
            JsonNode regAJson = objectMapper.readTree(regA.getResponse().getContentAsString());
            String tokenA = regAJson.get("accessToken").asText();
            userAId = regAJson.get("user").get("id").asText();

            MvcResult regB = mockMvc.perform(post("/api/v1/auth/register")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(
                                    new RegisterRequest(userBEmail, "UserBPass!2026", "User B"))))
                    .andExpect(status().isCreated())
                    .andReturn();
            JsonNode regBJson = objectMapper.readTree(regB.getResponse().getContentAsString());
            String tokenB = regBJson.get("accessToken").asText();
            userBId = regBJson.get("user").get("id").asText();

            assertThat(userAId).isNotEqualTo(userBId);

            // 2. User A uploads a resume (owner derived from JWT subject, not any request header)
            MockMultipartFile pdfFile = new MockMultipartFile(
                    "file",
                    "user_a_resume.pdf",
                    "application/pdf",
                    TestDocumentFixtures.createSampleResumePdf());
            MvcResult uploadRes = mockMvc.perform(multipart("/api/v1/resumes")
                            .file(pdfFile)
                            .param("seniorityProfile", "SENIOR")
                            .header("Authorization", "Bearer " + tokenA)
                            .header("X-Owner-Id", userBId)) // Spoofed header must be ignored
                    .andExpect(status().isCreated())
                    .andReturn();
            userAResumeId = objectMapper.readTree(uploadRes.getResponse().getContentAsString())
                    .get("id").asText();

            assertThat(resumeRepository.findByIdAndOwnerId(userAResumeId, userAId)).isPresent();
            assertThat(resumeRepository.findByIdAndOwnerId(userAResumeId, userBId)).isEmpty();

            // 3. Persist a completed Analysis owned by User A (for fixer & analysis isolation checks)
            Analysis userAAnalysis = new Analysis();
            userAAnalysis.setOwnerId(userAId);
            userAAnalysis.setResumeId(userAResumeId);
            userAAnalysis.setResumeFileName("user_a_resume.pdf");
            userAAnalysis.setJobTitle("Senior Backend Engineer");
            userAAnalysis.setJobDescription("Looking for Java 21, Spring Boot, MongoDB, and Kubernetes.");
            userAAnalysis.setAnalysisStatus(AnalysisStatus.COMPLETED);
            userAAnalysis.setCreatedAt(Instant.now());
            userAAnalysis.setCompletedAt(Instant.now());
            userAAnalysisId = analysisRepository.save(userAAnalysis).getId();

            // 4. User A creates a Resume Fixer session (mocking AiGateway only)
            ResumeFixerPlan mockPlan = new ResumeFixerPlan(
                    "Grounded rewrite plan for User A.",
                    List.of(new GeneratedSuggestion(
                            "EXPERIENCE",
                            "Designed distributed REST APIs using Java 21, Spring Boot, and MongoDB",
                            "Architected distributed REST APIs with Java 21, Spring Boot, and MongoDB",
                            "Strengthens action verb while staying grounded in resume evidence.",
                            "Java 21 and Spring Boot microservices",
                            "Designed distributed REST APIs using Java 21, Spring Boot, and MongoDB",
                            FixerChangeType.EXPERIENCE_BULLET_REWRITE,
                            91,
                            true,
                            false)),
                    List.of(new MissingSkillGuidance(
                            "Kubernetes",
                            "Preferred container orchestration",
                            "Add only if candidate has production experience.",
                            "Requires candidate confirmation.")));
            when(aiGateway.executeStructured(any(AiRequest.class), eq(ResumeFixerPlan.class)))
                    .thenReturn(new AiResponse<>(
                            mockPlan,
                            new AiExecutionMetadata(
                                    "google-gemini", "gemini-mock", "v1", 40L, 120, 90, 210, 1, "SUCCESS")));

            MvcResult sessionRes = mockMvc.perform(post("/api/v1/fixer/sessions")
                            .header("Authorization", "Bearer " + tokenA)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new CreateFixerSessionRequest(userAAnalysisId))))
                    .andExpect(status().isCreated())
                    .andReturn();
            userASessionId = objectMapper.readTree(sessionRes.getResponse().getContentAsString())
                    .get("id").asText();

            // User A approves sug-1
            mockMvc.perform(post("/api/v1/fixer/sessions/" + userASessionId + "/suggestions/sug-1/approve")
                            .header("Authorization", "Bearer " + tokenA))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.progress.approved").value(1));

            // 5. USER B MUST BE COMPLETELY ISOLATED FROM ALL OF USER A'S RESOURCES
            // Even when sending a spoofed X-Owner-Id header matching User A!

            // 5a. Resumes
            mockMvc.perform(get("/api/v1/resumes")
                            .header("Authorization", "Bearer " + tokenB)
                            .header("X-Owner-Id", userAId))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.totalCount").value(0));

            mockMvc.perform(get("/api/v1/resumes/" + userAResumeId)
                            .header("Authorization", "Bearer " + tokenB)
                            .header("X-Owner-Id", userAId))
                    .andExpect(status().isNotFound());

            mockMvc.perform(delete("/api/v1/resumes/" + userAResumeId)
                            .header("Authorization", "Bearer " + tokenB)
                            .header("X-Owner-Id", userAId))
                    .andExpect(status().isNotFound());

            mockMvc.perform(delete("/api/v1/resumes/" + userAResumeId + "?cascade=true")
                            .header("Authorization", "Bearer " + tokenB)
                            .header("X-Owner-Id", userAId))
                    .andExpect(status().isNotFound());

            // 5b. Analyses (create against User A's resume, list, get, status, stream, agent detail)
            mockMvc.perform(post("/api/v1/analyses")
                            .header("Authorization", "Bearer " + tokenB)
                            .header("X-Owner-Id", userAId)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new CreateAnalysisRequest(
                                    userAResumeId,
                                    "Senior Java Engineer",
                                    "Java 21 Spring Boot MongoDB microservices backend engineering role with REST APIs."))))
                    .andExpect(status().isNotFound());

            mockMvc.perform(post("/api/v1/analyses/multi-agent")
                            .header("Authorization", "Bearer " + tokenB)
                            .header("X-Owner-Id", userAId)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new CreateMultiAgentAnalysisRequest(
                                    userAResumeId,
                                    "Senior Java Engineer",
                                    "Java 21 Spring Boot MongoDB microservices backend engineering role with REST APIs.",
                                    null))))
                    .andExpect(status().isNotFound());

            mockMvc.perform(get("/api/v1/analyses")
                            .header("Authorization", "Bearer " + tokenB)
                            .header("X-Owner-Id", userAId))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.totalCount").value(0));

            mockMvc.perform(get("/api/v1/analyses/" + userAAnalysisId)
                            .header("Authorization", "Bearer " + tokenB)
                            .header("X-Owner-Id", userAId))
                    .andExpect(status().isNotFound());

            mockMvc.perform(get("/api/v1/analyses/" + userAAnalysisId + "/status")
                            .header("Authorization", "Bearer " + tokenB)
                            .header("X-Owner-Id", userAId))
                    .andExpect(status().isNotFound());

            mockMvc.perform(get("/api/v1/analyses/" + userAAnalysisId + "/stream")
                            .header("Authorization", "Bearer " + tokenB)
                            .header("X-Owner-Id", userAId))
                    .andExpect(status().isNotFound());

            mockMvc.perform(get("/api/v1/analyses/" + userAAnalysisId + "/agents/ATS_GATEKEEPER")
                            .header("Authorization", "Bearer " + tokenB)
                            .header("X-Owner-Id", userAId))
                    .andExpect(status().isNotFound());

            // 5c. Resume Fixer sessions, mutations, preview, and exports
            mockMvc.perform(post("/api/v1/fixer/sessions")
                            .header("Authorization", "Bearer " + tokenB)
                            .header("X-Owner-Id", userAId)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new CreateFixerSessionRequest(userAAnalysisId))))
                    .andExpect(status().isNotFound());

            mockMvc.perform(get("/api/v1/fixer/sessions")
                            .header("Authorization", "Bearer " + tokenB)
                            .header("X-Owner-Id", userAId))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.totalCount").value(0));

            mockMvc.perform(get("/api/v1/fixer/sessions/" + userASessionId)
                            .header("Authorization", "Bearer " + tokenB)
                            .header("X-Owner-Id", userAId))
                    .andExpect(status().isNotFound());

            mockMvc.perform(post("/api/v1/fixer/sessions/" + userASessionId + "/suggestions/sug-1/approve")
                            .header("Authorization", "Bearer " + tokenB))
                    .andExpect(status().isNotFound());

            mockMvc.perform(post("/api/v1/fixer/sessions/" + userASessionId + "/suggestions/sug-1/reject")
                            .header("Authorization", "Bearer " + tokenB))
                    .andExpect(status().isNotFound());

            mockMvc.perform(patch("/api/v1/fixer/sessions/" + userASessionId + "/suggestions/sug-1")
                            .header("Authorization", "Bearer " + tokenB)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(
                                    new UpdateSuggestionRequest("Hijacked text", true))))
                    .andExpect(status().isNotFound());

            mockMvc.perform(get("/api/v1/fixer/sessions/" + userASessionId + "/preview")
                            .header("Authorization", "Bearer " + tokenB))
                    .andExpect(status().isNotFound());

            mockMvc.perform(get("/api/v1/fixer/sessions/" + userASessionId + "/export/pdf")
                            .header("Authorization", "Bearer " + tokenB))
                    .andExpect(status().isNotFound());

            mockMvc.perform(get("/api/v1/fixer/sessions/" + userASessionId + "/export/docx")
                            .header("Authorization", "Bearer " + tokenB))
                    .andExpect(status().isNotFound());

            // 6. Verify User A's data is intact and accessible to User A (including exports and delete)
            mockMvc.perform(get("/api/v1/resumes/" + userAResumeId)
                            .header("Authorization", "Bearer " + tokenA))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.id").value(userAResumeId));

            mockMvc.perform(get("/api/v1/fixer/sessions/" + userASessionId + "/preview")
                            .header("Authorization", "Bearer " + tokenA))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.appliedSuggestionCount").value(1));

            MvcResult pdfExport = mockMvc.perform(get("/api/v1/fixer/sessions/" + userASessionId + "/export/pdf")
                            .header("Authorization", "Bearer " + tokenA))
                    .andExpect(status().isOk())
                    .andReturn();
            assertThat(new String(pdfExport.getResponse().getContentAsByteArray(), 0, 5, StandardCharsets.US_ASCII))
                    .isEqualTo("%PDF-");

            MvcResult docxExport = mockMvc.perform(get("/api/v1/fixer/sessions/" + userASessionId + "/export/docx")
                            .param("mode", "ATS_FRIENDLY_TEMPLATE")
                            .header("Authorization", "Bearer " + tokenA))
                    .andExpect(status().isOk())
                    .andReturn();
            assertThat(docxExport.getResponse().getContentAsByteArray()).startsWith((byte) 'P', (byte) 'K');

            // User A deletes their own resume with cascade=true
            mockMvc.perform(delete("/api/v1/resumes/" + userAResumeId + "?cascade=true")
                            .header("Authorization", "Bearer " + tokenA))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.deletedResumeId").value(userAResumeId));
            userAResumeId = null;
            userAAnalysisId = null;
            userASessionId = null;
        } finally {
            if (userASessionId != null) {
                fixerSessionRepository.deleteById(userASessionId);
            }
            if (userAAnalysisId != null) {
                analysisRepository.deleteById(userAAnalysisId);
            }
            if (userAResumeId != null) {
                resumeRepository.deleteById(userAResumeId);
            }
            if (userAId != null) {
                userRepository.deleteById(userAId);
            }
            if (userBId != null) {
                userRepository.deleteById(userBId);
            }
        }
    }
}
