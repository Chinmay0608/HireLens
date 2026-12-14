package com.hirelens.analysis.dto;

import com.hirelens.agent.reviewer.AtsGatekeeperReport;
import com.hirelens.analysis.model.Analysis;
import com.hirelens.analysis.model.AnalysisStatus;
import com.hirelens.analysis.model.FinalHiringReport;
import java.time.Instant;
import java.util.List;

public record AnalysisSummaryResponse(
        String id,
        String resumeId,
        String resumeFileName,
        boolean resumeDeleted,
        String jobTitle,
        AnalysisStatus analysisStatus,
        Integer alignmentScore,
        String verdict,
        String modelName,
        Instant createdAt,
        Instant completedAt,
        String executionMode,
        boolean provisional,
        Integer succeededAgentCount) {

    public static AnalysisSummaryResponse from(Analysis analysis) {
        FinalHiringReport finalReport = analysis.getFinalHiringReport();
        AtsGatekeeperReport.OverallAssessment atsOverall =
                analysis.getAtsGatekeeperReport() != null
                        ? analysis.getAtsGatekeeperReport().overallAssessment()
                        : null;

        Integer score = finalReport != null && finalReport.weightedScore() != null
                ? finalReport.weightedScore()
                : (atsOverall != null ? atsOverall.alignmentScore() : null);

        String verdict = finalReport != null && finalReport.fitClassification() != null
                ? finalReport.fitClassification().name()
                : (atsOverall != null && atsOverall.verdict() != null ? atsOverall.verdict().name() : null);

        boolean provisional = (finalReport != null && finalReport.provisional())
                || analysis.getAnalysisStatus() == AnalysisStatus.PROVISIONAL;

        Integer succeededCount = finalReport != null
                ? Integer.valueOf(finalReport.succeededAgentCount())
                : (Analysis.MODE_SINGLE_AGENT.equals(analysis.getExecutionMode()) && atsOverall != null ? 1 : null);

        return new AnalysisSummaryResponse(
                analysis.getId(),
                analysis.getResumeId(),
                analysis.getResumeFileName(),
                analysis.isResumeDeleted(),
                analysis.getJobTitle(),
                analysis.getAnalysisStatus(),
                score,
                verdict,
                analysis.getModelMetadata() != null ? analysis.getModelMetadata().modelName() : null,
                analysis.getCreatedAt(),
                analysis.getCompletedAt(),
                analysis.getExecutionMode(),
                provisional,
                succeededCount);
    }

    public record AnalysisListResponse(
            List<AnalysisSummaryResponse> items,
            long totalCount,
            int page,
            int size,
            boolean hasMore) {

        public AnalysisListResponse(List<AnalysisSummaryResponse> items, int totalCount) {
            this(items, totalCount, 0, Math.max(1, items.size()), false);
        }
    }
}
