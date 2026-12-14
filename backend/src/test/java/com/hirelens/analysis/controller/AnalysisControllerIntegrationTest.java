package com.hirelens.analysis.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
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
import com.hirelens.ai.AiException;
import com.hirelens.ai.AiException.AiFailureReason;
import com.hirelens.ai.AiExecutionMetadata;
import com.hirelens.ai.AiGateway;
import com.hirelens.ai.AiRequest;
import com.hirelens.ai.AiResponse;
import com.hirelens.analysis.dto.CreateAnalysisRequest;
import com.hirelens.analysis.model.Analysis;
import com.hirelens.analysis.repository.AnalysisRepository;
import com.hirelens.resume.model.Resume;
import com.hirelens.resume.repository.ResumeRepository;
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

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("local")
class AnalysisControllerIntegrationTest {

    private static final String SAMPLE_JD =
            "We are hiring a Senior Backend Software Engineer to build Java 21, Spring Boot 3, and MongoDB APIs "
                    + "with strong testing rigor and cloud container orchestration experience.";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @MockitoBean
    private ResumeRepository resumeRepository;

    @MockitoBean
    private AnalysisRepository analysisRepository;

    @MockitoBean
    private AiGateway aiGateway;

    @Test
    void createAndRetrieveAnalysisSucceeds() throws Exception {
        String resumeId = new ObjectId().toHexString();
        String analysisId = new ObjectId().toHexString();
        Resume resume = createFixtureResume(resumeId);

        when(resumeRepository.findByIdAndOwnerId(resumeId, "local-default-user"))
                .thenReturn(Optional.of(resume));

        AtsGatekeeperReport report = createGroundedReport();
        AiExecutionMetadata meta = new AiExecutionMetadata(
                "google-gemini", "gemini-2.5-flash", "v1", 650L, 410, 290, 700, 1, "SUCCESS");
        when(aiGateway.executeStructured(any(AiRequest.class), eq(AtsGatekeeperReport.class)))
                .thenReturn(new AiResponse<>(report, meta));

        AtomicReference<Analysis> savedRef = new AtomicReference<>();
        when(analysisRepository.save(any(Analysis.class))).thenAnswer(inv -> {
            Analysis a = inv.getArgument(0);
            a.setId(analysisId);
            savedRef.set(a);
            return a;
        });

        CreateAnalysisRequest payload = new CreateAnalysisRequest(
                resumeId, "Senior Backend Engineer", SAMPLE_JD);

        mockMvc.perform(post("/api/v1/analyses")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(payload)))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", "/api/v1/analyses/" + analysisId))
                .andExpect(jsonPath("$.id").value(analysisId))
                .andExpect(jsonPath("$.analysisStatus").value("COMPLETED"))
                .andExpect(jsonPath("$.atsGatekeeperReport.overallAssessment.alignmentScore").value(84))
                .andExpect(jsonPath("$.atsGatekeeperReport.matchedSkills[0].matchStatus").value("MATCHED"))
                .andExpect(jsonPath("$.modelMetadata.modelName").value("gemini-2.5-flash"));

        when(analysisRepository.findByIdAndOwnerId(analysisId, "local-default-user"))
                .thenReturn(Optional.of(savedRef.get()));

        mockMvc.perform(get("/api/v1/analyses/" + analysisId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(analysisId))
                .andExpect(jsonPath("$.jobTitle").value("Senior Backend Engineer"));
    }

    @Test
    void rejectsMalformedOrUngroundedAiOutputWithoutPersisting() throws Exception {
        String resumeId = new ObjectId().toHexString();
        when(resumeRepository.findByIdAndOwnerId(resumeId, "local-default-user"))
                .thenReturn(Optional.of(createFixtureResume(resumeId)));

        AtsGatekeeperReport ungrounded = new AtsGatekeeperReport(
                new OverallAssessment(90, FitVerdict.STRONG_FIT, ScreeningRisk.LOW, "Summary"),
                List.of(new SkillFinding(
                        "COBOL Mainframe",
                        RequirementType.REQUIRED,
                        MatchStatus.MATCHED,
                        "Led COBOL banking core rewrite at Imaginary Bank",
                        "Fabricated claim.",
                        ConfidenceLevel.HIGH)),
                List.of(),
                List.of(),
                new ExperienceAlignment(AlignmentLevel.STRONG, "Summary", "Resp", List.of(), List.of(), List.of()),
                new EducationAlignment(AlignmentLevel.STRONG, "BS", "BS", "Matches", ""),
                new KeywordAnalysis(80, List.of(), List.of(), "Notes"),
                List.of(),
                List.of(),
                List.of(),
                List.of());

        when(aiGateway.executeStructured(any(AiRequest.class), eq(AtsGatekeeperReport.class)))
                .thenReturn(new AiResponse<>(
                        ungrounded,
                        new AiExecutionMetadata("google-gemini", "gemini-2.5-flash", "v1", 300L, 100, 100, 200, 1, "SUCCESS")));

        CreateAnalysisRequest payload = new CreateAnalysisRequest(resumeId, "Backend Engineer", SAMPLE_JD);

        mockMvc.perform(post("/api/v1/analyses")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(payload)))
                .andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.errorCode").value("AI_MALFORMED_RESPONSE"));

