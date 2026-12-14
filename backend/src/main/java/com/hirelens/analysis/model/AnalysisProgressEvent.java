package com.hirelens.analysis.model;

import com.hirelens.agent.core.AgentType;
import java.time.Instant;

public record AnalysisProgressEvent(
        String eventId,
        int sequence,
        String eventType,
        String analysisId,
        AnalysisStatus analysisStatus,
        AgentType agentType,
        AgentExecutionStatus agentStatus,
        Integer score,
        String message,
        Instant timestamp) {

    public static AnalysisProgressEvent of(
            String analysisId,
            int sequence,
            String eventType,
            AnalysisStatus analysisStatus,
            AgentType agentType,
            AgentExecutionStatus agentStatus,
            Integer score,
            String message) {
        return new AnalysisProgressEvent(
                analysisId + ":" + sequence,
                sequence,
                eventType,
                analysisId,
                analysisStatus,
                agentType,
                agentStatus,
                score,
                message,
                Instant.now());
    }
}
