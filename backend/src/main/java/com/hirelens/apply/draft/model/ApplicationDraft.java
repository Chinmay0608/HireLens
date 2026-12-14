package com.hirelens.apply.draft.model;

import com.hirelens.apply.profile.model.SensitivityLevel;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.index.CompoundIndexes;
import org.springframework.data.mongodb.core.mapping.Document;

/**
 * Per-user application preparation draft bound to a canonical discovered job posting and an
 * immutable resume deliverable snapshot. Uniquely indexed by {@code (ownerId, canonicalJobFingerprint)}
 * so a candidate never creates duplicate drafts for the same canonical posting.
 */
@Document(collection = "application_drafts")
@CompoundIndexes({
    @CompoundIndex(
            name = "idx_application_drafts_owner_fingerprint_unique",
            def = "{'ownerId': 1, 'canonicalJobFingerprint': 1}",
            unique = true),
    @CompoundIndex(
            name = "idx_application_drafts_owner_status_updated",
            def = "{'ownerId': 1, 'workflowStatus': 1, 'updatedAt': -1}")
})
public class ApplicationDraft {

    @Id
    private String id;

    private String ownerId;
    private String jobId;
    private String canonicalJobFingerprint;
    private String company;
    private String jobTitle;
    private String canonicalApplyUrl;

    private DraftWorkflowStatus workflowStatus = DraftWorkflowStatus.PREPARING;
    private int version = 1;
    private String contentHash;

    private ResumeArtifactSnapshot resumeSnapshot;

    /**
     * Exact immutable deliverable PDF/DOCX bytes matching {@code resumeSnapshot.artifactSha256}.
     * Excluded from list projections and never serialized into JSON API responses.
     */
    private byte[] resumeArtifactBytes;

    /**
     * Canonical answer map retained for backward compatibility.
     */
    private Map<String, String> canonicalAnswers = new LinkedHashMap<>();

    /**
     * Structured ATS screening questions and their mapped/drafted/confirmed answers (Phase 6).
     */
    private List<DraftQuestionAnswer> questionAnswers = new ArrayList<>();

    /**
     * Deterministic blocking reasons preventing this draft from entering READY_FOR_REVIEW.
     */
    private List<String> reviewBlockers = new ArrayList<>();

    private String activeApprovalTokenId;
    private Integer approvedVersion;
    private String approvedContentHash;
    private String lastSubmissionError;
    private String manualActionReason;

    private Instant createdAt;
    private Instant updatedAt;