        verify(analysisRepository, never()).save(any(Analysis.class));
    }

    @Test
    void validatesRequestFieldsAndPropagatesRateLimitErrors() throws Exception {
        // Short JD rejected with 400
        CreateAnalysisRequest shortJd = new CreateAnalysisRequest(
                new ObjectId().toHexString(), "Engineer", "Too short");
        mockMvc.perform(post("/api/v1/analyses")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(shortJd)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_FAILED"));

        // Invalid ObjectId rejected with 400
        CreateAnalysisRequest badId = new CreateAnalysisRequest("bad-id", "Engineer", SAMPLE_JD);
        mockMvc.perform(post("/api/v1/analyses")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(badId)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("INVALID_IDENTIFIER"));

        // Rate limited -> 429
        String resumeId = new ObjectId().toHexString();
        when(resumeRepository.findByIdAndOwnerId(resumeId, "local-default-user"))
                .thenReturn(Optional.of(createFixtureResume(resumeId)));
        when(aiGateway.executeStructured(any(AiRequest.class), eq(AtsGatekeeperReport.class)))
                .thenThrow(new AiException(AiFailureReason.RATE_LIMITED, "Rate limit reached", true));

        CreateAnalysisRequest valid = new CreateAnalysisRequest(resumeId, "Engineer", SAMPLE_JD);
        mockMvc.perform(post("/api/v1/analyses")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(valid)))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.errorCode").value("AI_RATE_LIMITED"));
    }

    private Resume createFixtureResume(String id) {
        Resume resume = new Resume(
                "local-default-user",
                "alex_mercer_fixture.pdf",
                "application/pdf",
                "PDF",
                2048L,
                "abc123",
                "Alex Mercer\nDesigned distributed REST APIs using Java 21, Spring Boot, and MongoDB.\nBachelor of Science in Computer Science",
                null);
        resume.setId(id);
        resume.setCreatedAt(Instant.now());
        return resume;
    }

    private AtsGatekeeperReport createGroundedReport() {
        return new AtsGatekeeperReport(
                new OverallAssessment(84, FitVerdict.STRONG_FIT, ScreeningRisk.LOW, "Strong Java backend match."),
                List.of(new SkillFinding(
                        "Java 21 & Spring Boot",
                        RequirementType.REQUIRED,
                        MatchStatus.MATCHED,
                        "Designed distributed REST APIs using Java 21, Spring Boot, and MongoDB",
                        "Direct production API evidence.",
                        ConfidenceLevel.HIGH)),
                List.of(),
                List.of(new SkillFinding(
                        "Kubernetes",
                        RequirementType.PREFERRED,
                        MatchStatus.MISSING,
                        "",
                        "No container orchestration evidence in resume.",
                        ConfidenceLevel.HIGH)),
                new ExperienceAlignment(
                        AlignmentLevel.STRONG,
                        "Solid Java backend experience.",
                        "Aligns closely with API engineering duties.",
                        List.of("REST API design"),
                        List.of("Cloud orchestration"),
                        List.of("Designed distributed REST APIs using Java 21, Spring Boot, and MongoDB")),
                new EducationAlignment(
                        AlignmentLevel.STRONG,
                        "CS degree preferred",
                        "Bachelor of Science in Computer Science",
                        "Meets education expectations.",
                        "Bachelor of Science in Computer Science"),
                new KeywordAnalysis(80, List.of("Java 21", "Spring Boot", "MongoDB"), List.of("Kubernetes"), "Good contextual alignment."),
                List.of("Direct Spring Boot and MongoDB background."),
                List.of("Missing container orchestration signal."),
                List.of("Highlight deployment workflow if applicable."),
                List.of(new EvidenceReference(
                        "Backend API delivery",
                        "Designed distributed REST APIs using Java 21, Spring Boot, and MongoDB",
                        "Work Experience")));
    }
}
