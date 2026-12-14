package com.hirelens.analysis.scoring;

import com.hirelens.agent.core.AgentType;
import com.hirelens.agent.core.FitVerdict;
import com.hirelens.agent.reviewer.AtsGatekeeperReport;
import com.hirelens.agent.reviewer.AtsGatekeeperReport.ConfidenceLevel;
import com.hirelens.agent.reviewer.AtsGatekeeperReport.SkillFinding;
import com.hirelens.config.OrchestrationProperties;
import com.hirelens.resume.model.StructuralAtsReport;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Component;

/**
 * Normalizes Phase 3 ATS Gatekeeper output into a uniform score/verdict/confidence view for
 * deterministic weighted aggregation, blending structural ATS (35%) with Gemini semantic ATS (65%).
 */
@Component
public class AtsOutcomeNormalizer {

    private final OrchestrationProperties properties;

    public AtsOutcomeNormalizer(OrchestrationProperties properties) {
        this.properties = properties;
    }

    public NormalizedAgentOutcome normalize(
            AtsGatekeeperReport report, StructuralAtsReport structuralReport) {
        int semanticScore = report.overallAssessment().alignmentScore();
        Integer structuralScore = structuralReport != null ? structuralReport.structuralScore() : null;

        int compositeScore;
        if (structuralScore != null) {
            double blended = (properties.getAtsStructuralWeight() * structuralScore)
                    + (properties.getAtsSemanticWeight() * semanticScore);
            compositeScore = (int) Math.round(Math.max(0.0, Math.min(100.0, blended)));
        } else {
            compositeScore = semanticScore;
        }

        FitVerdict verdict = mapVerdict(report.overallAssessment().verdict());
        int derivedConfidence = deriveConfidenceScore(report);

        return new NormalizedAgentOutcome(
                AgentType.ATS_GATEKEEPER,
                compositeScore,
                verdict,
                derivedConfidence,
                report.strengths() != null ? report.strengths() : List.of(),
                report.improvementAreas() != null ? report.improvementAreas() : List.of(),
                report.recommendations() != null ? report.recommendations() : List.of(),
                report.overallAssessment().summary(),
                semanticScore,
                structuralScore);
    }

    private FitVerdict mapVerdict(AtsGatekeeperReport.FitVerdict atsVerdict) {
        if (atsVerdict == null) {
            return FitVerdict.PARTIAL_MATCH;
        }
        return switch (atsVerdict) {
            case STRONG_FIT -> FitVerdict.STRONG_MATCH;
            case MODERATE_FIT -> FitVerdict.GOOD_MATCH;
            case PARTIAL_FIT -> FitVerdict.PARTIAL_MATCH;
            case WEAK_FIT -> FitVerdict.WEAK_MATCH;
        };
    }

    private int deriveConfidenceScore(AtsGatekeeperReport report) {
        List<SkillFinding> allFindings = new ArrayList<>();
        if (report.matchedSkills() != null) {
            allFindings.addAll(report.matchedSkills());
        }
        if (report.partiallyMatchedSkills() != null) {
            allFindings.addAll(report.partiallyMatchedSkills());
        }
        if (report.missingSkills() != null) {
            allFindings.addAll(report.missingSkills());
        }
        if (allFindings.isEmpty()) {
            return 75;
        }
        double sum = 0;
        for (SkillFinding f : allFindings) {
            ConfidenceLevel level = f.confidence();
            if (level == ConfidenceLevel.HIGH) {
                sum += 90;
            } else if (level == ConfidenceLevel.MEDIUM) {
                sum += 72;
            } else {
                sum += 50;
            }
        }
        return (int) Math.round(sum / allFindings.size());
    }
}
