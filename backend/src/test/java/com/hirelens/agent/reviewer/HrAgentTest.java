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

class HrAgentTest {

    private static final String SAMPLE_RESUME = """
            Alex Mercer
            Senior Software Engineer - Example Systems (2022 - Present)
            - Authored technical design documents and operational runbooks for production incidents.
            - Collaborated with product and infrastructure teams to improve reliability.
            Software Engineer - Acme Platform (2019 - 2022)
            - Built microservices for customer reporting workflows.
            """;

    private AiGateway aiGateway;
    private HrOutputValidator validator;
    private HrAgent agent;

    @BeforeEach
    void setUp() {
        aiGateway = mock(AiGateway.class);
        PromptTemplateService promptService = new PromptTemplateService();
        AgentPromptBuilder promptBuilder = new AgentPromptBuilder(promptService, new AiProperties());
        validator = new HrOutputValidator(new ResumeEvidenceGrounder());
        agent = new HrAgent(aiGateway, promptService, promptBuilder, validator);
    }

    @Test
    void evaluatesProfessionalismAndCommunicationWithoutProtectedInferences() {
        HrReport report = validReport("Consistent progression from Software Engineer (2019-2022) to Senior Software Engineer (2022-Present).");

        when(aiGateway.executeStructured(any(AiRequest.class), eq(HrReport.class)))
                .thenReturn(new AiResponse<>(
                        report,
                        new AiExecutionMetadata("google-gemini", "gemini-3.1-flash-lite", "v1", 495L, 390, 210, 600, 1, "SUCCESS")));

        AiResponse<HrReport> response = agent.evaluate(new HrInput(
                SAMPLE_RESUME, null, "Senior Backend Engineer",
                "Collaborate across teams, write clear design docs, and maintain professional engineering standards.", "SENIOR"));

        ArgumentCaptor<AiRequest> captor = ArgumentCaptor.forClass(AiRequest.class);
        verify(aiGateway).executeStructured(captor.capture(), eq(HrReport.class));
        assertThat(captor.getValue().agentName()).isEqualTo("HR");
        assertThat(captor.getValue().systemPrompt()).contains("NEVER infer, mention, assume, or evaluate protected personal characteristics");
        assertThat(response.data().overallFitScore()).isEqualTo(88);
    }

    @Test
    void rejectsProtectedCharacteristicInferencesAndInvalidConfidence() {
        // Age inference prohibited
        HrReport ageInference = validReport(
                "Candidate likely in their late 20s based on graduation timeline.");
        assertThatThrownBy(() -> validator.validate(ageInference, SAMPLE_RESUME))
                .isInstanceOf(AiException.class)
                .hasMessageContaining("protected personal characteristics");

        // Marital/family status prohibited
        HrReport maritalInference = validReport(
                "Employment timeline raises questions about marital status or family status.");
        assertThatThrownBy(() -> validator.validate(maritalInference, SAMPLE_RESUME))
                .isInstanceOf(AiException.class)
                .hasMessageContaining("protected personal characteristics");

        // Invalid confidenceScore
        HrReport invalidConfidence = new HrReport(
                85, FitVerdict.STRONG_MATCH, "Professional", "Clear writing", "Consistent", "Suitable",
                List.of(), List.of("Clear docs"), List.of(),
                List.of(new ResumeEvidenceItem("Docs", "Authored technical design documents and operational runbooks", "EXPERIENCE")),
                List.of(), List.of(), 105, "Explanation");
        assertThatThrownBy(() -> validator.validate(invalidConfidence, SAMPLE_RESUME))
                .isInstanceOf(AiException.class)
                .hasMessageContaining("confidenceScore");
    }

    private HrReport validReport(String careerConsistency) {
        return new HrReport(
                88,
                FitVerdict.STRONG_MATCH,
                "Professional, concise, and clear resume tone throughout.",
                "Clear written communication evidenced by design documents and operational runbooks.",
                careerConsistency,
                "Strong collaboration signals with product and infrastructure teams.",
                List.of("Confirm preferred team collaboration model and remote/hybrid expectations"),
                List.of("Clear technical writing and cross-team collaboration"),
                List.of("Limited detail on stakeholder conflict resolution"),
                List.of(new ResumeEvidenceItem(
                        "Written documentation",
                        "Authored technical design documents and operational runbooks for production incidents",
                        "EXPERIENCE")),
                List.of("Direct cross-departmental stakeholder presentation examples"),
                List.of("Highlight specific examples of cross-team communication outcomes if verified"),
                86,
                "Strong professionalism and communication signals strictly based on resume evidence.");
    }
}
