package com.hirelens.agent.reviewer;

import com.hirelens.agent.core.ResumeEvidenceGrounder;
import java.util.List;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

@Component
public class CompetitiveBenchmarkOutputValidator {

    private static final String AGENT_LABEL = "CompetitiveBenchmarkReport";

    /**
     * Guards against fabricated applicant-pool statistics, percentile claims, or invented market figures.
     */
    private static final List<Pattern> FABRICATED_STAT_PATTERNS = List.of(
            Pattern.compile("(?i)\\btop\\s+\\d{1,2}%\\s+of\\s+(applicants|candidates|resumes)\\b"),
            Pattern.compile("(?i)\\b(out\\s+of|among|compared\\s+to)\\s+\\d{2,}\\s+(real\\s+)?(applicants|candidates)\\b"),
            Pattern.compile("(?i)\\b(our|internal|proprietary)\\s+(applicant|candidate)\\s+(pool|database)\\b"),
            Pattern.compile("(?i)\\baccording\\s+to\\s+(recent\\s+)?market\\s+(surveys?|statistics|data)\\b"));

    private final ResumeEvidenceGrounder grounder;

    public CompetitiveBenchmarkOutputValidator(ResumeEvidenceGrounder grounder) {
        this.grounder = grounder;
    }

    public void validate(CompetitiveBenchmarkReport report, String sourceResumeText) {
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

        grounder.requireNonEmptyList(report.roleExpectationsBaseline(), AGENT_LABEL + ".roleExpectationsBaseline");
        grounder.requireText(report.candidateStandingSummary(), AGENT_LABEL + ".candidateStandingSummary");
        grounder.requireNonNullList(report.keyDifferentiators(), AGENT_LABEL + ".keyDifferentiators");
        grounder.requireNonNullList(report.competitiveGaps(), AGENT_LABEL + ".competitiveGaps");
        grounder.requireNonEmptyList(
                report.explicitAssumptionsAndEstimates(), AGENT_LABEL + ".explicitAssumptionsAndEstimates");
        grounder.requireText(report.benchmarkDisclaimer(), AGENT_LABEL + ".benchmarkDisclaimer");

        assertNoFabricatedMarketOrApplicantStats(report.candidateStandingSummary(), "candidateStandingSummary");
        assertNoFabricatedMarketOrApplicantStats(report.evaluationExplanation(), "evaluationExplanation");
        for (String item : report.keyDifferentiators()) {
            assertNoFabricatedMarketOrApplicantStats(item, "keyDifferentiators");
        }
        for (String item : report.competitiveGaps()) {
            assertNoFabricatedMarketOrApplicantStats(item, "competitiveGaps");
        }
    }

    private void assertNoFabricatedMarketOrApplicantStats(String text, String fieldName) {
        if (text == null || text.isBlank()) {
            return;
        }
        for (Pattern pattern : FABRICATED_STAT_PATTERNS) {
            if (pattern.matcher(text).find()) {
                throw grounder.malformed(AGENT_LABEL + "." + fieldName
                        + " appears to contain fabricated applicant-pool or market statistics, which is prohibited.");
            }
        }
    }
}
