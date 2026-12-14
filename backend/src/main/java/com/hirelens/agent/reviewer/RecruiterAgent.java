package com.hirelens.agent.reviewer;

import com.hirelens.agent.core.AgentPromptBuilder;
import com.hirelens.agent.core.AgentType;
import com.hirelens.ai.AiGateway;
import com.hirelens.ai.AiRequest;
import com.hirelens.ai.AiResponse;
import com.hirelens.ai.PromptTemplateService;
import org.springframework.stereotype.Component;

@Component
public class RecruiterAgent {

    public static final String PROMPT_VERSION = "v1";
    private static final String PROMPT_PATH = "prompts/v1/recruiter.st";

    private final AiGateway aiGateway;
    private final PromptTemplateService promptTemplateService;
    private final AgentPromptBuilder promptBuilder;
    private final RecruiterOutputValidator outputValidator;

    public RecruiterAgent(
            AiGateway aiGateway,
            PromptTemplateService promptTemplateService,
            AgentPromptBuilder promptBuilder,
            RecruiterOutputValidator outputValidator) {
        this.aiGateway = aiGateway;
        this.promptTemplateService = promptTemplateService;
        this.promptBuilder = promptBuilder;
        this.outputValidator = outputValidator;
    }

    public AiResponse<RecruiterReport> evaluate(RecruiterInput input) {
        String systemPrompt = promptTemplateService.loadSystemPromptWithGuardrails(PROMPT_PATH);
        String userPrompt = promptBuilder.buildIsolatedReviewUserPrompt(
                "Perform a recruiter screening review of the candidate's resume against the target job description using strictly grounded evidence.",
                input.jobTitle(),
                input.seniorityLevel(),
                input.structuralAtsReport(),
                input.jobDescription(),
                input.extractedResumeText());

        AiRequest request = AiRequest.structured(
                AgentType.RECRUITER.name(),
                PROMPT_VERSION,
                systemPrompt,
                userPrompt);

        AiResponse<RecruiterReport> response =
                aiGateway.executeStructured(request, RecruiterReport.class);
        outputValidator.validate(response.data(), input.extractedResumeText());
        return response;
    }
}
