package com.hirelens.analysis.model;

import com.hirelens.agent.core.AgentType;
import com.hirelens.agent.core.FitVerdict;
import com.hirelens.ai.AiExecutionMetadata;
import java.time.Instant;

public record AgentExecutionRecord(
        AgentType agentType,
        AgentExecutionStatus status,
        boolean critical,
        Instant startedAt,
        Instant completedAt,
        Long durationMs,
        Integer score,
        FitVerdict verdict,
        Integer confidenceScore,
        String errorCode,
        String errorMessage,
        AiExecutionMetadata modelMetadata) {

    public static AgentExecutionRecord pending(AgentType agentType, boolean critical) {
        return new AgentExecutionRecord(
                agentType, AgentExecutionStatus.PENDING, critical,
                null, null, null, null, null, null, null, null, null);
    }

    public static AgentExecutionRecord running(AgentType agentType, boolean critical, Instant startedAt) {
        return new AgentExecutionRecord(
                agentType, AgentExecutionStatus.RUNNING, critical,
                startedAt, null, null, null, null, null, null, null, null);
    }

    public static AgentExecutionRecord completed(
            AgentType agentType,
            boolean critical,
            Instant startedAt,
            Instant completedAt,
            long durationMs,
            int score,
            FitVerdict verdict,
            int confidenceScore,
            AiExecutionMetadata modelMetadata) {
        return new AgentExecutionRecord(
                agentType, AgentExecutionStatus.COMPLETED, critical,
                startedAt, completedAt, durationMs, score, verdict, confidenceScore,
                null, null, modelMetadata);
    }

    public static AgentExecutionRecord failed(
            AgentType agentType,
            boolean critical,
            Instant startedAt,
            Instant completedAt,
            long durationMs,
            String errorCode,
            String errorMessage) {
        return new AgentExecutionRecord(
                agentType, AgentExecutionStatus.FAILED, critical,
                startedAt, completedAt, durationMs, null, null, null,
                errorCode, errorMessage, null);
    }
}
