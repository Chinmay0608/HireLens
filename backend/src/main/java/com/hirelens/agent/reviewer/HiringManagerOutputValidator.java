package com.hirelens.agent.reviewer;

import com.hirelens.agent.core.ResumeEvidenceGrounder;
import org.springframework.stereotype.Component;

@Component
public class HiringManagerOutputValidator {

    private static final String AGENT_LABEL = "HiringManagerReport";

    private final ResumeEvidenceGrounder grounder;

    public HiringManagerOutputValidator(ResumeEvidenceGrounder grounder) {
        this.grounder = grounder;
    }

    public void validate(HiringManagerReport report, String sourceResumeText) {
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

        grounder.requireText(report.responsibilityFitSummary(), AGENT_LABEL + ".responsibilityFitSummary");
        grounder.requireText(
                report.ownershipAndAutonomyAssessment(), AGENT_LABEL + ".ownershipAndAutonomyAssessment");
        grounder.requireText(report.deliveryTrackRecordSummary(), AGENT_LABEL + ".deliveryTrackRecordSummary");
        grounder.requireText(report.businessImpactSummary(), AGENT_LABEL + ".businessImpactSummary");
        grounder.requireNonNullList(report.interviewFocusAreas(), AGENT_LABEL + ".interviewFocusAreas");
    }
}
