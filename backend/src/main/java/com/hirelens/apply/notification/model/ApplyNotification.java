package com.hirelens.apply.notification.model;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.index.CompoundIndexes;
import org.springframework.data.mongodb.core.mapping.Document;

/**
 * Deduplicated in-app digest notification persisted with a 30-day TTL and a unique compound index
 * on {@code (ownerId, dedupKey)}. Explicitly separates verified {@code >= ₹10 LPA} matches from
 * {@code RANGE_OVERLAPS_MINIMUM} and {@code UNDISCLOSED} manual-review matches.
 */
@Document(collection = "apply_notifications")
@CompoundIndexes({
    @CompoundIndex(
            name = "idx_apply_notifications_owner_dedup_unique",
            def = "{'ownerId': 1, 'dedupKey': 1}",
            unique = true),
    @CompoundIndex(
            name = "idx_apply_notifications_owner_created",
            def = "{'ownerId': 1, 'createdAt': -1}")
})
public class ApplyNotification {

    @Id
    private String id;

    private String ownerId;
    private String dedupKey;
    private String type;
    private String title;
    private String summary;
    private String batchId;
    private String digestDate;

    private int verifiedAtOrAboveMinCount;
    private int rangeOverlapsMinCount;
    private int undisclosedManualReviewCount;

    private List<String> includedJobIds = new ArrayList<>();
    private List<DigestJobHighlight> topHighlights = new ArrayList<>();

    private boolean read;
    private Instant readAt;
    private Instant createdAt;
    private Instant expiresAt;

    public record DigestJobHighlight(
            String jobId,
            String company,
            String title,
            int fitScore,
            String salaryClassification) {
    }

    public ApplyNotification() {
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

    public String getDedupKey() {
        return dedupKey;
    }

    public void setDedupKey(String dedupKey) {
        this.dedupKey = dedupKey;
    }

    public String getType() {
        return type;
    }

    public void setType(String type) {
        this.type = type;
    }

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public String getSummary() {
        return summary;
    }

    public void setSummary(String summary) {
        this.summary = summary;
    }

    public String getBatchId() {
        return batchId;
    }

    public void setBatchId(String batchId) {
        this.batchId = batchId;
    }

    public String getDigestDate() {
        return digestDate;
    }

    public void setDigestDate(String digestDate) {
        this.digestDate = digestDate;
    }

    public int getVerifiedAtOrAboveMinCount() {
        return verifiedAtOrAboveMinCount;
    }

    public void setVerifiedAtOrAboveMinCount(int verifiedAtOrAboveMinCount) {
        this.verifiedAtOrAboveMinCount = verifiedAtOrAboveMinCount;
    }

    public int getRangeOverlapsMinCount() {
        return rangeOverlapsMinCount;
    }

    public void setRangeOverlapsMinCount(int rangeOverlapsMinCount) {
        this.rangeOverlapsMinCount = rangeOverlapsMinCount;
    }

    public int getUndisclosedManualReviewCount() {
        return undisclosedManualReviewCount;
    }

    public void setUndisclosedManualReviewCount(int undisclosedManualReviewCount) {
        this.undisclosedManualReviewCount = undisclosedManualReviewCount;
    }

    public List<String> getIncludedJobIds() {
        return includedJobIds;
    }

    public void setIncludedJobIds(List<String> includedJobIds) {
        this.includedJobIds = includedJobIds == null ? new ArrayList<>() : new ArrayList<>(includedJobIds);
    }

    public List<DigestJobHighlight> getTopHighlights() {
        return topHighlights;
    }

    public void setTopHighlights(List<DigestJobHighlight> topHighlights) {
        this.topHighlights = topHighlights == null ? new ArrayList<>() : new ArrayList<>(topHighlights);
    }

    public boolean isRead() {
        return read;
    }

    public void setRead(boolean read) {
        this.read = read;
    }

    public Instant getReadAt() {
        return readAt;
    }

    public void setReadAt(Instant readAt) {
        this.readAt = readAt;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(Instant createdAt) {
        this.createdAt = createdAt;
    }

    public Instant getExpiresAt() {
        return expiresAt;
    }

    public void setExpiresAt(Instant expiresAt) {
        this.expiresAt = expiresAt;
    }
}
