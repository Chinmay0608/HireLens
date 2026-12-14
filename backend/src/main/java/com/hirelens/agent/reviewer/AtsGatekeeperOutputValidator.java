package com.hirelens.agent.reviewer;

import com.hirelens.agent.core.ResumeEvidenceGrounder;
import com.hirelens.agent.reviewer.AtsGatekeeperReport.MatchStatus;
import com.hirelens.agent.reviewer.AtsGatekeeperReport.SkillFinding;
import com.hirelens.ai.AiException;
import com.hirelens.ai.AiException.AiFailureReason;
import java.util.List;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * Validates ATS Gatekeeper structured output before persistence to reject malformed,
 * incomplete, out-of-range, or ungrounded AI findings. Delegates excerpt grounding to
 * {@link ResumeEvidenceGrounder} for stopword-filtered local-window ordered verification.
 */
@Component
public class AtsGatekeeperOutputValidator {

    private final ResumeEvidenceGrounder grounder;

    public AtsGatekeeperOutputValidator() {
        this(new ResumeEvidenceGrounder());
    }

    @Autowired
    public AtsGatekeeperOutputValidator(ResumeEvidenceGrounder grounder) {
        this.grounder = grounder != null ? grounder : new ResumeEvidenceGrounder();
    }

    public void validate(AtsGatekeeperReport report, String sourceResumeText) {
        if (report == null) {
            throw malformed("ATS Gatekeeper response was null.");
        }

        validateOverallAssessment(report.overallAssessment());
        requireNonNullList(report.matchedSkills(), "matchedSkills");
        requireNonNullList(report.partiallyMatchedSkills(), "partiallyMatchedSkills");
        requireNonNullList(report.missingSkills(), "missingSkills");
        requireNonNullList(report.strengths(), "strengths");
        requireNonNullList(report.improvementAreas(), "improvementAreas");
        requireNonNullList(report.recommendations(), "recommendations");
        requireNonNullList(report.evidenceReferences(), "evidenceReferences");

        if (report.experienceAlignment() == null
                || report.experienceAlignment().alignmentLevel() == null
                || !StringUtils.hasText(report.experienceAlignment().relevantExperienceSummary())) {
            throw malformed("experienceAlignment is missing required fields.");
        }

        if (report.educationAlignment() == null
                || report.educationAlignment().alignmentLevel() == null
                || !StringUtils.hasText(report.educationAlignment().explanation())) {
            throw malformed("educationAlignment is missing required fields.");
        }

        if (report.keywordAnalysis() == null) {
            throw malformed("keywordAnalysis is required.");
        }
        int coverage = report.keywordAnalysis().estimatedCoveragePercent();
        if (coverage < 0 || coverage > 100) {
            throw malformed("keywordAnalysis.estimatedCoveragePercent must be between 0 and 100.");
        }

        for (SkillFinding finding : report.matchedSkills()) {
            validateSkillFinding(finding, MatchStatus.MATCHED, true, sourceResumeText);
        }
        for (SkillFinding finding : report.partiallyMatchedSkills()) {
            validateSkillFinding(finding, MatchStatus.PARTIAL, true, sourceResumeText);
        }
        for (SkillFinding finding : report.missingSkills()) {
            validateSkillFinding(finding, MatchStatus.MISSING, false, sourceResumeText);
        }
    }

    private void validateOverallAssessment(AtsGatekeeperReport.OverallAssessment assessment) {
        if (assessment == null) {
            throw malformed("overallAssessment is required.");
        }
        if (assessment.alignmentScore() < 0 || assessment.alignmentScore() > 100) {
            throw malformed("overallAssessment.alignmentScore must be between 0 and 100.");
        }
        if (assessment.verdict() == null) {
            throw malformed("overallAssessment.verdict is required.");
        }
        if (assessment.atsScreeningRisk() == null) {
            throw malformed("overallAssessment.atsScreeningRisk is required.");
        }
        if (!StringUtils.hasText(assessment.summary())) {
            throw malformed("overallAssessment.summary must not be blank.");
        }
    }

    private void validateSkillFinding(
            SkillFinding finding,
            MatchStatus expectedStatus,
            boolean evidenceRequired,
            String sourceResumeText) {
        if (finding == null) {
            throw malformed("Skill finding list contains a null entry.");
        }
        if (!StringUtils.hasText(finding.skill())) {
            throw malformed("Skill finding is missing a skill name.");
        }
        if (finding.matchStatus() != expectedStatus) {
            throw malformed("Skill '" + finding.skill() + "' in " + expectedStatus
                    + " bucket had mismatched status: " + finding.matchStatus());
        }
        if (!StringUtils.hasText(finding.explanation())) {
            throw malformed("Skill '" + finding.skill() + "' is missing an explanation.");
        }
        if (finding.confidence() == null) {
            throw malformed("Skill '" + finding.skill() + "' is missing a confidence rating.");
        }
        if (evidenceRequired) {
            if (!StringUtils.hasText(finding.resumeEvidence())) {
                throw malformed("Skill '" + finding.skill() + "' (" + expectedStatus
                        + ") must include supporting resume evidence.");
            }
            if (!grounder.isGroundedExcerpt(finding.resumeEvidence(), sourceResumeText)) {
                throw malformed("Skill '" + finding.skill()
                        + "' cited resume evidence that could not be grounded in the uploaded resume text.");
            }
        }
    }

    private void requireNonNullList(List<?> list, String fieldName) {
        if (list == null) {
            throw malformed("Required list field '" + fieldName + "' was null.");
        }
    }

    private AiException malformed(String detail) {
        return new AiException(AiFailureReason.MALFORMED_OUTPUT, detail, false);
    }
}
