package com.hirelens.agent.reviewer;

import com.hirelens.agent.core.FitVerdict;
import com.hirelens.agent.core.ResumeEvidenceItem;
import java.util.List;

public record HiringManagerReport(
        int overallFitScore,
        FitVerdict verdict,
        String responsibilityFitSummary,
        String ownershipAndAutonomyAssessment,
        String deliveryTrackRecordSummary,
        String businessImpactSummary,
        List<String> interviewFocusAreas,
        List<String> keyStrengths,
        List<String> keyConcernsAndGaps,
        List<ResumeEvidenceItem> resumeEvidence,
        List<String> missingOrInsufficientEvidence,
        List<String> actionableRecommendations,
        int confidenceScore,
        String evaluationExplanation) {
}
