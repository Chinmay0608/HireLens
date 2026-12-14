package com.hirelens.agent.reviewer;

import com.hirelens.agent.core.FitVerdict;
import com.hirelens.agent.core.ResumeEvidenceItem;
import java.util.List;

public record HrReport(
        int overallFitScore,
        FitVerdict verdict,
        String professionalismAssessment,
        String communicationEvidenceSummary,
        String careerConsistencyAssessment,
        String organizationalSuitabilitySummary,
        List<String> clarificationTopics,
        List<String> keyStrengths,
        List<String> keyConcernsAndGaps,
        List<ResumeEvidenceItem> resumeEvidence,
        List<String> missingOrInsufficientEvidence,
        List<String> actionableRecommendations,
        int confidenceScore,
        String evaluationExplanation) {
}
