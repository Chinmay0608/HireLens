package com.hirelens.agent.reviewer;

import com.hirelens.agent.core.FitVerdict;
import com.hirelens.agent.core.ResumeEvidenceItem;
import java.util.List;

public record CompetitiveBenchmarkReport(
        int overallFitScore,
        FitVerdict verdict,
        List<String> roleExpectationsBaseline,
        String candidateStandingSummary,
        List<String> keyDifferentiators,
        List<String> competitiveGaps,
        List<String> explicitAssumptionsAndEstimates,
        String benchmarkDisclaimer,
        List<String> keyStrengths,
        List<String> keyConcernsAndGaps,
        List<ResumeEvidenceItem> resumeEvidence,
        List<String> missingOrInsufficientEvidence,
        List<String> actionableRecommendations,
        int confidenceScore,
        String evaluationExplanation) {
}
