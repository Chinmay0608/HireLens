package com.hirelens.agent.reviewer;

import com.hirelens.agent.core.AgentPromptBuilder;
import com.hirelens.agent.core.AgentType;
import com.hirelens.ai.AiGateway;
import com.hirelens.ai.AiRequest;
import com.hirelens.ai.AiResponse;
import com.hirelens.ai.PromptTemplateService;
import org.springframework.stereotype.Component;

@Component
public class CeoAgent {

    public static final String PROMPT_VERSION = "v1";
    private static final String PROMPT_PATH = "prompts/v1/ceo.st";

    private final AiGateway aiGateway;
    private final PromptTemplateService promptTemplateService;
    private final AgentPromptBuilder promptBuilder;
    private final CeoOutputValidator outputValidator;

    public CeoAgent(
            AiGateway aiGateway,
            PromptTemplateService promptTemplateService,
            AgentPromptBuilder promptBuilder,
            CeoOutputValidator outputValidator) {
        this.aiGateway = aiGateway;
        this.promptTemplateService = promptTemplateService;
        this.promptBuilder = promptBuilder;
        this.outputValidator = outputValidator;
    }

    public AiResponse<CeoReport> evaluate(CeoInput input) {
        String systemPrompt = promptTemplateService.loadSystemPromptWithGuardrails(PROMPT_PATH);
        String userPrompt = promptBuilder.buildIsolatedReviewUserPrompt(
                "Perform an executive CEO review evaluating strategic value, measurable impact, ownership, initiative, and alignment with business priorities using strictly grounded resume evidence.",
                input.jobTitle(),
                input.seniorityLevel(),
                input.structuralAtsReport(),
                input.jobDescription(),
                input.extractedResumeText());

        AiRequest request = AiRequest.structured(
                AgentType.CEO.name(),
                PROMPT_VERSION,
                systemPrompt,
                userPrompt);

        AiResponse<CeoReport> response = aiGateway.executeStructured(request, CeoReport.class);
        outputValidator.validate(response.data(), input.extractedResumeText());
        return response;
    }
}
