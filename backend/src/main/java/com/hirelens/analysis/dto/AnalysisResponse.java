package com.hirelens.analysis.dto;

import com.hirelens.agent.reviewer.AtsGatekeeperReport;
import com.hirelens.ai.AiExecutionMetadata;
import com.hirelens.analysis.model.AgentExecutionRecord;
import com.hirelens.analysis.model.Analysis;
import com.hirelens.analysis.model.AnalysisStatus;
import com.hirelens.analysis.model.FinalHiringReport;
import java.time.Instant;
import java.util.Map;

public record AnalysisResponse(
        String id,
        String resumeId,
        String resumeFileName,
        boolean resumeDeleted,
        String jobTitle,
        String jobDescription,
        AnalysisStatus analysisStatus,
        AtsGatekeeperReport atsGatekeeperReport,
        AiExecutionMetadata modelMetadata,
        Instant createdAt,
        Instant completedAt,
        String executionMode,
        String seniorityLevel,
        int lastEventSequence,
        Map<String, AgentExecutionRecord> agentExecutions,
        Map<String, Object> agentReports,
        FinalHiringReport finalHiringReport,
        String failureReason,
        String streamUrl,
        String statusUrl) {

    public static AnalysisResponse from(Analysis analysis) {
        String id = analysis.getId();
        return new AnalysisResponse(
                id,
                analysis.getResumeId(),
                analysis.getResumeFileName(),
                analysis.isResumeDeleted(),
                analysis.getJobTitle(),
                analysis.getJobDescription(),
                analysis.getAnalysisStatus(),
                analysis.getAtsGatekeeperReport(),
                analysis.getModelMetadata(),
                analysis.getCreatedAt(),
                analysis.getCompletedAt(),
                analysis.getExecutionMode(),
                analysis.getSeniorityLevel(),
                analysis.getLastEventSequence(),
                analysis.getAgentExecutions(),
                analysis.getAgentReports(),
                analysis.getFinalHiringReport(),
                analysis.getFailureReason(),
                id != null ? "/api/v1/analyses/" + id + "/stream" : null,
                id != null ? "/api/v1/analyses/" + id + "/status" : null);
    }
}
