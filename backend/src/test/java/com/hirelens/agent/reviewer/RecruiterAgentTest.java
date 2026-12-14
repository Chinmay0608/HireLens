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
import com.hirelens.agent.reviewer.RecruiterReport.ScreeningSuitability;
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

class RecruiterAgentTest {

    private static final String SAMPLE_RESUME = """
            Alex Mercer
            Senior Software Engineer - Example Systems (2022 - Present)
            - Designed distributed REST APIs using Java 21, Spring Boot, and MongoDB serving high throughput.
            - Mentored four engineers through code reviews and architecture clinics.
            """;

    private static final String SAMPLE_JD =
            "Seeking a Java Backend Engineer with Java 21, Spring Boot, REST API design, and mentoring experience.";

    private AiGateway aiGateway;
    private RecruiterOutputValidator validator;
    private RecruiterAgent agent;

    @BeforeEach
    void setUp() {
        aiGateway = mock(AiGateway.class);
        PromptTemplateService promptService = new PromptTemplateService();
        AgentPromptBuilder promptBuilder = new AgentPromptBuilder(promptService, new AiProperties());
        validator = new RecruiterOutputValidator(new ResumeEvidenceGrounder());
        agent = new RecruiterAgent(aiGateway, promptService, promptBuilder, validator);
    }

    @Test
    void evaluatesIndependentlyWithIsolatedUntrustedInputs() {
        RecruiterReport report = validReport();
        AiExecutionMetadata meta = new AiExecutionMetadata(
                "google-gemini", "gemini-3.1-flash-lite", "v1", 510L, 400, 220, 620, 1, "SUCCESS");
        when(aiGateway.executeStructured(any(AiRequest.class), eq(RecruiterReport.class)))
                .thenReturn(new AiResponse<>(report, meta));

        AiResponse<RecruiterReport> response = agent.evaluate(new RecruiterInput(
                SAMPLE_RESUME, null, "Java Backend Engineer", SAMPLE_JD, "SENIOR"));

        ArgumentCaptor<AiRequest> captor = ArgumentCaptor.forClass(AiRequest.class);
        verify(aiGateway).executeStructured(captor.capture(), eq(RecruiterReport.class));

        AiRequest sent = captor.getValue();
        assertThat(sent.agentName()).isEqualTo("RECRUITER");
        assertThat(sent.systemPrompt()).contains("SECURITY & FACTUAL INTEGRITY GUARDRAILS");
        assertThat(sent.systemPrompt()).doesNotContain("Alex Mercer");
        assertThat(sent.userPrompt()).contains("<UNTRUSTED_RESUME_TEXT>").contains("<UNTRUSTED_JOB_DESCRIPTION>");
        assertThat(response.data().overallFitScore()).isEqualTo(85);
    }

    @Test
    void rejectsInvalidPresentationScoreMissingFieldsAndUngroundedEvidence() {
        // Null report
        assertThatThrownBy(() -> validator.validate(null, SAMPLE_RESUME))
                .isInstanceOf(AiException.class);

        // Invalid presentationScore > 100
        RecruiterReport badScore = new RecruiterReport(
                85, FitVerdict.STRONG_MATCH, 120, ScreeningSuitability.ADVANCE,
                "Readable", "Aligned", "Relevant", "Clear",
                List.of("Strong Java APIs"), List.of(),
                List.of(new ResumeEvidenceItem("Java", "Designed distributed REST APIs using Java 21, Spring Boot, and MongoDB", "EXPERIENCE")),
                List.of(), List.of(), 88, "Solid match.");
        assertThatThrownBy(() -> validator.validate(badScore, SAMPLE_RESUME))
                .isInstanceOf(AiException.class)
                .hasMessageContaining("presentationScore");

        // Missing screeningSuitability
        RecruiterReport missingSuitability = new RecruiterReport(
                85, FitVerdict.STRONG_MATCH, 90, null,
                "Readable", "Aligned", "Relevant", "Clear",
                List.of("Strong Java APIs"), List.of(),
                List.of(new ResumeEvidenceItem("Java", "Designed distributed REST APIs using Java 21, Spring Boot, and MongoDB", "EXPERIENCE")),
                List.of(), List.of(), 88, "Solid match.");
        assertThatThrownBy(() -> validator.validate(missingSuitability, SAMPLE_RESUME))
                .isInstanceOf(AiException.class)
                .hasMessageContaining("screeningSuitability");

        // Fabricated evidence
        RecruiterReport fabricated = new RecruiterReport(
                85, FitVerdict.STRONG_MATCH, 90, ScreeningSuitability.ADVANCE,
                "Readable", "Aligned", "Relevant", "Clear",
                List.of("Built mobile games"), List.of(),
                List.of(new ResumeEvidenceItem("Unity", "Shipped 10 AAA Unity games for console studios", "EXPERIENCE")),
                List.of(), List.of(), 88, "Solid match.");
        assertThatThrownBy(() -> validator.validate(fabricated, SAMPLE_RESUME))
                .isInstanceOf(AiException.class)
                .hasMessageContaining("ungrounded");
    }

    private RecruiterReport validReport() {
        return new RecruiterReport(
                85,
                FitVerdict.STRONG_MATCH,
                88,
                ScreeningSuitability.ADVANCE,
                "Clean bullet structure makes core backend skills scannable in seconds.",
                "Current Senior Software Engineer role maps directly to Java Backend Engineer.",
                "Direct experience building Java 21 and Spring Boot REST APIs.",
                "Strong immediate first impression for screening.",
                List.of("Direct Java 21 and Spring Boot API background"),
                List.of("Limited explicit scale metrics"),
                List.of(new ResumeEvidenceItem(
                        "Java 21 & Spring Boot APIs",
                        "Designed distributed REST APIs using Java 21, Spring Boot, and MongoDB",
                        "EXPERIENCE")),
                List.of("Quantified request-per-second throughput"),
                List.of("Add verified scale numbers if available"),
                86,
                "Strong screening match backed by direct Java backend experience.");
    }
}
