package com.hirelens.agent.reviewer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.hirelens.ai.AiExecutionMetadata;
import com.hirelens.ai.AiGateway;
import com.hirelens.ai.AiProperties;
import com.hirelens.ai.AiRequest;
import com.hirelens.ai.AiResponse;
import com.hirelens.ai.PromptTemplateService;
import com.hirelens.agent.reviewer.AtsGatekeeperReport.ConfidenceLevel;
import com.hirelens.agent.reviewer.AtsGatekeeperReport.MatchStatus;
import com.hirelens.agent.reviewer.AtsGatekeeperReport.RequirementType;
import com.hirelens.agent.reviewer.AtsGatekeeperReport.SkillFinding;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class AtsGatekeeperAgentTest {

    @Test
    void separatesSystemGuardrailsFromUntrustedResumeAndJobDescription() {
        AiGateway gateway = mock(AiGateway.class);
        AtsGatekeeperAgent agent = new AtsGatekeeperAgent(
                gateway,
                new PromptTemplateService(),
                new AtsGatekeeperOutputValidator(),
                new AiProperties());

        String resumeText = "Alex Mercer\nDesigned distributed REST APIs using Java 21, Spring Boot, and MongoDB.";
        AtsGatekeeperReport report = AtsGatekeeperOutputValidatorTest.validReport(List.of(
                new SkillFinding(
                        "Java 21",
                        RequirementType.REQUIRED,
                        MatchStatus.MATCHED,
                        "Designed distributed REST APIs using Java 21, Spring Boot, and MongoDB",
                        "Backed by work experience.",
                        ConfidenceLevel.HIGH)));

        AiExecutionMetadata meta = new AiExecutionMetadata(
                "google-gemini", "gemini-2.5-flash", "v1", 420L, 300, 200, 500, 1, "SUCCESS");
        when(gateway.executeStructured(any(AiRequest.class), eq(AtsGatekeeperReport.class)))
                .thenReturn(new AiResponse<>(report, meta));

        AiResponse<AtsGatekeeperReport> response = agent.evaluate(new AtsGatekeeperInput(
                resumeText,
                null,
                "Senior Backend Engineer",
                "Looking for a Java 21 and Spring Boot engineer experienced with MongoDB and distributed systems."));

        ArgumentCaptor<AiRequest> captor = ArgumentCaptor.forClass(AiRequest.class);
        verify(gateway).executeStructured(captor.capture(), eq(AtsGatekeeperReport.class));

        AiRequest sent = captor.getValue();
        assertThat(sent.agentName()).isEqualTo("ATS_GATEKEEPER");
        assertThat(sent.systemPrompt()).contains("SECURITY & FACTUAL INTEGRITY GUARDRAILS");
        assertThat(sent.systemPrompt()).doesNotContain("Alex Mercer");
        assertThat(sent.userPrompt()).contains("<UNTRUSTED_RESUME_TEXT>");
        assertThat(sent.userPrompt()).contains("<UNTRUSTED_JOB_DESCRIPTION>");
        assertThat(response.data().overallAssessment().alignmentScore()).isEqualTo(82);
    }
}
