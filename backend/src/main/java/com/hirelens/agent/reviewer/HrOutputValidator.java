package com.hirelens.agent.reviewer;

import com.hirelens.agent.core.ResumeEvidenceGrounder;
import java.util.List;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

@Component
public class HrOutputValidator {

    private static final String AGENT_LABEL = "HrReport";

    /**
     * Guards against inappropriate inference or evaluation of protected personal characteristics.
     */
    private static final List<Pattern> PROTECTED_CHARACTERISTIC_PATTERNS = List.of(
            Pattern.compile("(?i)\\b(likely|appears\\s+to\\s+be|probably|estimated)\\s+(in\\s+their\\s+)?(early|mid|late)?\\s*(\\d{2}s|male|female|young|older|married|single)\\b"),
            Pattern.compile("(?i)\\b(age\\s+group|birth\\s+year|marital\\s+status|family\\s+status|pregnancy|pregnant|maternity\\s+gap|paternity\\s+gap)\\b"),
            Pattern.compile("(?i)\\b(ethnicity|racial\\s+background|religious\\s+affiliation|religion|political\\s+affiliation|sexual\\s+orientation|national\\s+origin|medical\\s+condition|disability\\s+status)\\b"));

    private final ResumeEvidenceGrounder grounder;

    public HrOutputValidator(ResumeEvidenceGrounder grounder) {
        this.grounder = grounder;
    }

    public void validate(HrReport report, String sourceResumeText) {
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

        grounder.requireText(report.professionalismAssessment(), AGENT_LABEL + ".professionalismAssessment");
        grounder.requireText(report.communicationEvidenceSummary(), AGENT_LABEL + ".communicationEvidenceSummary");
        grounder.requireText(report.careerConsistencyAssessment(), AGENT_LABEL + ".careerConsistencyAssessment");
        grounder.requireText(
                report.organizationalSuitabilitySummary(), AGENT_LABEL + ".organizationalSuitabilitySummary");
        grounder.requireNonNullList(report.clarificationTopics(), AGENT_LABEL + ".clarificationTopics");

        assertNoProtectedCharacteristicInference(report.professionalismAssessment(), "professionalismAssessment");
        assertNoProtectedCharacteristicInference(report.communicationEvidenceSummary(), "communicationEvidenceSummary");
        assertNoProtectedCharacteristicInference(report.careerConsistencyAssessment(), "careerConsistencyAssessment");
        assertNoProtectedCharacteristicInference(
                report.organizationalSuitabilitySummary(), "organizationalSuitabilitySummary");
        assertNoProtectedCharacteristicInference(report.evaluationExplanation(), "evaluationExplanation");
        for (String item : report.keyConcernsAndGaps()) {
            assertNoProtectedCharacteristicInference(item, "keyConcernsAndGaps");
        }
        for (String item : report.clarificationTopics()) {
            assertNoProtectedCharacteristicInference(item, "clarificationTopics");
        }
    }

    private void assertNoProtectedCharacteristicInference(String text, String fieldName) {
        if (text == null || text.isBlank()) {
            return;
        }
        for (Pattern pattern : PROTECTED_CHARACTERISTIC_PATTERNS) {
            if (pattern.matcher(text).find()) {
                throw grounder.malformed(AGENT_LABEL + "." + fieldName
                        + " contains prohibited inference or reference to protected personal characteristics.");
            }
        }
    }
}
