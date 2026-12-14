package com.hirelens.agent.reviewer;

import com.hirelens.agent.core.AgentPromptBuilder;
import com.hirelens.agent.core.AgentType;
import com.hirelens.ai.AiGateway;
import com.hirelens.ai.AiRequest;
import com.hirelens.ai.AiResponse;
import com.hirelens.ai.PromptTemplateService;
import org.springframework.stereotype.Component;

@Component
public class CompetitiveBenchmarkAgent {

    public static final String PROMPT_VERSION = "v1";
    private static final String PROMPT_PATH = "prompts/v1/competitive-benchmark.st";

    private final AiGateway aiGateway;
    private final PromptTemplateService promptTemplateService;
    private final AgentPromptBuilder promptBuilder;
    private final CompetitiveBenchmarkOutputValidator outputValidator;

    public CompetitiveBenchmarkAgent(
            AiGateway aiGateway,
            PromptTemplateService promptTemplateService,
            AgentPromptBuilder promptBuilder,
            CompetitiveBenchmarkOutputValidator outputValidator) {
        this.aiGateway = aiGateway;
        this.promptTemplateService = promptTemplateService;
        this.promptBuilder = promptBuilder;
        this.outputValidator = outputValidator;
    }

    public AiResponse<CompetitiveBenchmarkReport> evaluate(CompetitiveBenchmarkInput input) {
        String systemPrompt = promptTemplateService.loadSystemPromptWithGuardrails(PROMPT_PATH);
        String userPrompt = promptBuilder.buildIsolatedReviewUserPrompt(
                "Evaluate the candidate against transparent role-specific expectations inferred from the job description. Never invent real competitors, applicant-pool statistics, or market data, and explicitly label all assumptions.",
                input.jobTitle(),
                input.seniorityLevel(),
                input.structuralAtsReport(),
                input.jobDescription(),
                input.extractedResumeText());

        AiRequest request = AiRequest.structured(
                AgentType.COMPETITIVE_BENCHMARK.name(),
                PROMPT_VERSION,
                systemPrompt,
                userPrompt);

        AiResponse<CompetitiveBenchmarkReport> response =
                aiGateway.executeStructured(request, CompetitiveBenchmarkReport.class);
        outputValidator.validate(response.data(), input.extractedResumeText());
        return response;
    }
}
