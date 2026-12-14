package com.hirelens.analysis;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.hirelens.agent.core.FitVerdict;
import com.hirelens.agent.core.ResumeEvidenceItem;
import com.hirelens.agent.reviewer.AtsGatekeeperReport;
import com.hirelens.agent.reviewer.AtsGatekeeperReport.AlignmentLevel;
import com.hirelens.agent.reviewer.AtsGatekeeperReport.ConfidenceLevel;
import com.hirelens.agent.reviewer.AtsGatekeeperReport.EducationAlignment;
import com.hirelens.agent.reviewer.AtsGatekeeperReport.ExperienceAlignment;
import com.hirelens.agent.reviewer.AtsGatekeeperReport.KeywordAnalysis;
import com.hirelens.agent.reviewer.AtsGatekeeperReport.MatchStatus;
import com.hirelens.agent.reviewer.AtsGatekeeperReport.OverallAssessment;
import com.hirelens.agent.reviewer.AtsGatekeeperReport.RequirementType;
import com.hirelens.agent.reviewer.AtsGatekeeperReport.ScreeningRisk;
import com.hirelens.agent.reviewer.AtsGatekeeperReport.SkillFinding;
import com.hirelens.agent.reviewer.CeoReport;
import com.hirelens.agent.reviewer.CompetitiveBenchmarkReport;
import com.hirelens.agent.reviewer.HiringManagerReport;
import com.hirelens.agent.reviewer.HrReport;
import com.hirelens.agent.reviewer.RecruiterReport;
import com.hirelens.agent.reviewer.RecruiterReport.ScreeningSuitability;
import com.hirelens.agent.reviewer.TechnicalLeadReport;
import com.hirelens.ai.AiException;
import com.hirelens.ai.AiException.AiFailureReason;
import com.hirelens.ai.AiExecutionMetadata;
import com.hirelens.ai.AiGateway;
import com.hirelens.ai.AiRequest;
import com.hirelens.ai.AiResponse;
import com.hirelens.analysis.dto.CreateMultiAgentAnalysisRequest;
import com.hirelens.analysis.repository.AnalysisRepository;
import com.hirelens.resume.TestDocumentFixtures;
import com.hirelens.resume.repository.ResumeRepository;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("local")
@TestPropertySource(properties = "hirelens.owner.default-local-id=hirelens-phase5-atlas-test-owner")
@EnabledIfEnvironmentVariable(named = "MONGODB_URI", matches = ".+")
class MultiAgentMongoIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private ResumeRepository resumeRepository;

    @Autowired
    private AnalysisRepository analysisRepository;

    @MockitoBean
    private AiGateway aiGateway;

    @Test
    void executesSevenAgentsInParallelPersistsToAtlasAndServesPollingSseAndPerAgentEndpoints() throws Exception {
        String resumeId = null;
        String analysisId = null;
        try {
            stubAllSevenAgents();

            MockMultipartFile pdf = new MockMultipartFile(
                    "file", "phase5_atlas.pdf", "application/pdf", TestDocumentFixtures.createSampleResumePdf());
            MvcResult uploadResult = mockMvc.perform(multipart("/api/v1/resumes").file(pdf))
                    .andExpect(status().isCreated())
                    .andReturn();
            resumeId = objectMapper.readTree(uploadResult.getResponse().getContentAsString()).get("id").asText();

            CreateMultiAgentAnalysisRequest req = new CreateMultiAgentAnalysisRequest(
                    resumeId,
                    "Senior Java Backend Engineer",
                    "Seeking a Senior Backend Engineer experienced with Java 21, Spring Boot 3, MongoDB Atlas, and REST APIs.",
                    "SENIOR");

            MvcResult createRes = mockMvc.perform(post("/api/v1/analyses/multi-agent")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(req)))
                    .andExpect(status().isAccepted())
                    .andExpect(jsonPath("$.executionMode").value("MULTI_AGENT"))
                    .andExpect(jsonPath("$.streamUrl").exists())
                    .andExpect(jsonPath("$.statusUrl").exists())
                    .andReturn();

            analysisId = objectMapper.readTree(createRes.getResponse().getContentAsString()).get("id").asText();

            // Poll /status until terminal state reached (tests real polling fallback!)
            JsonNode statusNode = null;
            for (int i = 0; i < 40; i++) {
                MvcResult st = mockMvc.perform(get("/api/v1/analyses/" + analysisId + "/status"))
                        .andExpect(status().isOk())
                        .andReturn();
                statusNode = objectMapper.readTree(st.getResponse().getContentAsString());
                if (statusNode.get("terminal").asBoolean()) {
                    break;
                }
                Thread.sleep(100);
            }

            assertThat(statusNode).isNotNull();
            assertThat(statusNode.get("terminal").asBoolean()).isTrue();
            assertThat(statusNode.get("analysisStatus").asText()).isEqualTo("COMPLETED");
            assertThat(statusNode.get("weightedScore").asInt()).isBetween(80, 95);

            // Verify full persisted report on GET /api/v1/analyses/{id}
            mockMvc.perform(get("/api/v1/analyses/" + analysisId))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.finalHiringReport.quorumMet").value(true))
                    .andExpect(jsonPath("$.finalHiringReport.succeededAgentCount").value(7))
                    .andExpect(jsonPath("$.finalHiringReport.provisional").value(false))
                    .andExpect(jsonPath("$.agentReports.TECHNICAL_LEAD.overallFitScore").value(88));

            // Verify per-agent endpoint
            mockMvc.perform(get("/api/v1/analyses/" + analysisId + "/agents/TECHNICAL_LEAD"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.agentType").value("TECHNICAL_LEAD"))
                    .andExpect(jsonPath("$.execution.status").value("COMPLETED"))
                    .andExpect(jsonPath("$.report.technicalDepthScore").value(87));

            // Verify SSE stream replay with Last-Event-ID
            MvcResult sseRes = mockMvc.perform(get("/api/v1/analyses/" + analysisId + "/stream")
                            .header("Last-Event-ID", analysisId + ":1"))
                    .andExpect(status().isOk())
                    .andReturn();
            String ssePayload = sseRes.getResponse().getContentAsString();
            assertThat(ssePayload).contains("ANALYSIS_COMPLETED");
        } finally {
            if (analysisId != null) {
                analysisRepository.deleteById(analysisId);
            }
            if (resumeId != null) {
                resumeRepository.deleteByIdAndOwnerId(resumeId, "hirelens-phase5-atlas-test-owner");
            }
        }
    }

    @Test
    void marksAnalysisProvisionalAndRenormalizesWeightsOnAtlasWhenCriticalAgentFails() throws Exception {
        String resumeId = null;
        String analysisId = null;
        try {
            stubAllSevenAgents();
            when(aiGateway.executeStructured(any(AiRequest.class), eq(TechnicalLeadReport.class)))
                    .thenThrow(new AiException(
                            AiFailureReason.PROVIDER_ERROR, "Simulated Technical Lead 503 failure", false));

            MockMultipartFile pdf = new MockMultipartFile(
                    "file", "phase5_provisional.pdf", "application/pdf", TestDocumentFixtures.createSampleResumePdf());
            MvcResult uploadResult = mockMvc.perform(multipart("/api/v1/resumes").file(pdf))
                    .andExpect(status().isCreated())
                    .andReturn();
            resumeId = objectMapper.readTree(uploadResult.getResponse().getContentAsString()).get("id").asText();

            CreateMultiAgentAnalysisRequest req = new CreateMultiAgentAnalysisRequest(
                    resumeId,
                    "Senior Java Backend Engineer",
                    "Seeking a Senior Backend Engineer experienced with Java 21, Spring Boot 3, MongoDB Atlas, and REST APIs.",
                    "SENIOR");

            MvcResult createRes = mockMvc.perform(post("/api/v1/analyses/multi-agent")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(req)))
                    .andExpect(status().isAccepted())
                    .andReturn();
            analysisId = objectMapper.readTree(createRes.getResponse().getContentAsString()).get("id").asText();

            JsonNode statusNode = pollUntilTerminal(analysisId);
            assertThat(statusNode.get("analysisStatus").asText()).isEqualTo("PROVISIONAL");
            assertThat(statusNode.get("provisional").asBoolean()).isTrue();
            assertThat(statusNode.get("weightedScore").asInt()).isBetween(80, 92);

            mockMvc.perform(get("/api/v1/analyses/" + analysisId))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.analysisStatus").value("PROVISIONAL"))
                    .andExpect(jsonPath("$.agentExecutions.TECHNICAL_LEAD.status").value("FAILED"))
                    .andExpect(jsonPath("$.agentExecutions.TECHNICAL_LEAD.score").doesNotExist())
                    .andExpect(jsonPath("$.agentExecutions.TECHNICAL_LEAD.errorCode").value("PROVIDER_ERROR"))
                    .andExpect(jsonPath("$.finalHiringReport.quorumMet").value(true))
                    .andExpect(jsonPath("$.finalHiringReport.provisional").value(true))
                    .andExpect(jsonPath("$.finalHiringReport.succeededAgentCount").value(6))
                    .andExpect(jsonPath("$.finalHiringReport.failedAgentCount").value(1))
                    .andExpect(jsonPath("$.finalHiringReport.missingCriticalAgents[0]").value("TECHNICAL_LEAD"))
                    .andExpect(jsonPath("$.finalHiringReport.scoringBreakdown.weightsRenormalized").value(true))
                    .andExpect(jsonPath("$.finalHiringReport.scoringBreakdown.effectiveWeightsUsed.TECHNICAL_LEAD")
                            .doesNotExist());

            MvcResult sseRes = mockMvc.perform(get("/api/v1/analyses/" + analysisId + "/stream")
                            .header("Last-Event-ID", analysisId + ":1"))
                    .andExpect(status().isOk())
                    .andReturn();
            assertThat(sseRes.getResponse().getContentAsString()).contains("AGENT_FAILED", "ANALYSIS_PROVISIONAL");
        } finally {
            if (analysisId != null) {
                analysisRepository.deleteById(analysisId);
            }
            if (resumeId != null) {
                resumeRepository.deleteByIdAndOwnerId(resumeId, "hirelens-phase5-atlas-test-owner");
            }
        }
    }

    @Test
    void marksAnalysisFailedOnAtlasWhenQuorumIsNotMet() throws Exception {
        String resumeId = null;
        String analysisId = null;
        try {
            stubAllSevenAgents();
            when(aiGateway.executeStructured(any(AiRequest.class), eq(CeoReport.class)))
                    .thenThrow(new AiException(AiFailureReason.RATE_LIMITED, "Simulated 429", false));
            when(aiGateway.executeStructured(any(AiRequest.class), eq(HrReport.class)))
                    .thenThrow(new AiException(AiFailureReason.PROVIDER_ERROR, "Simulated 503", false));
            when(aiGateway.executeStructured(any(AiRequest.class), eq(CompetitiveBenchmarkReport.class)))
                    .thenThrow(new AiException(AiFailureReason.MALFORMED_OUTPUT, "Simulated invalid JSON", false));

            MockMultipartFile pdf = new MockMultipartFile(
                    "file", "phase5_quorum_fail.pdf", "application/pdf", TestDocumentFixtures.createSampleResumePdf());
            MvcResult uploadResult = mockMvc.perform(multipart("/api/v1/resumes").file(pdf))
                    .andExpect(status().isCreated())
                    .andReturn();
            resumeId = objectMapper.readTree(uploadResult.getResponse().getContentAsString()).get("id").asText();

            CreateMultiAgentAnalysisRequest req = new CreateMultiAgentAnalysisRequest(
                    resumeId,
                    "Senior Java Backend Engineer",
                    "Seeking a Senior Backend Engineer experienced with Java 21, Spring Boot 3, MongoDB Atlas, and REST APIs.",
                    "SENIOR");

            MvcResult createRes = mockMvc.perform(post("/api/v1/analyses/multi-agent")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(req)))
                    .andExpect(status().isAccepted())
                    .andReturn();
            analysisId = objectMapper.readTree(createRes.getResponse().getContentAsString()).get("id").asText();

            JsonNode statusNode = pollUntilTerminal(analysisId);
            assertThat(statusNode.get("analysisStatus").asText()).isEqualTo("FAILED");
            assertThat(statusNode.get("terminal").asBoolean()).isTrue();

            mockMvc.perform(get("/api/v1/analyses/" + analysisId))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.analysisStatus").value("FAILED"))
                    .andExpect(jsonPath("$.finalHiringReport.quorumMet").value(false))
                    .andExpect(jsonPath("$.finalHiringReport.weightedScore").doesNotExist())
                    .andExpect(jsonPath("$.finalHiringReport.succeededAgentCount").value(4))
                    .andExpect(jsonPath("$.finalHiringReport.failedAgentCount").value(3));

            MvcResult sseRes = mockMvc.perform(get("/api/v1/analyses/" + analysisId + "/stream")
                            .header("Last-Event-ID", analysisId + ":1"))
                    .andExpect(status().isOk())
                    .andReturn();
            assertThat(sseRes.getResponse().getContentAsString()).contains("AGENT_FAILED", "ANALYSIS_FAILED");
        } finally {
            if (analysisId != null) {
                analysisRepository.deleteById(analysisId);
            }
            if (resumeId != null) {
                resumeRepository.deleteByIdAndOwnerId(resumeId, "hirelens-phase5-atlas-test-owner");
            }
        }
    }

    private JsonNode pollUntilTerminal(String analysisId) throws Exception {
        JsonNode statusNode = null;
        for (int i = 0; i < 60; i++) {
            MvcResult st = mockMvc.perform(get("/api/v1/analyses/" + analysisId + "/status"))
                    .andExpect(status().isOk())
                    .andReturn();
            statusNode = objectMapper.readTree(st.getResponse().getContentAsString());
            if (statusNode.get("terminal").asBoolean()) {
                return statusNode;
            }
            Thread.sleep(100);
        }
        assertThat(statusNode).isNotNull();
        assertThat(statusNode.get("terminal").asBoolean()).isTrue();
        return statusNode;
    }

    private void stubAllSevenAgents() {
        AiExecutionMetadata meta = new AiExecutionMetadata(
                "google-gemini", "gemini-3.1-flash-lite", "v1", 80L, 200, 120, 320, 1, "SUCCESS");
        ResumeEvidenceItem ev = new ResumeEvidenceItem(
                "Java 21 & Spring Boot",
                "Designed distributed REST APIs using Java 21, Spring Boot, and MongoDB",
                "EXPERIENCE");

        when(aiGateway.executeStructured(any(AiRequest.class), eq(AtsGatekeeperReport.class)))
                .thenReturn(new AiResponse<>(new AtsGatekeeperReport(
                        new OverallAssessment(86, AtsGatekeeperReport.FitVerdict.STRONG_FIT, ScreeningRisk.LOW, "Strong ATS"),
                        List.of(new SkillFinding("Java 21", RequirementType.REQUIRED, MatchStatus.MATCHED,
                                ev.resumeExcerpt(), "Found", ConfidenceLevel.HIGH)),
                        List.of(), List.of(),
                        new ExperienceAlignment(AlignmentLevel.STRONG, "Good", "Good", List.of(), List.of(), List.of()),
                        new EducationAlignment(AlignmentLevel.STRONG, "CS", "CS", "Match", ""),
                        new KeywordAnalysis(85, List.of("Java 21"), List.of(), "Good"),
                        List.of("Strong Java"), List.of(), List.of("Keep metrics"), List.of()), meta));

        when(aiGateway.executeStructured(any(AiRequest.class), eq(RecruiterReport.class)))
                .thenReturn(new AiResponse<>(new RecruiterReport(
                        84, FitVerdict.STRONG_MATCH, 86, ScreeningSuitability.ADVANCE,
                        "Readable", "Aligned", "Relevant", "Strong",
                        List.of("Scannable"), List.of(), List.of(ev), List.of(), List.of(), 85, "Good"), meta));

        when(aiGateway.executeStructured(any(AiRequest.class), eq(HiringManagerReport.class)))
                .thenReturn(new AiResponse<>(new HiringManagerReport(
                        86, FitVerdict.STRONG_MATCH, "Fits", "Ownership", "Delivered", "Impact",
                        List.of("Scale"), List.of("Ownership"), List.of(), List.of(ev), List.of(), List.of(), 86, "Good"), meta));

        when(aiGateway.executeStructured(any(AiRequest.class), eq(TechnicalLeadReport.class)))
                .thenReturn(new AiResponse<>(new TechnicalLeadReport(
                        88, FitVerdict.STRONG_MATCH, 87, "Solid architecture", "Strong tests",
                        List.of(), List.of(), List.of("Solid architecture"), List.of(), List.of(ev),
                        List.of(), List.of(), 88, "Strong depth"), meta));

        when(aiGateway.executeStructured(any(AiRequest.class), eq(CompetitiveBenchmarkReport.class)))
                .thenReturn(new AiResponse<>(new CompetitiveBenchmarkReport(
                        81, FitVerdict.STRONG_MATCH, List.of("Java 21"), "Strong standing",
                        List.of("Java 21"), List.of(), List.of("Assumption: JD baseline"), "Qualitative disclaimer",
                        List.of("Competitive"), List.of(), List.of(ev), List.of(), List.of(), 80, "Good"), meta));

        when(aiGateway.executeStructured(any(AiRequest.class), eq(CeoReport.class)))
                .thenReturn(new AiResponse<>(new CeoReport(
                        82, FitVerdict.STRONG_MATCH, "Strategic", "Impact", "Ownership", "Aligned",
                        List.of("Ownership"), List.of("Impact"), List.of(), List.of(ev), List.of(), List.of(), 81, "Good"), meta));

        when(aiGateway.executeStructured(any(AiRequest.class), eq(HrReport.class)))
                .thenReturn(new AiResponse<>(new HrReport(
                        85, FitVerdict.STRONG_MATCH, "Professional", "Clear", "Consistent", "Suitable",
                        List.of(), List.of("Clear writing"), List.of(), List.of(ev), List.of(), List.of(), 84, "Good"), meta));
    }
}
