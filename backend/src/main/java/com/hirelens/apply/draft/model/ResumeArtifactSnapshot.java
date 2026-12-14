package com.hirelens.apply.draft.model;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * Immutable metadata describing the exact resume artifact bound to an {@link ApplicationDraft}.
 */
public class ResumeArtifactSnapshot {

    private String resumeId;
    private String fixerSessionId;
    private DraftResumeSourceType sourceType;
    private String filename;
    private String mimeType;
    private String artifactSha256;
    private Integer structuralAtsScore;
    private int detectedLinkCount;
    private boolean preservationSafe;
    private List<String> preservationWarnings = new ArrayList<>();
    private Instant snapshotCreatedAt;

    public ResumeArtifactSnapshot() {
    }

    public ResumeArtifactSnapshot(
            String resumeId,
            String fixerSessionId,
            DraftResumeSourceType sourceType,
            String filename,
            String mimeType,
            String artifactSha256,
            Integer structuralAtsScore,
            int detectedLinkCount,
            boolean preservationSafe,
            List<String> preservationWarnings,
            Instant snapshotCreatedAt) {
        this.resumeId = resumeId;
        this.fixerSessionId = fixerSessionId;
        this.sourceType = sourceType;
        this.filename = filename;
        this.mimeType = mimeType;
        this.artifactSha256 = artifactSha256;
        this.structuralAtsScore = structuralAtsScore;
        this.detectedLinkCount = detectedLinkCount;
        this.preservationSafe = preservationSafe;
        this.preservationWarnings = preservationWarnings == null
                ? new ArrayList<>()
                : new ArrayList<>(preservationWarnings);
        this.snapshotCreatedAt = snapshotCreatedAt;
    }

    public String getResumeId() {
        return resumeId;
    }

    public void setResumeId(String resumeId) {
        this.resumeId = resumeId;
    }

    public String getFixerSessionId() {
        return fixerSessionId;
    }

    public void setFixerSessionId(String fixerSessionId) {
        this.fixerSessionId = fixerSessionId;
    }

    public DraftResumeSourceType getSourceType() {
        return sourceType;
    }

    public void setSourceType(DraftResumeSourceType sourceType) {
        this.sourceType = sourceType;
    }

    public String getFilename() {
        return filename;
    }

    public void setFilename(String filename) {
        this.filename = filename;
    }

    public String getMimeType() {
        return mimeType;
    }

    public void setMimeType(String mimeType) {
        this.mimeType = mimeType;
    }

    public String getArtifactSha256() {
        return artifactSha256;
    }

    public void setArtifactSha256(String artifactSha256) {
        this.artifactSha256 = artifactSha256;
    }

    public Integer getStructuralAtsScore() {
        return structuralAtsScore;
    }

    public void setStructuralAtsScore(Integer structuralAtsScore) {
        this.structuralAtsScore = structuralAtsScore;
    }

    public int getDetectedLinkCount() {
        return detectedLinkCount;
    }

    public void setDetectedLinkCount(int detectedLinkCount) {
        this.detectedLinkCount = detectedLinkCount;
    }

    public boolean isPreservationSafe() {
        return preservationSafe;
    }

    public void setPreservationSafe(boolean preservationSafe) {
        this.preservationSafe = preservationSafe;
    }

    public List<String> getPreservationWarnings() {
        return preservationWarnings;
    }

    public void setPreservationWarnings(List<String> preservationWarnings) {
        this.preservationWarnings = preservationWarnings == null
                ? new ArrayList<>()
                : new ArrayList<>(preservationWarnings);
    }

    public Instant getSnapshotCreatedAt() {
        return snapshotCreatedAt;
    }

    public void setSnapshotCreatedAt(Instant snapshotCreatedAt) {
        this.snapshotCreatedAt = snapshotCreatedAt;
    }
}
