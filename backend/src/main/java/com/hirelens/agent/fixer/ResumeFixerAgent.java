package com.hirelens.agent.fixer;

import com.hirelens.agent.fixer.ResumeFixerOutputValidator.ValidatedPlanResult;
import com.hirelens.ai.AiExecutionMetadata;
import com.hirelens.ai.AiGateway;
import com.hirelens.ai.AiProperties;
import com.hirelens.ai.AiRequest;
import com.hirelens.ai.AiResponse;
import com.hirelens.ai.PromptTemplateService;
import com.hirelens.analysis.model.FinalHiringReport;
import com.hirelens.resume.model.StructuralAtsReport;
import java.util.List;
import java.util.Set;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * Dedicated Phase 6 AI Resume Fixer agent.
 * Consumes original resume text, structural ATS context, target job description,
 * final seven-agent hiring report, and reviewer highlights without modifying reviewer agents.
 */
@Component
public class ResumeFixerAgent {

    public static final String AGENT_NAME = "RESUME_FIXER";
    public static final String PROMPT_VERSION = "v1";
    private static final String PROMPT_PATH = "prompts/v1/resume-fixer.st";

    private final AiGateway aiGateway;
    private final PromptTemplateService promptTemplateService;
    private final AiProperties aiProperties;
    private final ResumeFixerOutputValidator outputValidator;

    public ResumeFixerAgent(
            AiGateway aiGateway,
            PromptTemplateService promptTemplateService,
            AiProperties aiProperties,
            ResumeFixerOutputValidator outputValidator) {
        this.aiGateway = aiGateway;
        this.promptTemplateService = promptTemplateService;
        this.aiProperties = aiProperties;
        this.outputValidator = outputValidator;
    }

    public record FixerExecutionOutput(
            ResumeFixerPlan plan,
            int rejectedSuggestionCount,
            List<String> rejectionReasons,
            AiExecutionMetadata metadata) {
    }

    public FixerExecutionOutput generatePlan(ResumeFixerInput input) {
        String systemPrompt = promptTemplateService.loadSystemPromptWithGuardrails(PROMPT_PATH);
        String userPrompt = buildFixerUserPrompt(input);

        AiRequest request = AiRequest.structuredWithDeadline(
                AGENT_NAME,
                PROMPT_VERSION,
                systemPrompt,
                userPrompt,
                aiProperties.getFixerDeadlineSeconds());

        AiResponse<ResumeFixerPlan> response =
                aiGateway.executeStructured(request, ResumeFixerPlan.class);

        ValidatedPlanResult validated = outputValidator.validateAndFilter(
                response.data(),
                input.extractedResumeText(),
                input.jobDescription(),
                input.knownMissingSkills());

        return new FixerExecutionOutput(
                validated.plan(),
                validated.rejectedSuggestionCount(),
                validated.rejectionReasons(),
                response.metadata());
    }

    private String buildFixerUserPrompt(ResumeFixerInput input) {
        StringBuilder sb = new StringBuilder();
        sb.append("Generate strictly evidence-backed resume optimization suggestions using ONLY facts ")
                .append("present in <UNTRUSTED_RESUME_TEXT>, aligned to <UNTRUSTED_JOB_DESCRIPTION> ")
                .append("and informed by the hiring analysis findings below.\n\n");

        if (StringUtils.hasText(input.jobTitle())) {
            sb.append("TARGET_JOB_TITLE: ")
                    .append(promptTemplateService.wrapUntrustedData("UNTRUSTED_JOB_TITLE", input.jobTitle(), 200))
                    .append("\n\n");
        }

        if (StringUtils.hasText(input.seniorityLevel())) {
            sb.append("<ROLE_CONTEXT>\nTarget Seniority Level: ")
                    .append(promptTemplateService.sanitizeSafeScalar(input.seniorityLevel(), 40))
                    .append("\n</ROLE_CONTEXT>\n\n");
        }

        if (input.structuralAtsReport() != null) {
            sb.append(formatStructuralContext(input.structuralAtsReport())).append("\n\n");
        }

        if (input.finalHiringReport() != null) {
            sb.append(formatHiringReportContext(input.finalHiringReport(), input.knownMissingSkills(),
                    input.reviewerActionHighlights())).append("\n\n");
        }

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
        StringBuilder sb = new StringBuilder();
        sb.append("<RESUME_STRUCTURE_CONTEXT>\n");
        sb.append("Structural ATS Score: ").append(report.structuralScore()).append("/100\n");
        sb.append("Pages: ").append(report.pageCount()).append(", Words: ").append(report.wordCount()).append("\n");
        sb.append("Detected Sections: ").append(report.detectedSections()).append("\n");
        sb.append("Missing Required Sections: ").append(report.missingRequiredSections()).append("\n");
        sb.append("Formatting Warnings: ").append(report.formattingWarnings()).append("\n");
        sb.append("</RESUME_STRUCTURE_CONTEXT>");
        return sb.toString();
    }

    private String formatHiringReportContext(
            FinalHiringReport report,
            Set<String> missingSkills,
            List<String> reviewerHighlights) {
        StringBuilder body = new StringBuilder();
        body.append("Weighted Score: ").append(report.weightedScore()).append("/100\n");
        body.append("Fit Classification: ").append(report.fitClassification()).append("\n");
        body.append("Executive Summary: ").append(report.executiveSummary()).append("\n");
        body.append("Top Strengths: ").append(report.topStrengths()).append("\n");
        body.append("Top Concerns & Gaps: ").append(report.topConcernsAndGaps()).append("\n");
        body.append("Prioritized Recommendations: ").append(report.prioritizedRecommendations()).append("\n");
        if (missingSkills != null && !missingSkills.isEmpty()) {
            body.append("Known Missing Skills (DO NOT fabricate into rewrites; put in missingSkillGuidance): ")
                    .append(missingSkills).append("\n");
        }
        if (reviewerHighlights != null && !reviewerHighlights.isEmpty()) {
            body.append("Individual Reviewer Findings:\n");
            for (String h : reviewerHighlights) {
                body.append("- ").append(h).append("\n");
            }
        }
        // Treat upstream model outputs as untrusted data to defend against second-order prompt injection.
        return promptTemplateService.wrapUntrustedData(
                "UNTRUSTED_SEVEN_AGENT_ANALYSIS_FINDINGS",
                body.toString(),
                16_000);
    }
}
