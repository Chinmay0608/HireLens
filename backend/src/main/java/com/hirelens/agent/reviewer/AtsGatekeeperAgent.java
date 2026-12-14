package com.hirelens.agent.reviewer;

import com.hirelens.agent.core.AgentType;
import com.hirelens.ai.AiGateway;
import com.hirelens.ai.AiProperties;
import com.hirelens.ai.AiRequest;
import com.hirelens.ai.AiResponse;
import com.hirelens.ai.PromptTemplateService;
import com.hirelens.resume.model.StructuralAtsReport;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

@Component
public class AtsGatekeeperAgent {

    public static final String PROMPT_VERSION = "v1";
    private static final String PROMPT_PATH = "prompts/v1/ats-gatekeeper.st";

    private final AiGateway aiGateway;
    private final PromptTemplateService promptTemplateService;
    private final AtsGatekeeperOutputValidator outputValidator;
    private final AiProperties aiProperties;

    public AtsGatekeeperAgent(
            AiGateway aiGateway,
            PromptTemplateService promptTemplateService,
            AtsGatekeeperOutputValidator outputValidator,
            AiProperties aiProperties) {
        this.aiGateway = aiGateway;
        this.promptTemplateService = promptTemplateService;
        this.outputValidator = outputValidator;
        this.aiProperties = aiProperties;
    }

    public AiResponse<AtsGatekeeperReport> evaluate(AtsGatekeeperInput input) {
        String systemPrompt = promptTemplateService.loadSystemPromptWithGuardrails(PROMPT_PATH);
        String userPrompt = buildUserPrompt(input);

        AiRequest request = AiRequest.structured(
                AgentType.ATS_GATEKEEPER.name(),
                PROMPT_VERSION,
                systemPrompt,
                userPrompt);

        AiResponse<AtsGatekeeperReport> response =
                aiGateway.executeStructured(request, AtsGatekeeperReport.class);

        outputValidator.validate(response.data(), input.extractedResumeText());
        return response;
    }

    private String buildUserPrompt(AtsGatekeeperInput input) {
        StringBuilder sb = new StringBuilder();
        sb.append("Evaluate the candidate's resume against the target job description using strictly grounded evidence.\n\n");

        if (StringUtils.hasText(input.jobTitle())) {
            sb.append("TARGET_JOB_TITLE: ")
                    .append(promptTemplateService.wrapUntrustedData("UNTRUSTED_JOB_TITLE", input.jobTitle(), 200))
                    .append("\n\n");
        }

        sb.append(formatStructuralContext(input.structuralAtsReport())).append("\n\n");

        sb.append(promptTemplateService.wrapUntrustedData(
                "UNTRUSTED_JOB_DESCRIPTION",
                input.jobDescription(),
                aiProperties.getMaxJobDescriptionChars())).append("\n\n");

        sb.append(promptTemplateService.wrapUntrustedData(
                "UNTRUSTED_RESUME_TEXT",
                input.extractedResumeText(),
                aiProperties.getMaxResumeChars()));

        return sb.toString();
    }

    private String formatStructuralContext(StructuralAtsReport report) {
        if (report == null) {
            return "<STRUCTURAL_ATS_CONTEXT>\nNo structural ATS report available.\n</STRUCTURAL_ATS_CONTEXT>";
        }
        StringBuilder sb = new StringBuilder();
        sb.append("<STRUCTURAL_ATS_CONTEXT>\n");
        sb.append("Structural Readability Score: ").append(report.structuralScore()).append("/100\n");
        sb.append("Pages: ").append(report.pageCount()).append(", Words: ").append(report.wordCount()).append("\n");
        sb.append("Seniority Profile Used: ").append(report.seniorityProfile()).append("\n");
        sb.append("Likely Scanned PDF: ").append(report.isLikelyScanned()).append("\n");
        sb.append("Detected Sections: ").append(report.detectedSections()).append("\n");
        sb.append("Missing Required Sections: ").append(report.missingRequiredSections()).append("\n");
        sb.append("Formatting Warnings: ").append(report.formattingWarnings()).append("\n");
        sb.append("</STRUCTURAL_ATS_CONTEXT>");
        return sb.toString();
    }
}
