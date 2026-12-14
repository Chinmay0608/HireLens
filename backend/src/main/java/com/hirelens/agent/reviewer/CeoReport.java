package com.hirelens.agent.reviewer;

import com.hirelens.agent.core.FitVerdict;
import com.hirelens.agent.core.ResumeEvidenceItem;
import java.util.List;

public record CeoReport(
        int overallFitScore,
        FitVerdict verdict,
        String strategicValueAssessment,
        String measurableImpactSummary,
        String ownershipAndInitiativeAssessment,
        String businessPriorityAlignmentSummary,
        List<String> executiveReadinessSignals,
        List<String> keyStrengths,
        List<String> keyConcernsAndGaps,
        List<ResumeEvidenceItem> resumeEvidence,
        List<String> missingOrInsufficientEvidence,
        List<String> actionableRecommendations,
        int confidenceScore,
        String evaluationExplanation) {
}
