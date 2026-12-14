package com.hirelens.apply.discovery.model;

import java.time.Instant;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

/**
 * Audit and idempotency record for each NormalizedJobBatchV1 ingestion batch.
 */
@Document(collection = "discovery_batch_runs")
public class DiscoveryBatchRun {

    public enum BatchRunStatus {
        COMPLETED,
        PARTIAL,
        FAILED
    }

    @Id
    private String id;

    @Indexed(unique = true)
    private String batchId;

    private String schemaVersion;
    private String workerId;
    private String sourceSystem;
    private String sourceCommit;
    private Instant startedAt;
    private Instant completedAt;
    private Instant receivedAt;

    private int companiesScanned;
    private int companiesSkippedDormant;
    private int rawPostingsFetched;
    private int normalizedPostingsEmitted;
    private int providerErrorCount;

    private int insertedCount;
    private int updatedCount;
    private int deduplicatedCount;
    private int rejectedValidationCount;

    private BatchRunStatus status = BatchRunStatus.COMPLETED;

    public DiscoveryBatchRun() {
    }

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public String getBatchId() {
        return batchId;
    }

    public void setBatchId(String batchId) {
        this.batchId = batchId;
    }

    public String getSchemaVersion() {
        return schemaVersion;
    }

    public void setSchemaVersion(String schemaVersion) {
        this.schemaVersion = schemaVersion;
    }

    public String getWorkerId() {
        return workerId;
    }

    public void setWorkerId(String workerId) {
        this.workerId = workerId;
    }

    public String getSourceSystem() {
        return sourceSystem;
    }

    public void setSourceSystem(String sourceSystem) {
        this.sourceSystem = sourceSystem;
    }

    public String getSourceCommit() {
        return sourceCommit;
    }

    public void setSourceCommit(String sourceCommit) {
        this.sourceCommit = sourceCommit;
    }

    public Instant getStartedAt() {
        return startedAt;
    }

    public void setStartedAt(Instant startedAt) {
        this.startedAt = startedAt;
    }

    public Instant getCompletedAt() {
        return completedAt;
    }

    public void setCompletedAt(Instant completedAt) {
        this.completedAt = completedAt;
    }

    public Instant getReceivedAt() {
        return receivedAt;
    }

    public void setReceivedAt(Instant receivedAt) {
        this.receivedAt = receivedAt;
    }

    public int getCompaniesScanned() {
        return companiesScanned;
    }

    public void setCompaniesScanned(int companiesScanned) {
        this.companiesScanned = companiesScanned;
    }

    public int getCompaniesSkippedDormant() {
        return companiesSkippedDormant;
    }

    public void setCompaniesSkippedDormant(int companiesSkippedDormant) {
        this.companiesSkippedDormant = companiesSkippedDormant;
    }

    public int getRawPostingsFetched() {
        return rawPostingsFetched;
    }

    public void setRawPostingsFetched(int rawPostingsFetched) {
        this.rawPostingsFetched = rawPostingsFetched;
    }

    public int getNormalizedPostingsEmitted() {
        return normalizedPostingsEmitted;
    }

    public void setNormalizedPostingsEmitted(int normalizedPostingsEmitted) {
        this.normalizedPostingsEmitted = normalizedPostingsEmitted;
    }

    public int getProviderErrorCount() {
        return providerErrorCount;
    }

    public void setProviderErrorCount(int providerErrorCount) {
        this.providerErrorCount = providerErrorCount;
    }

    public int getInsertedCount() {
        return insertedCount;
    }

    public void setInsertedCount(int insertedCount) {
        this.insertedCount = insertedCount;
    }

    public int getUpdatedCount() {
        return updatedCount;
    }

    public void setUpdatedCount(int updatedCount) {
        this.updatedCount = updatedCount;
    }

    public int getDeduplicatedCount() {
        return deduplicatedCount;
    }

    public void setDeduplicatedCount(int deduplicatedCount) {
        this.deduplicatedCount = deduplicatedCount;
    }

    public int getRejectedValidationCount() {
        return rejectedValidationCount;
    }

    public void setRejectedValidationCount(int rejectedValidationCount) {
        this.rejectedValidationCount = rejectedValidationCount;
    }

    public BatchRunStatus getStatus() {
        return status;
    }

    public void setStatus(BatchRunStatus status) {
        this.status = status;
    }
}
