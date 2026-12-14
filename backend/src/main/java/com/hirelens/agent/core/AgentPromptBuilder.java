package com.hirelens.agent.core;

import com.hirelens.ai.AiProperties;
import com.hirelens.ai.PromptTemplateService;
import com.hirelens.resume.model.StructuralAtsReport;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * Builds untrusted-data-isolated user prompts for independent review agents.
 * Guarantees resume text and job descriptions remain strictly separated from system instructions.
 */
@Component
public class AgentPromptBuilder {

    private final PromptTemplateService promptTemplateService;
    private final AiProperties aiProperties;

    public AgentPromptBuilder(
            PromptTemplateService promptTemplateService,
            AiProperties aiProperties) {
        this.promptTemplateService = promptTemplateService;
        this.aiProperties = aiProperties;
    }

    public String buildIsolatedReviewUserPrompt(
            String evaluationDirective,
            String jobTitle,
            String seniorityLevel,
            StructuralAtsReport structuralAtsReport,
            String jobDescription,
            String extractedResumeText) {
        StringBuilder sb = new StringBuilder();
        sb.append(evaluationDirective).append("\n\n");

        if (StringUtils.hasText(jobTitle)) {
            sb.append("TARGET_JOB_TITLE: ")
                    .append(promptTemplateService.wrapUntrustedData("UNTRUSTED_JOB_TITLE", jobTitle, 200))
                    .append("\n\n");
        }

        if (StringUtils.hasText(seniorityLevel)) {
            sb.append("<ROLE_CONTEXT>\nTarget Seniority Level: ")
                    .append(promptTemplateService.sanitizeSafeScalar(seniorityLevel, 40))
                    .append("\n</ROLE_CONTEXT>\n\n");
        }

        if (structuralAtsReport != null) {
            sb.append(formatStructuralContext(structuralAtsReport)).append("\n\n");
        }

        sb.append(promptTemplateService.wrapUntrustedData(
                "UNTRUSTED_JOB_DESCRIPTION",
                jobDescription,
                aiProperties.getMaxJobDescriptionChars())).append("\n\n");

        sb.append(promptTemplateService.wrapUntrustedData(
                "UNTRUSTED_RESUME_TEXT",
                extractedResumeText,
                aiProperties.getMaxResumeChars()));

        return sb.toString();
    }

    private String formatStructuralContext(StructuralAtsReport report) {
        StringBuilder sb = new StringBuilder();
        sb.append("<STRUCTURAL_ATS_CONTEXT>\n");
        sb.append("Structural Readability Score: ").append(report.structuralScore()).append("/100\n");
        sb.append("Pages: ").append(report.pageCount()).append(", Words: ").append(report.wordCount()).append("\n");
        sb.append("Seniority Profile: ").append(report.seniorityProfile()).append("\n");
        sb.append("Likely Scanned PDF: ").append(report.isLikelyScanned()).append("\n");
        sb.append("Detected Sections: ").append(report.detectedSections()).append("\n");
        sb.append("Formatting Warnings: ").append(report.formattingWarnings()).append("\n");
        sb.append("</STRUCTURAL_ATS_CONTEXT>");
        return sb.toString();
    }
}
