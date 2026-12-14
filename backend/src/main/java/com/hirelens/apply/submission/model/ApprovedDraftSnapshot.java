package com.hirelens.apply.submission.model;

import com.hirelens.apply.draft.model.DraftQuestionAnswer;
import com.hirelens.apply.draft.model.ResumeArtifactSnapshot;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.index.CompoundIndexes;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

/**
 * Immutable cryptographic approval snapshot of a specific {@code ApplicationDraft} version and
 * contentHash. Any subsequent mutation to the draft revokes this snapshot.
 */
@Document(collection = "approved_draft_snapshots")
@CompoundIndexes({
    @CompoundIndex(
            name = "idx_approved_snapshots_owner_draft_version",
            def = "{'ownerId': 1, 'draftId': 1, 'version': -1}")
})
public class ApprovedDraftSnapshot {

    @Id
    private String id;

    @Indexed(unique = true)
    private String approvalTokenId;

    private String ownerId;
    private String draftId;
    private int version;
    private String contentHash;
    private String canonicalJobFingerprint;
    private String company;
    private String jobTitle;
    private String canonicalApplyUrl;

    private ResumeArtifactSnapshot resumeSnapshot;
    private List<DraftQuestionAnswer> approvedQuestionAnswers = new ArrayList<>();

    private Instant approvedAt;
    private Instant revokedAt;
    private String revocationReason;

    public ApprovedDraftSnapshot() {
    }

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public String getApprovalTokenId() {
        return approvalTokenId;
    }

    public void setApprovalTokenId(String approvalTokenId) {
        this.approvalTokenId = approvalTokenId;
    }

    public String getOwnerId() {
        return ownerId;
    }

    public void setOwnerId(String ownerId) {
        this.ownerId = ownerId;
    }

    public String getDraftId() {
        return draftId;
    }

    public void setDraftId(String draftId) {
        this.draftId = draftId;
    }

    public int getVersion() {
        return version;
    }

    public void setVersion(int version) {
        this.version = version;
    }

    public String getContentHash() {
        return contentHash;
    }

    public void setContentHash(String contentHash) {
        this.contentHash = contentHash;
    }

    public String getCanonicalJobFingerprint() {
        return canonicalJobFingerprint;
    }

    public void setCanonicalJobFingerprint(String canonicalJobFingerprint) {
        this.canonicalJobFingerprint = canonicalJobFingerprint;
    }

    public String getCompany() {
        return company;
    }

    public void setCompany(String company) {
        this.company = company;
    }

    public String getJobTitle() {
        return jobTitle;
    }

    public void setJobTitle(String jobTitle) {
        this.jobTitle = jobTitle;
    }

    public String getCanonicalApplyUrl() {
        return canonicalApplyUrl;
    }

    public void setCanonicalApplyUrl(String canonicalApplyUrl) {
        this.canonicalApplyUrl = canonicalApplyUrl;
    }

    public ResumeArtifactSnapshot getResumeSnapshot() {
        return resumeSnapshot;
    }

    public void setResumeSnapshot(ResumeArtifactSnapshot resumeSnapshot) {
        this.resumeSnapshot = resumeSnapshot;
    }

    public List<DraftQuestionAnswer> getApprovedQuestionAnswers() {
        return approvedQuestionAnswers;
    }

    public void setApprovedQuestionAnswers(List<DraftQuestionAnswer> approvedQuestionAnswers) {
        this.approvedQuestionAnswers = approvedQuestionAnswers == null
                ? new ArrayList<>()
                : new ArrayList<>(approvedQuestionAnswers);
    }

    public Instant getApprovedAt() {
        return approvedAt;
    }

    public void setApprovedAt(Instant approvedAt) {
        this.approvedAt = approvedAt;
    }

    public Instant getRevokedAt() {
        return revokedAt;
    }

    public void setRevokedAt(Instant revokedAt) {
        this.revokedAt = revokedAt;
    }

    public String getRevocationReason() {
        return revocationReason;
    }

    public void setRevocationReason(String revocationReason) {
        this.revocationReason = revocationReason;
    }

    public boolean isRevoked() {
        return revokedAt != null;
    }
}
