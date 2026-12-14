package com.hirelens.apply.submission.model;

import java.time.Instant;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.index.CompoundIndexes;
import org.springframework.data.mongodb.core.mapping.Document;

/**
 * Verified, deduplicated proof of submission captured for an explicitly approved
 * {@code ApplicationDraft}. Uniquely indexed by {@code (ownerId, draftId)}.
 */
@Document(collection = "submission_receipts")
@CompoundIndexes({
    @CompoundIndex(
            name = "idx_submission_receipts_owner_draft_unique",
            def = "{'ownerId': 1, 'draftId': 1}",
            unique = true),
    @CompoundIndex(
            name = "idx_submission_receipts_owner_submitted",
            def = "{'ownerId': 1, 'submittedAt': -1}")
})
public class SubmissionReceipt {

    @Id
    private String id;

    private String ownerId;
    private String draftId;
    private String approvalTokenId;
    private int approvedVersion;
    private String approvedContentHash;
    private String canonicalJobFingerprint;
    private String company;
    private String jobTitle;
    private SubmissionChannel channel;
    private String confirmationUrl;
    private String confirmationCode;
    private String confirmationTextSnippet;
    private Instant submittedAt;
    private Instant recordedAt;

    // Post-submission outcome tracking (Phase 9)
    private ApplicationOutcomeStatus outcomeStatus = ApplicationOutcomeStatus.SUBMITTED_AWAITING_RESPONSE;
    private Instant outcomeUpdatedAt;
    private String nextActionDate;
    private String candidateNotes;

    public SubmissionReceipt() {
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

    public String getDraftId() {
        return draftId;
    }

    public void setDraftId(String draftId) {
        this.draftId = draftId;
    }

    public String getApprovalTokenId() {
        return approvalTokenId;
    }

    public void setApprovalTokenId(String approvalTokenId) {
        this.approvalTokenId = approvalTokenId;
    }

    public int getApprovedVersion() {
        return approvedVersion;
    }

    public void setApprovedVersion(int approvedVersion) {
        this.approvedVersion = approvedVersion;
    }

    public String getApprovedContentHash() {
        return approvedContentHash;
    }

    public void setApprovedContentHash(String approvedContentHash) {
        this.approvedContentHash = approvedContentHash;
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

    public SubmissionChannel getChannel() {
        return channel;
    }

    public void setChannel(SubmissionChannel channel) {
        this.channel = channel;
    }

    public String getConfirmationUrl() {
        return confirmationUrl;
    }

    public void setConfirmationUrl(String confirmationUrl) {
        this.confirmationUrl = confirmationUrl;
    }

    public String getConfirmationCode() {
        return confirmationCode;
    }

    public void setConfirmationCode(String confirmationCode) {
        this.confirmationCode = confirmationCode;
    }

    public String getConfirmationTextSnippet() {
        return confirmationTextSnippet;
    }

    public void setConfirmationTextSnippet(String confirmationTextSnippet) {
        this.confirmationTextSnippet = confirmationTextSnippet;
    }

    public Instant getSubmittedAt() {
        return submittedAt;
    }

    public void setSubmittedAt(Instant submittedAt) {
        this.submittedAt = submittedAt;
    }

    public Instant getRecordedAt() {
        return recordedAt;
    }

    public void setRecordedAt(Instant recordedAt) {
        this.recordedAt = recordedAt;
    }

    public ApplicationOutcomeStatus getOutcomeStatus() {
        return outcomeStatus == null ? ApplicationOutcomeStatus.SUBMITTED_AWAITING_RESPONSE : outcomeStatus;
    }

    public void setOutcomeStatus(ApplicationOutcomeStatus outcomeStatus) {
        this.outcomeStatus = outcomeStatus == null
                ? ApplicationOutcomeStatus.SUBMITTED_AWAITING_RESPONSE
                : outcomeStatus;
    }

    public Instant getOutcomeUpdatedAt() {
        return outcomeUpdatedAt;
    }

    public void setOutcomeUpdatedAt(Instant outcomeUpdatedAt) {
        this.outcomeUpdatedAt = outcomeUpdatedAt;
    }

    public String getNextActionDate() {
        return nextActionDate;
    }

    public void setNextActionDate(String nextActionDate) {
        this.nextActionDate = nextActionDate;
    }

    public String getCandidateNotes() {
        return candidateNotes;
    }

    public void setCandidateNotes(String candidateNotes) {
        this.candidateNotes = candidateNotes;
    }
}
