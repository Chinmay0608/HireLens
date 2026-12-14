package com.hirelens.agent.reviewer;

import com.hirelens.agent.core.AgentPromptBuilder;
import com.hirelens.agent.core.AgentType;
import com.hirelens.ai.AiGateway;
import com.hirelens.ai.AiRequest;
import com.hirelens.ai.AiResponse;
import com.hirelens.ai.PromptTemplateService;
import org.springframework.stereotype.Component;

@Component
public class TechnicalLeadAgent {

    public static final String PROMPT_VERSION = "v1";
    private static final String PROMPT_PATH = "prompts/v1/technical-lead.st";

    private final AiGateway aiGateway;
    private final PromptTemplateService promptTemplateService;
    private final AgentPromptBuilder promptBuilder;
    private final TechnicalLeadOutputValidator outputValidator;

    public TechnicalLeadAgent(
            AiGateway aiGateway,
            PromptTemplateService promptTemplateService,
            AgentPromptBuilder promptBuilder,
            TechnicalLeadOutputValidator outputValidator) {
        this.aiGateway = aiGateway;
        this.promptTemplateService = promptTemplateService;
        this.promptBuilder = promptBuilder;
        this.outputValidator = outputValidator;
    }

    public AiResponse<TechnicalLeadReport> evaluate(TechnicalLeadInput input) {
        String systemPrompt = promptTemplateService.loadSystemPromptWithGuardrails(PROMPT_PATH);
        String userPrompt = promptBuilder.buildIsolatedReviewUserPrompt(
                "Perform a technical lead review evaluating technical depth, architecture, engineering practices, and verified technologies using strictly grounded resume evidence.",
                input.jobTitle(),
                input.seniorityLevel(),
                input.structuralAtsReport(),
                input.jobDescription(),
                input.extractedResumeText());

        AiRequest request = AiRequest.structured(
                AgentType.TECHNICAL_LEAD.name(),
                PROMPT_VERSION,
                systemPrompt,
                userPrompt);

        AiResponse<TechnicalLeadReport> response =
                aiGateway.executeStructured(request, TechnicalLeadReport.class);
        outputValidator.validate(response.data(), input.extractedResumeText());
        return response;
    }
}
