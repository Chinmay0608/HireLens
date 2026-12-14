package com.hirelens.analysis.dto;

import com.hirelens.agent.core.FitVerdict;
import com.hirelens.analysis.model.AgentExecutionRecord;
import com.hirelens.analysis.model.Analysis;
import com.hirelens.analysis.model.AnalysisStatus;
import com.hirelens.analysis.model.FinalHiringReport;
import java.time.Instant;
import java.util.Map;

public record AnalysisStatusResponse(
        String id,
        String executionMode,
        AnalysisStatus analysisStatus,
        boolean terminal,
        int lastEventSequence,
        Map<String, AgentExecutionRecord> agentExecutions,
        Integer weightedScore,
        FitVerdict fitClassification,
        boolean provisional,
        String failureReason,
        Instant createdAt,
        Instant completedAt) {

    public static AnalysisStatusResponse from(Analysis analysis) {
        FinalHiringReport finalReport = analysis.getFinalHiringReport();
        AnalysisStatus status = analysis.getAnalysisStatus();
        return new AnalysisStatusResponse(
                analysis.getId(),
                analysis.getExecutionMode(),
                status,
                status != null && status.isTerminal(),
                analysis.getLastEventSequence(),
                analysis.getAgentExecutions(),
                finalReport != null ? finalReport.weightedScore() : null,
                finalReport != null ? finalReport.fitClassification() : null,
                finalReport != null && finalReport.provisional(),
                analysis.getFailureReason(),
                analysis.getCreatedAt(),
                analysis.getCompletedAt());
    }
}