    public ApplicationDraft() {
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

    public String getJobId() {
        return jobId;
    }

    public void setJobId(String jobId) {
        this.jobId = jobId;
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

    public DraftWorkflowStatus getWorkflowStatus() {
        return workflowStatus;
    }

    public void setWorkflowStatus(DraftWorkflowStatus workflowStatus) {
        this.workflowStatus = workflowStatus == null ? DraftWorkflowStatus.PREPARING : workflowStatus;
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

    public ResumeArtifactSnapshot getResumeSnapshot() {
        return resumeSnapshot;
    }

    public void setResumeSnapshot(ResumeArtifactSnapshot resumeSnapshot) {
        this.resumeSnapshot = resumeSnapshot;
    }

    public byte[] getResumeArtifactBytes() {
        return resumeArtifactBytes == null ? null : resumeArtifactBytes.clone();
    }

    public void setResumeArtifactBytes(byte[] resumeArtifactBytes) {
        this.resumeArtifactBytes = resumeArtifactBytes == null ? null : resumeArtifactBytes.clone();
    }

    public boolean hasResumeArtifactBytes() {
        return resumeArtifactBytes != null && resumeArtifactBytes.length > 0;
    }

    public Map<String, String> getCanonicalAnswers() {
        return canonicalAnswers;
    }

    public void setCanonicalAnswers(Map<String, String> canonicalAnswers) {
        this.canonicalAnswers = canonicalAnswers == null
                ? new LinkedHashMap<>()
                : new LinkedHashMap<>(canonicalAnswers);
    }

    public List<DraftQuestionAnswer> getQuestionAnswers() {
        return questionAnswers;
    }

    public void setQuestionAnswers(List<DraftQuestionAnswer> questionAnswers) {
        this.questionAnswers = questionAnswers == null
                ? new ArrayList<>()
                : new ArrayList<>(questionAnswers);
    }

    public List<String> getReviewBlockers() {
        return reviewBlockers;
    }

    public void setReviewBlockers(List<String> reviewBlockers) {
        this.reviewBlockers = reviewBlockers == null
                ? new ArrayList<>()
                : new ArrayList<>(reviewBlockers);
    }

    /**
     * Deterministically recomputes {@code reviewBlockers} and {@code workflowStatus} from
     * {@code questionAnswers}. Preserves {@code SUBMITTED_CONFIRMED} and
     * {@code SUBMISSION_IN_PROGRESS}.
     */
    public void recalculateWorkflowStatus() {
        List<String> blockers = new ArrayList<>();
        List<DraftQuestionAnswer> answers = this.questionAnswers != null ? this.questionAnswers : List.of();
        for (DraftQuestionAnswer qa : answers) {
            if (qa == null) {
                continue;
            }
            String displayLabel = qa.getLabel() != null && !qa.getLabel().isBlank()
                    ? qa.getLabel()
                    : qa.getQuestionId();
            boolean missingAnswer = qa.getSource() == AnswerSourceType.UNANSWERED
                    || qa.getAnswerText() == null
                    || qa.getAnswerText().isBlank();
            if (qa.isRequired() && missingAnswer) {
                blockers.add("Required question '" + displayLabel + "' is unanswered.");
            }
            if ((qa.getSensitivityLevel() == SensitivityLevel.SENSITIVE
                    || qa.getSensitivityLevel() == SensitivityLevel.LEGAL)
                    && !qa.isConfirmedByCandidate()) {
                blockers.add(qa.getSensitivityLevel().name() + " question '" + displayLabel
                        + "' requires explicit candidate confirmation.");
            } else if (qa.getSource() == AnswerSourceType.AI_DRAFTED && !qa.isConfirmedByCandidate()) {
                blockers.add("AI-drafted answer for '" + displayLabel
                        + "' requires candidate review and confirmation.");
            }
        }
        this.reviewBlockers = blockers;

        if (this.workflowStatus == DraftWorkflowStatus.SUBMITTED_CONFIRMED
                || this.workflowStatus == DraftWorkflowStatus.SUBMISSION_IN_PROGRESS) {
            return;
        }
        if (!blockers.isEmpty()) {
            this.workflowStatus = DraftWorkflowStatus.NEEDS_CANDIDATE_INPUT;
        } else if (!answers.isEmpty()
                && (this.workflowStatus == DraftWorkflowStatus.PREPARING
                        || this.workflowStatus == DraftWorkflowStatus.NEEDS_CANDIDATE_INPUT)) {
            this.workflowStatus = DraftWorkflowStatus.READY_FOR_REVIEW;
        }
    }

    public String getActiveApprovalTokenId() {
        return activeApprovalTokenId;
    }

    public void setActiveApprovalTokenId(String activeApprovalTokenId) {
        this.activeApprovalTokenId = activeApprovalTokenId;
    }

    public Integer getApprovedVersion() {
        return approvedVersion;
    }

    public void setApprovedVersion(Integer approvedVersion) {
        this.approvedVersion = approvedVersion;
    }

    public String getApprovedContentHash() {
        return approvedContentHash;
    }

    public void setApprovedContentHash(String approvedContentHash) {
        this.approvedContentHash = approvedContentHash;
    }

    public String getLastSubmissionError() {
        return lastSubmissionError;
    }

    public void setLastSubmissionError(String lastSubmissionError) {
        this.lastSubmissionError = lastSubmissionError;
    }

    public String getManualActionReason() {
        return manualActionReason;
    }

    public void setManualActionReason(String manualActionReason) {
        this.manualActionReason = manualActionReason;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(Instant createdAt) {
        this.createdAt = createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(Instant updatedAt) {
        this.updatedAt = updatedAt;
    }
}
