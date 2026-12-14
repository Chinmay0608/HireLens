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

class HiringManagerAgentTest {

    private static final String SAMPLE_RESUME = """
            Alex Mercer
            Senior Software Engineer - Example Systems (2022 - Present)
            - Designed distributed REST APIs using Java 21, Spring Boot, and MongoDB serving high throughput.
            - Reduced document ingestion latency by optimizing parser memory footprint.
            - Mentored four engineers through code reviews and architecture clinics.
            """;

    private AiGateway aiGateway;
    private HiringManagerOutputValidator validator;
    private HiringManagerAgent agent;

    @BeforeEach
    void setUp() {
        aiGateway = mock(AiGateway.class);
        PromptTemplateService promptService = new PromptTemplateService();
        AgentPromptBuilder promptBuilder = new AgentPromptBuilder(promptService, new AiProperties());
        validator = new HiringManagerOutputValidator(new ResumeEvidenceGrounder());
        agent = new HiringManagerAgent(aiGateway, promptService, promptBuilder, validator);
    }

    @Test
    void evaluatesDeliveryAndOwnershipIndependently() {
        HiringManagerReport report = new HiringManagerReport(
                84,
                FitVerdict.STRONG_MATCH,
                "Strong overlap with API architecture and mentoring responsibilities.",
                "Demonstrates ownership of parser optimization and mentoring four engineers.",
                "Track record of delivering backend REST APIs and ingestion optimizations.",
                "Latency reduction and engineering mentorship show clear team impact.",
                List.of("Probe exact latency reduction metrics and trade-offs"),
                List.of("Proven mentorship and performance optimization"),
                List.of("Specific throughput and latency percentages not quantified"),
                List.of(new ResumeEvidenceItem(
                        "Latency optimization",
                        "Reduced document ingestion latency by optimizing parser memory footprint",
                        "EXPERIENCE")),
                List.of("Exact percentage improvement for ingestion latency"),
                List.of("Quantify verified latency improvements where available"),
                83,
                "Strong practical fit for core backend delivery responsibilities.");

        when(aiGateway.executeStructured(any(AiRequest.class), eq(HiringManagerReport.class)))
                .thenReturn(new AiResponse<>(
                        report,
                        new AiExecutionMetadata("google-gemini", "gemini-3.1-flash-lite", "v1", 600L, 420, 250, 670, 1, "SUCCESS")));

        AiResponse<HiringManagerReport> response = agent.evaluate(new HiringManagerInput(
                SAMPLE_RESUME, null, "Senior Backend Engineer",
                "Own Java 21 Spring Boot services, optimize latency, and mentor engineers.", "SENIOR"));

        ArgumentCaptor<AiRequest> captor = ArgumentCaptor.forClass(AiRequest.class);
        verify(aiGateway).executeStructured(captor.capture(), eq(HiringManagerReport.class));
        assertThat(captor.getValue().agentName()).isEqualTo("HIRING_MANAGER");
        assertThat(response.data().verdict()).isEqualTo(FitVerdict.STRONG_MATCH);
    }

    @Test
    void rejectsMissingSummaryInvalidScoreAndUnsupportedClaims() {
        // Missing responsibilityFitSummary
        HiringManagerReport blankSummary = new HiringManagerReport(
                80, FitVerdict.GOOD_MATCH, "   ", "Ownership", "Delivery", "Impact",
                List.of(), List.of("Strong"), List.of(),
                List.of(new ResumeEvidenceItem("Mentor", "Mentored four engineers through code reviews", "EXPERIENCE")),
                List.of(), List.of(), 80, "Explanation");
        assertThatThrownBy(() -> validator.validate(blankSummary, SAMPLE_RESUME))
                .isInstanceOf(AiException.class)
                .hasMessageContaining("responsibilityFitSummary");

        // Unsupported strength (empty evidence)
        HiringManagerReport unsupported = new HiringManagerReport(
                80, FitVerdict.GOOD_MATCH, "Fits well", "Ownership", "Delivery", "Impact",
                List.of(), List.of("Strong delivery"), List.of(), List.of(),
                List.of(), List.of(), 80, "Explanation");
        assertThatThrownBy(() -> validator.validate(unsupported, SAMPLE_RESUME))
                .isInstanceOf(AiException.class)
                .hasMessageContaining("without any grounded resumeEvidence");

        // Invalid overallFitScore
        HiringManagerReport badScore = new HiringManagerReport(
                -10, FitVerdict.WEAK_MATCH, "Fits", "Ownership", "Delivery", "Impact",
                List.of(), List.of(), List.of(), List.of(),
                List.of(), List.of(), 80, "Explanation");
        assertThatThrownBy(() -> validator.validate(badScore, SAMPLE_RESUME))
                .isInstanceOf(AiException.class)
                .hasMessageContaining("overallFitScore");
    }
}
