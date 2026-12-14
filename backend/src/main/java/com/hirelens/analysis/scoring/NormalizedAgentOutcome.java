package com.hirelens.analysis.scoring;

import com.hirelens.agent.core.AgentType;
import com.hirelens.agent.core.FitVerdict;
import java.util.List;

/**
 * Uniform normalized view of any succeeded reviewer agent's result used by the deterministic
 * aggregation engine without altering individual agent DTOs.
 */
public record NormalizedAgentOutcome(
        AgentType agentType,
        int score,
        FitVerdict verdict,
        int confidenceScore,
        List<String> strengths,
        List<String> concernsAndGaps,
        List<String> recommendations,
        String summary,
        Integer rawAtsSemanticScore,
        Integer rawAtsStructuralScore) {

    public static NormalizedAgentOutcome standard(
            AgentType agentType,
            int score,
            FitVerdict verdict,
            int confidenceScore,
            List<String> strengths,
            List<String> concernsAndGaps,
            List<String> recommendations,
            String summary) {
        return new NormalizedAgentOutcome(
                agentType,
                score,
                verdict,
                confidenceScore,
                strengths != null ? strengths : List.of(),
                concernsAndGaps != null ? concernsAndGaps : List.of(),
                recommendations != null ? recommendations : List.of(),
                summary,
                null,
                null);
    }
}
