package com.hirelens.agent.reviewer;

import com.hirelens.agent.core.FitVerdict;
import com.hirelens.agent.core.ResumeEvidenceItem;
import java.util.List;

public record TechnicalLeadReport(
        int overallFitScore,
        FitVerdict verdict,
        int technicalDepthScore,
        String architectureAndDesignAssessment,
        String engineeringPracticesAssessment,
        List<VerifiedTechnology> verifiedTechnologies,
        List<String> technicalRisksOrGaps,
        List<String> keyStrengths,
        List<String> keyConcernsAndGaps,
        List<ResumeEvidenceItem> resumeEvidence,
        List<String> missingOrInsufficientEvidence,
        List<String> actionableRecommendations,
        int confidenceScore,
        String evaluationExplanation) {

    public enum DepthLevel {
        DEEP,
        WORKING,
        MENTIONED_ONLY
    }

    public record VerifiedTechnology(
            String technology,
            DepthLevel depthLevel,
            String resumeEvidence) {
    }
}
