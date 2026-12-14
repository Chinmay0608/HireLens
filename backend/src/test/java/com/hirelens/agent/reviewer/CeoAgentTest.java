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

class CeoAgentTest {

    private static final String SAMPLE_RESUME = """
            Alex Mercer
            - Reduced document ingestion latency by optimizing parser memory footprint and stream handling.
            - Collaborated with product and infrastructure teams to improve reliability and observability.
            - Mentored four engineers through code reviews and architecture clinics.
            """;

    private AiGateway aiGateway;
    private CeoOutputValidator validator;
    private CeoAgent agent;

    @BeforeEach
    void setUp() {
        aiGateway = mock(AiGateway.class);
        PromptTemplateService promptService = new PromptTemplateService();
        AgentPromptBuilder promptBuilder = new AgentPromptBuilder(promptService, new AiProperties());
        validator = new CeoOutputValidator(new ResumeEvidenceGrounder());
        agent = new CeoAgent(aiGateway, promptService, promptBuilder, validator);
    }

    @Test
    void evaluatesBusinessImpactAndOwnershipWithGroundedEvidence() {
        CeoReport report = new CeoReport(
                78,
                FitVerdict.GOOD_MATCH,
                "Demonstrates reliability and latency focus aligned with core platform priorities.",
                "Directional latency improvement cited, though numeric business impact is unquantified.",
                "Strong ownership shown via cross-functional collaboration and mentoring four engineers.",
                "Aligns well with reliable low-latency service delivery goals.",
                List.of("Cross-functional product/infrastructure collaboration", "Team multiplier via mentoring"),
                List.of("Proactive reliability and performance ownership"),
                List.of("Lacks quantified business outcomes (e.g., cost or SLA metrics)"),
                List.of(new ResumeEvidenceItem(
                        "Cross-functional reliability work",
                        "Collaborated with product and infrastructure teams to improve reliability and observability",
                        "EXPERIENCE")),
                List.of("Verified customer or revenue impact metrics"),
                List.of("Pair performance optimizations with verified SLA or cost savings if known"),
                80,
                "Strong ownership mindset; business impact would be clearer with verified metrics.");

        when(aiGateway.executeStructured(any(AiRequest.class), eq(CeoReport.class)))
                .thenReturn(new AiResponse<>(
                        report,
                        new AiExecutionMetadata("google-gemini", "gemini-3.1-flash-lite", "v1", 520L, 405, 230, 635, 1, "SUCCESS")));

        AiResponse<CeoReport> response = agent.evaluate(new CeoInput(
                SAMPLE_RESUME, null, "Senior Backend Engineer",
                "Deliver reliable low-latency backend services aligned with product priorities.", "SENIOR"));

        ArgumentCaptor<AiRequest> captor = ArgumentCaptor.forClass(AiRequest.class);
        verify(aiGateway).executeStructured(captor.capture(), eq(CeoReport.class));
        assertThat(captor.getValue().agentName()).isEqualTo("CEO");
        assertThat(response.data().overallFitScore()).isEqualTo(78);
    }

    @Test
    void rejectsBlankAssessmentsAndUngroundedEvidence() {
        CeoReport missingField = new CeoReport(
                75, FitVerdict.GOOD_MATCH, "", "Impact", "Ownership", "Alignment",
                List.of(), List.of("Ownership"), List.of(),
                List.of(new ResumeEvidenceItem("Mentor", "Mentored four engineers through code reviews", "EXPERIENCE")),
                List.of(), List.of(), 75, "Explanation");
        assertThatThrownBy(() -> validator.validate(missingField, SAMPLE_RESUME))
                .isInstanceOf(AiException.class)
                .hasMessageContaining("strategicValueAssessment");

        CeoReport ungrounded = new CeoReport(
                75, FitVerdict.GOOD_MATCH, "Strategic", "Impact", "Ownership", "Alignment",
                List.of(), List.of("Revenue growth"), List.of(),
                List.of(new ResumeEvidenceItem("Revenue", "Grew global enterprise ARR by 400M dollars across EMEA", "EXPERIENCE")),
                List.of(), List.of(), 75, "Explanation");
        assertThatThrownBy(() -> validator.validate(ungrounded, SAMPLE_RESUME))
                .isInstanceOf(AiException.class)
                .hasMessageContaining("ungrounded");
    }
}
