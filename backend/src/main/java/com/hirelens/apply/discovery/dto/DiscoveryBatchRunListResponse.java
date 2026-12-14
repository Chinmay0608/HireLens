package com.hirelens.apply.discovery.dto;

import com.hirelens.apply.discovery.model.DiscoveryBatchRun;
import com.hirelens.apply.discovery.model.DiscoveryBatchRun.BatchRunStatus;
import java.time.Instant;
import java.util.List;

public record DiscoveryBatchRunListResponse(
        long activeDiscoveredJobsCount,
        DiscoveryBatchRunSummary latestRun,
        List<DiscoveryBatchRunSummary> items,
        long totalCount,
        int page,
        int size,
        boolean hasMore) {

    public record DiscoveryBatchRunSummary(
            String id,
            String batchId,
            String schemaVersion,
            String workerId,
            String sourceSystem,
            String sourceCommit,
            Instant startedAt,
            Instant completedAt,
            Instant receivedAt,
            int companiesScanned,
            int companiesSkippedDormant,
            int rawPostingsFetched,
            int normalizedPostingsEmitted,
            int providerErrorCount,
            int insertedCount,
            int updatedCount,
            int deduplicatedCount,
            int rejectedValidationCount,
            BatchRunStatus status) {

        public static DiscoveryBatchRunSummary from(DiscoveryBatchRun run) {
            return new DiscoveryBatchRunSummary(
                    run.getId(),
                    run.getBatchId(),
                    run.getSchemaVersion(),
                    run.getWorkerId(),
                    run.getSourceSystem(),
                    run.getSourceCommit(),
                    run.getStartedAt(),
                    run.getCompletedAt(),
                    run.getReceivedAt(),
                    run.getCompaniesScanned(),
                    run.getCompaniesSkippedDormant(),
                    run.getRawPostingsFetched(),
                    run.getNormalizedPostingsEmitted(),
                    run.getProviderErrorCount(),
                    run.getInsertedCount(),
                    run.getUpdatedCount(),
                    run.getDeduplicatedCount(),
                    run.getRejectedValidationCount(),
                    run.getStatus());
        }
    }
}
