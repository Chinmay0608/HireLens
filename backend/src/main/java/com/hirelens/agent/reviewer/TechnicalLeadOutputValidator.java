package com.hirelens.agent.reviewer;

import com.hirelens.agent.core.ResumeEvidenceGrounder;
import com.hirelens.agent.reviewer.TechnicalLeadReport.VerifiedTechnology;
import org.springframework.stereotype.Component;

@Component
public class TechnicalLeadOutputValidator {

    private static final String AGENT_LABEL = "TechnicalLeadReport";

    private final ResumeEvidenceGrounder grounder;

    public TechnicalLeadOutputValidator(ResumeEvidenceGrounder grounder) {
        this.grounder = grounder;
    }

    public void validate(TechnicalLeadReport report, String sourceResumeText) {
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

        grounder.validateScoreRange(AGENT_LABEL + ".technicalDepthScore", report.technicalDepthScore());
        grounder.requireText(
                report.architectureAndDesignAssessment(), AGENT_LABEL + ".architectureAndDesignAssessment");
        grounder.requireText(
                report.engineeringPracticesAssessment(), AGENT_LABEL + ".engineeringPracticesAssessment");
        grounder.requireNonNullList(report.verifiedTechnologies(), AGENT_LABEL + ".verifiedTechnologies");
        grounder.requireNonNullList(report.technicalRisksOrGaps(), AGENT_LABEL + ".technicalRisksOrGaps");

        for (VerifiedTechnology tech : report.verifiedTechnologies()) {
            if (tech == null) {
                throw grounder.malformed(AGENT_LABEL + ".verifiedTechnologies contains a null entry.");
            }
            grounder.requireText(tech.technology(), AGENT_LABEL + ".verifiedTechnologies.technology");
            if (tech.depthLevel() == null) {
                throw grounder.malformed(
                        AGENT_LABEL + ".verifiedTechnologies.depthLevel is required for '" + tech.technology() + "'.");
            }
            grounder.assertExcerptGrounded(
                    AGENT_LABEL + ".verifiedTechnologies[" + tech.technology() + "].resumeEvidence",
                    tech.resumeEvidence(),
                    sourceResumeText);
        }
    }
}
