package com.hirelens.agent.reviewer;

import com.hirelens.agent.core.AgentPromptBuilder;
import com.hirelens.agent.core.AgentType;
import com.hirelens.ai.AiGateway;
import com.hirelens.ai.AiRequest;
import com.hirelens.ai.AiResponse;
import com.hirelens.ai.PromptTemplateService;
import org.springframework.stereotype.Component;

@Component
public class HiringManagerAgent {

    public static final String PROMPT_VERSION = "v1";
    private static final String PROMPT_PATH = "prompts/v1/hiring-manager.st";

    private final AiGateway aiGateway;
    private final PromptTemplateService promptTemplateService;
    private final AgentPromptBuilder promptBuilder;
    private final HiringManagerOutputValidator outputValidator;

    public HiringManagerAgent(
            AiGateway aiGateway,
            PromptTemplateService promptTemplateService,
            AgentPromptBuilder promptBuilder,
            HiringManagerOutputValidator outputValidator) {
        this.aiGateway = aiGateway;
        this.promptTemplateService = promptTemplateService;
        this.promptBuilder = promptBuilder;
        this.outputValidator = outputValidator;
    }

    public AiResponse<HiringManagerReport> evaluate(HiringManagerInput input) {
        String systemPrompt = promptTemplateService.loadSystemPromptWithGuardrails(PROMPT_PATH);
        String userPrompt = promptBuilder.buildIsolatedReviewUserPrompt(
                "Perform a hiring manager evaluation focusing on practical role responsibilities, ownership, delivery track record, and business impact using strictly grounded evidence.",
                input.jobTitle(),
                input.seniorityLevel(),
                input.structuralAtsReport(),
                input.jobDescription(),
                input.extractedResumeText());

        AiRequest request = AiRequest.structured(
                AgentType.HIRING_MANAGER.name(),
                PROMPT_VERSION,
                systemPrompt,
                userPrompt);

        AiResponse<HiringManagerReport> response =
                aiGateway.executeStructured(request, HiringManagerReport.class);
        outputValidator.validate(response.data(), input.extractedResumeText());
        return response;
    }
}
