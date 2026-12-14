package com.hirelens.analysis.model;

import com.hirelens.agent.core.AgentType;
import com.hirelens.agent.core.FitVerdict;
import java.util.List;
import java.util.Map;

public record FinalHiringReport(
        Integer weightedScore,
        FitVerdict fitClassification,
        String classificationCapReason,
        boolean provisional,
        String provisionalReason,
        boolean quorumMet,
        int minimumQuorumRequired,
        int succeededAgentCount,
        int failedAgentCount,
        List<AgentType> missingAgents,
        List<AgentType> missingCriticalAgents,
        Integer aggregateConfidenceScore,
        ScoringBreakdown scoringBreakdown,
        List<AgentDisagreement> majorDisagreements,
        List<String> topStrengths,
        List<String> topConcernsAndGaps,
        List<String> prioritizedRecommendations,
        String executiveSummary) {

    public record ScoringBreakdown(
            Map<String, Integer> configuredWeights,
            Map<String, Double> effectiveWeightsUsed,
            boolean weightsRenormalized,
            Integer atsStructuralScore,
            Integer atsSemanticScore,
            Integer atsCompositeScore,
            Map<String, Integer> agentScoresIncluded) {
    }

    public record AgentDisagreement(
            String type,
            String highPerspective,
            int highScore,
            String lowPerspective,
            int lowScore,
            int spread,
            String explanation) {
    }
}
