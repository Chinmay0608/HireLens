package com.hirelens.agent.reviewer;

import com.hirelens.agent.core.ResumeEvidenceGrounder;
import org.springframework.stereotype.Component;

@Component
public class RecruiterOutputValidator {

    private static final String AGENT_LABEL = "RecruiterReport";

    private final ResumeEvidenceGrounder grounder;

    public RecruiterOutputValidator(ResumeEvidenceGrounder grounder) {
        this.grounder = grounder;
    }

    public void validate(RecruiterReport report, String sourceResumeText) {
        if (report == null) {
            throw grounder.malformed(AGENT_LABEL + " was null.");
        }

        grounder.validateCommonFields(
                AGENT_LABEL,
                report.overallFitScore(),
                report.verdict(),
                report.keyStrengths(),
                report.keyConcernsAndGaps(),
                report.resumeEvidence(),
                report.missingOrInsufficientEvidence(),
                report.actionableRecommendations(),
                report.confidenceScore(),
                report.evaluationExplanation(),
                sourceResumeText);

        grounder.validateScoreRange(AGENT_LABEL + ".presentationScore", report.presentationScore());
        if (report.screeningSuitability() == null) {
            throw grounder.malformed(AGENT_LABEL + ".screeningSuitability is required.");
        }
        grounder.requireText(report.readabilityAssessment(), AGENT_LABEL + ".readabilityAssessment");
        grounder.requireText(report.roleAlignmentSummary(), AGENT_LABEL + ".roleAlignmentSummary");
        grounder.requireText(report.experienceRelevanceSummary(), AGENT_LABEL + ".experienceRelevanceSummary");
        grounder.requireText(report.firstImpressionNotes(), AGENT_LABEL + ".firstImpressionNotes");
    }
}
