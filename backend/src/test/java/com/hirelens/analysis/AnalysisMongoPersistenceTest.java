package com.hirelens.analysis;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hirelens.agent.reviewer.AtsGatekeeperReport;
import com.hirelens.agent.reviewer.AtsGatekeeperReport.AlignmentLevel;
import com.hirelens.agent.reviewer.AtsGatekeeperReport.ConfidenceLevel;
import com.hirelens.agent.reviewer.AtsGatekeeperReport.EducationAlignment;
import com.hirelens.agent.reviewer.AtsGatekeeperReport.EvidenceReference;
import com.hirelens.agent.reviewer.AtsGatekeeperReport.ExperienceAlignment;
import com.hirelens.agent.reviewer.AtsGatekeeperReport.FitVerdict;
import com.hirelens.agent.reviewer.AtsGatekeeperReport.KeywordAnalysis;
import com.hirelens.agent.reviewer.AtsGatekeeperReport.MatchStatus;
import com.hirelens.agent.reviewer.AtsGatekeeperReport.OverallAssessment;
import com.hirelens.agent.reviewer.AtsGatekeeperReport.RequirementType;
import com.hirelens.agent.reviewer.AtsGatekeeperReport.ScreeningRisk;
import com.hirelens.agent.reviewer.AtsGatekeeperReport.SkillFinding;
import com.hirelens.ai.AiExecutionMetadata;
import com.hirelens.ai.AiGateway;
import com.hirelens.ai.AiRequest;
import com.hirelens.ai.AiResponse;
import com.hirelens.analysis.dto.CreateAnalysisRequest;
import com.hirelens.analysis.model.Analysis;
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
@TestPropertySource(properties = "hirelens.owner.default-local-id=hirelens-phase3-atlas-test-owner")
@EnabledIfEnvironmentVariable(named = "MONGODB_URI", matches = ".+")
class AnalysisMongoPersistenceTest {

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
    void persistsAnalysisAndPreservesReportIntegrityWhenReferencedResumeIsDeleted() throws Exception {
        String resumeId = null;
        String analysisId = null;
        try {
            // 1. Upload real synthetic PDF resume to MongoDB Atlas
            MockMultipartFile pdf = new MockMultipartFile(
                    "file", "phase3_atlas.pdf", "application/pdf", TestDocumentFixtures.createSampleResumePdf());
            MvcResult uploadResult = mockMvc.perform(multipart("/api/v1/resumes").file(pdf))
                    .andExpect(status().isCreated())
                    .andReturn();
            resumeId = objectMapper.readTree(uploadResult.getResponse().getContentAsString()).get("id").asText();

            // 2. Stub AiGateway with grounded ATS Gatekeeper report
            AtsGatekeeperReport report = new AtsGatekeeperReport(
                    new OverallAssessment(86, FitVerdict.STRONG_FIT, ScreeningRisk.LOW, "Strong alignment with Java backend role."),
                    List.of(new SkillFinding(
                            "Java 21 & Spring Boot",
                            RequirementType.REQUIRED,
                            MatchStatus.MATCHED,
                            "Designed distributed REST APIs using Java 21, Spring Boot, and MongoDB",
                            "Directly verified in senior role.",
                            ConfidenceLevel.HIGH)),
                    List.of(),
                    List.of(),
                    new ExperienceAlignment(
                            AlignmentLevel.STRONG, "Strong experience.", "Matches core duties.",
                            List.of("Distributed REST APIs"), List.of(),
                            List.of("Designed distributed REST APIs using Java 21, Spring Boot, and MongoDB")),
                    new EducationAlignment(
                            AlignmentLevel.STRONG, "B.S. CS", "Bachelor of Science in Computer Science",
                            "Degree verified.", "Bachelor of Science in Computer Science"),
                    new KeywordAnalysis(85, List.of("Java 21", "Spring Boot", "MongoDB"), List.of(), "Contextually strong."),
                    List.of("Clear distributed API background."),
                    List.of(),
                    List.of("Keep metrics prominent."),
                    List.of(new EvidenceReference(
                            "Java 21 APIs",
                            "Designed distributed REST APIs using Java 21, Spring Boot, and MongoDB",
                            "Work Experience")));

            when(aiGateway.executeStructured(any(AiRequest.class), eq(AtsGatekeeperReport.class)))
                    .thenReturn(new AiResponse<>(
                            report,
                            new AiExecutionMetadata("google-gemini", "gemini-2.5-flash", "v1", 510L, 450, 320, 770, 1, "SUCCESS")));

            // 3. Create Analysis and verify persisted in Atlas
            CreateAnalysisRequest req = new CreateAnalysisRequest(
                    resumeId,
                    "Senior Java Backend Engineer",
                    "We seek a Senior Backend Engineer skilled in Java 21, Spring Boot 3, MongoDB Atlas, and REST API design.");
            MvcResult createRes = mockMvc.perform(post("/api/v1/analyses")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(req)))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.analysisStatus").value("COMPLETED"))
                    .andReturn();
            analysisId = objectMapper.readTree(createRes.getResponse().getContentAsString()).get("id").asText();

            assertThat(analysisRepository.findByIdAndOwnerId(analysisId, "hirelens-phase3-atlas-test-owner")).isPresent();

            // 4. Delete the resume with default policy -> analysis stays intact with resumeDeleted=true!
            mockMvc.perform(delete("/api/v1/resumes/" + resumeId))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.deletionMode").value("PRESERVE_ANALYSES"))
                    .andExpect(jsonPath("$.affectedAnalysesCount").value(1));
            resumeId = null;

            mockMvc.perform(get("/api/v1/analyses/" + analysisId))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.resumeDeleted").value(true))
                    .andExpect(jsonPath("$.atsGatekeeperReport.overallAssessment.alignmentScore").value(86));

            Analysis persisted = analysisRepository
                    .findByIdAndOwnerId(analysisId, "hirelens-phase3-atlas-test-owner")
                    .orElseThrow();
            assertThat(persisted.getResumeSnapshot()).containsEntry("originalFileName", "phase3_atlas.pdf");
        } finally {
            if (analysisId != null) {
                analysisRepository.deleteById(analysisId);
            }
            if (resumeId != null) {
                resumeRepository.deleteByIdAndOwnerId(resumeId, "hirelens-phase3-atlas-test-owner");
            }
        }
    }
}
