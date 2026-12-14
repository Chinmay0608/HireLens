package com.hirelens.limits.model;

import java.time.Instant;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

/**
 * Append-only durable per-user, per-UTC-day usage counter for AI analyses and Resume Fixer
 * sessions. Never deleted when a user deletes resumes, analyses, or fixer sessions (including
 * cascade=true), preventing quota reset bypasses while storing zero resume PII.
 */
@Document(collection = "daily_usage_counters")
public class DailyUsageCounter {

    @Id
    private String id;
    private String ownerId;
    private String utcDate;
    private long analysisCount;
    private long fixerSessionCount;
    private long applyAiDraftCount;
    private Instant updatedAt;

    public DailyUsageCounter() {
    }

    public DailyUsageCounter(
            String id,
            String ownerId,
            String utcDate,
            long analysisCount,
            long fixerSessionCount,
            Instant updatedAt) {
        this.id = id;
        this.ownerId = ownerId;
        this.utcDate = utcDate;
        this.analysisCount = analysisCount;
        this.fixerSessionCount = fixerSessionCount;
        this.updatedAt = updatedAt;
    }

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public String getOwnerId() {
        return ownerId;
    }

    public void setOwnerId(String ownerId) {
        this.ownerId = ownerId;
    }

    public String getUtcDate() {
        return utcDate;
    }

    public void setUtcDate(String utcDate) {
        this.utcDate = utcDate;
    }

    public long getAnalysisCount() {
        return analysisCount;
    }

    public void setAnalysisCount(long analysisCount) {
        this.analysisCount = analysisCount;
    }

    public long getFixerSessionCount() {
        return fixerSessionCount;
    }

    public void setFixerSessionCount(long fixerSessionCount) {
        this.fixerSessionCount = fixerSessionCount;
    }

    public long getApplyAiDraftCount() {
        return applyAiDraftCount;
    }

    public void setApplyAiDraftCount(long applyAiDraftCount) {
        this.applyAiDraftCount = applyAiDraftCount;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(Instant updatedAt) {
        this.updatedAt = updatedAt;
    }
}
