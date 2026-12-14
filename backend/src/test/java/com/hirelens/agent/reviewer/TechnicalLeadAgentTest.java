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
import com.hirelens.agent.reviewer.TechnicalLeadReport.DepthLevel;
import com.hirelens.agent.reviewer.TechnicalLeadReport.VerifiedTechnology;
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

class TechnicalLeadAgentTest {

    private static final String SAMPLE_RESUME = """
            Alex Mercer
            - Designed distributed REST APIs using Java 21, Spring Boot, and MongoDB serving high throughput.
            - Automated CI/CD test pipelines with JUnit, Maven, and containerized integration checks.
            """;

    private AiGateway aiGateway;
    private TechnicalLeadOutputValidator validator;
    private TechnicalLeadAgent agent;

    @BeforeEach
    void setUp() {
        aiGateway = mock(AiGateway.class);
        PromptTemplateService promptService = new PromptTemplateService();
        AgentPromptBuilder promptBuilder = new AgentPromptBuilder(promptService, new AiProperties());
        validator = new TechnicalLeadOutputValidator(new ResumeEvidenceGrounder());
        agent = new TechnicalLeadAgent(aiGateway, promptService, promptBuilder, validator);
    }

    @Test
    void validatesGroundedVerifiedTechnologiesAndCallsGateway() {
        TechnicalLeadReport report = new TechnicalLeadReport(
                86,
                FitVerdict.STRONG_MATCH,
                85,
                "Demonstrates distributed REST API architecture with Java 21 and MongoDB.",
                "Strong engineering hygiene evidenced by automated CI/CD, JUnit, and containerized integration checks.",
                List.of(new VerifiedTechnology(
                        "Java 21 & Spring Boot",
                        DepthLevel.DEEP,
                        "Designed distributed REST APIs using Java 21, Spring Boot, and MongoDB")),
                List.of("No Kafka or Kubernetes production architecture evidenced"),
                List.of("Strong testing automation and API design"),
                List.of("Missing event-streaming architecture details"),
                List.of(new ResumeEvidenceItem(
                        "Automated CI/CD",
                        "Automated CI/CD test pipelines with JUnit, Maven, and containerized integration checks",
                        "EXPERIENCE")),
                List.of("Distributed failure recovery patterns"),
                List.of("Document concrete architecture scale decisions if verified"),
                87,
                "Strong backend engineering depth grounded in API and testing evidence.");

        when(aiGateway.executeStructured(any(AiRequest.class), eq(TechnicalLeadReport.class)))
                .thenReturn(new AiResponse<>(
                        report,
                        new AiExecutionMetadata("google-gemini", "gemini-3.1-flash-lite", "v1", 590L, 430, 260, 690, 1, "SUCCESS")));

        AiResponse<TechnicalLeadReport> response = agent.evaluate(new TechnicalLeadInput(
                SAMPLE_RESUME, null, "Backend Tech Lead",
                "Build resilient Java 21 Spring Boot services with automated CI/CD and MongoDB.", "SENIOR"));

        ArgumentCaptor<AiRequest> captor = ArgumentCaptor.forClass(AiRequest.class);
        verify(aiGateway).executeStructured(captor.capture(), eq(TechnicalLeadReport.class));
        assertThat(captor.getValue().agentName()).isEqualTo("TECHNICAL_LEAD");
        assertThat(response.data().technicalDepthScore()).isEqualTo(85);
    }

    @Test
    void rejectsFabricatedVerifiedTechnologyAndInvalidTechnicalDepthScore() {
        // Fabricated technology evidence not in resume
        TechnicalLeadReport fabricatedTech = new TechnicalLeadReport(
                85, FitVerdict.STRONG_MATCH, 85,
                "Architecture", "Practices",
                List.of(new VerifiedTechnology(
                        "Rust & eBPF",
                        DepthLevel.DEEP,
                        "Wrote custom Linux kernel eBPF firewall in Rust for cloud edge nodes")),
                List.of(),
                List.of("Strong systems engineering"), List.of(),
                List.of(new ResumeEvidenceItem(
                        "Java APIs",
                        "Designed distributed REST APIs using Java 21, Spring Boot, and MongoDB",
                        "EXPERIENCE")),
                List.of(), List.of(), 80, "Explanation");

        assertThatThrownBy(() -> validator.validate(fabricatedTech, SAMPLE_RESUME))
                .isInstanceOf(AiException.class)
                .hasMessageContaining("could not be grounded");

        // Invalid technicalDepthScore > 100
        TechnicalLeadReport badDepth = new TechnicalLeadReport(
                80, FitVerdict.GOOD_MATCH, 150,
                "Architecture", "Practices", List.of(), List.of(),
                List.of(), List.of(), List.of(), List.of(), List.of(), 80, "Explanation");
        assertThatThrownBy(() -> validator.validate(badDepth, SAMPLE_RESUME))
                .isInstanceOf(AiException.class)
                .hasMessageContaining("technicalDepthScore");
    }
}
