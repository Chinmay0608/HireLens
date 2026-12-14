package com.hirelens.agent.reviewer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.hirelens.agent.core.AgentPromptBuilder;
import com.hirelens.agent.core.FitVerdict;
import com.hirelens.agent.core.ResumeEvidenceGrounder;
import com.hirelens.agent.core.ResumeEvidenceItem;
import com.hirelens.ai.AiException;
import com.hirelens.ai.AiExecutionMetadata;
import com.hirelens.ai.AiGateway;
import com.hirelens.ai.AiProperties;
import com.hirelens.ai.AiRequest;
import com.hirelens.ai.AiResponse;
import com.hirelens.ai.PromptTemplateService;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class CompetitiveBenchmarkAgentTest {

    private static final String SAMPLE_RESUME = """
            Alex Mercer
            - Designed distributed REST APIs using Java 21, Spring Boot, and MongoDB serving high throughput.
            - Mentored four engineers through code reviews and architecture clinics.
            """;

    private AiGateway aiGateway;
    private CompetitiveBenchmarkOutputValidator validator;
    private CompetitiveBenchmarkAgent agent;

    @BeforeEach
    void setUp() {
        aiGateway = mock(AiGateway.class);
        PromptTemplateService promptService = new PromptTemplateService();
        AgentPromptBuilder promptBuilder = new AgentPromptBuilder(promptService, new AiProperties());
        validator = new CompetitiveBenchmarkOutputValidator(new ResumeEvidenceGrounder());
        agent = new CompetitiveBenchmarkAgent(aiGateway, promptService, promptBuilder, validator);
    }

    @Test
    void evaluatesAgainstRoleExpectationsWithExplicitAssumptions() {
        CompetitiveBenchmarkReport report = validReport(
                "Meets core senior Java backend expectations; lacks preferred cloud orchestration signals.",
                List.of("Assumption: Typical senior Java backend candidates for this JD have 3+ years of Spring Boot and database delivery."));

        when(aiGateway.executeStructured(any(AiRequest.class), eq(CompetitiveBenchmarkReport.class)))
                .thenReturn(new AiResponse<>(
                        report,
                        new AiExecutionMetadata("google-gemini", "gemini-3.1-flash-lite", "v1", 550L, 410, 240, 650, 1, "SUCCESS")));

        AiResponse<CompetitiveBenchmarkReport> response = agent.evaluate(new CompetitiveBenchmarkInput(
                SAMPLE_RESUME, null, "Senior Java Backend Engineer",
                "Need Java 21, Spring Boot 3, MongoDB, and preferably Kubernetes.", "SENIOR"));

        ArgumentCaptor<AiRequest> captor = ArgumentCaptor.forClass(AiRequest.class);
        verify(aiGateway).executeStructured(captor.capture(), eq(CompetitiveBenchmarkReport.class));
        assertThat(captor.getValue().agentName()).isEqualTo("COMPETITIVE_BENCHMARK");
        assertThat(captor.getValue().systemPrompt()).contains("NEVER invent real competitor profiles");
        assertThat(response.data().overallFitScore()).isEqualTo(79);
    }

    @Test
    void rejectsFabricatedApplicantPoolStatsAndMissingAssumptions() {
        // Fabricated percentile/applicant-pool claim
        CompetitiveBenchmarkReport fabricatedStats = validReport(
                "Candidate ranks in the top 5% of applicants compared to typical resumes.",
                List.of("Assumption: role requires Java 21."));
        assertThatThrownBy(() -> validator.validate(fabricatedStats, SAMPLE_RESUME))
                .isInstanceOf(AiException.class)
                .hasMessageContaining("fabricated applicant-pool or market statistics");

        // Missing explicit assumptions
        CompetitiveBenchmarkReport missingAssumptions = validReport(
                "Meets core backend expectations inferred from JD.",
                List.of());
        assertThatThrownBy(() -> validator.validate(missingAssumptions, SAMPLE_RESUME))
                .isInstanceOf(AiException.class)
                .hasMessageContaining("explicitAssumptionsAndEstimates");
    }

    private CompetitiveBenchmarkReport validReport(
            String standingSummary, List<String> assumptions) {
        return new CompetitiveBenchmarkReport(
                79,
                FitVerdict.GOOD_MATCH,
                List.of("Production Java 17/21 and Spring Boot API engineering", "Automated testing and code review ownership"),
                standingSummary,
                List.of("Hands-on Java 21 adoption and mentoring experience"),
                List.of("No Kubernetes or event streaming evidenced"),
                assumptions,
                "Qualitative benchmark based solely on expectations inferred from the job description; no real applicant pool or market statistics are used.",
                List.of("Strong Java 21 and Spring Boot alignment"),
                List.of("Preferred cloud orchestration missing"),
                List.of(new ResumeEvidenceItem(
                        "Java 21 & Spring Boot",
                        "Designed distributed REST APIs using Java 21, Spring Boot, and MongoDB",
                        "EXPERIENCE")),
                List.of("Cloud infrastructure scale benchmarks"),
                List.of("Clarify production deployment experience if verified"),
                78,
                "Solid alignment against inferred role expectations with clear assumptions.");
    }
}
