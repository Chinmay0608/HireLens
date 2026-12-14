package com.hirelens.agent.reviewer;

import com.hirelens.agent.core.FitVerdict;
import com.hirelens.agent.core.ResumeEvidenceItem;
import java.util.List;

public record RecruiterReport(
        int overallFitScore,
        FitVerdict verdict,
        int presentationScore,
        ScreeningSuitability screeningSuitability,
        String readabilityAssessment,
        String roleAlignmentSummary,
        String experienceRelevanceSummary,
        String firstImpressionNotes,
        List<String> keyStrengths,
        List<String> keyConcernsAndGaps,
        List<ResumeEvidenceItem> resumeEvidence,
        List<String> missingOrInsufficientEvidence,
        List<String> actionableRecommendations,
        int confidenceScore,
        String evaluationExplanation) {

    public enum ScreeningSuitability {
        ADVANCE,
        BORDERLINE,
        HOLD
    }
}
