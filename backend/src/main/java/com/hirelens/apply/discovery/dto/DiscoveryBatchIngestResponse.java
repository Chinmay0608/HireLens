package com.hirelens.apply.discovery.dto;

import com.hirelens.apply.discovery.model.DiscoveryBatchRun;
import com.hirelens.apply.discovery.model.DiscoveryBatchRun.BatchRunStatus;

public record DiscoveryBatchIngestResponse(
        String batchId,
        boolean idempotentReplay,
        int insertedCount,
        int updatedCount,
        int deduplicatedCount,
        int rejectedValidationCount,
        int evaluationTriggeredForUsers,
        BatchRunStatus status) {

    public static DiscoveryBatchIngestResponse from(DiscoveryBatchRun run, boolean idempotentReplay) {
        return from(run, idempotentReplay, 0);
    }

    public static DiscoveryBatchIngestResponse from(
            DiscoveryBatchRun run, boolean idempotentReplay, int evaluationTriggeredForUsers) {
        return new DiscoveryBatchIngestResponse(
                run.getBatchId(),
                idempotentReplay,
                run.getInsertedCount(),
                run.getUpdatedCount(),
                run.getDeduplicatedCount(),
                run.getRejectedValidationCount(),
                evaluationTriggeredForUsers,
                run.getStatus());
    }
}
