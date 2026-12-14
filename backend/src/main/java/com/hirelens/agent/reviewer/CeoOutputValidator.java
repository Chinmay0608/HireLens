package com.hirelens.agent.reviewer;

import com.hirelens.agent.core.ResumeEvidenceGrounder;
import org.springframework.stereotype.Component;

@Component
public class CeoOutputValidator {

    private static final String AGENT_LABEL = "CeoReport";

    private final ResumeEvidenceGrounder grounder;

    public CeoOutputValidator(ResumeEvidenceGrounder grounder) {
        this.grounder = grounder;
    }

    public void validate(CeoReport report, String sourceResumeText) {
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

        grounder.requireText(report.strategicValueAssessment(), AGENT_LABEL + ".strategicValueAssessment");
        grounder.requireText(report.measurableImpactSummary(), AGENT_LABEL + ".measurableImpactSummary");
        grounder.requireText(
                report.ownershipAndInitiativeAssessment(), AGENT_LABEL + ".ownershipAndInitiativeAssessment");
        grounder.requireText(
                report.businessPriorityAlignmentSummary(), AGENT_LABEL + ".businessPriorityAlignmentSummary");
        grounder.requireNonNullList(report.executiveReadinessSignals(), AGENT_LABEL + ".executiveReadinessSignals");
    }
}
