package com.hirelens.apply.submission.dto;

import com.hirelens.apply.draft.model.DraftWorkflowStatus;
import com.hirelens.apply.submission.model.ApplicationAuditEvent;
import com.hirelens.apply.submission.model.ApplicationOutcomeStatus;
import com.hirelens.apply.submission.model.AuditActor;
import com.hirelens.apply.submission.model.AuditEventType;
import com.hirelens.apply.submission.model.SubmissionChannel;
import com.hirelens.apply.submission.model.SubmissionReceipt;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.time.Instant;
import java.util.List;
import java.util.Map;

public final class SubmissionDtos {

    private SubmissionDtos() {
    }

    public record ApproveDraftRequest(
            @NotNull(message = "expectedVersion is required.") Integer expectedVersion,
            @NotBlank(message = "expectedContentHash is required.") String expectedContentHash,
            boolean confirmAllReviewed) {
    }

    public record RevokeApprovalRequest(String reason) {
    }

    public record StartSubmissionRequest(
            @NotNull(message = "expectedVersion is required.") Integer expectedVersion,
            @NotBlank(message = "approvalTokenId is required.") String approvalTokenId) {
    }

    public record ConfirmSubmissionRequest(
            @NotBlank(message = "approvalTokenId is required.") String approvalTokenId,
            SubmissionChannel channel,
            String confirmationUrl,
            String confirmationCode,
            @NotBlank(message = "confirmationTextSnippet evidence is required to confirm submission.")
            String confirmationTextSnippet) {
    }

    public record RecordSubmissionOutcomeRequest(
            @NotNull(message = "outcomeType is required (SUBMISSION_FAILED or MANUAL_ACTION_REQUIRED).")
            DraftWorkflowStatus outcomeType,
            @NotBlank(message = "reason is required.") String reason) {
    }

    public record SubmissionReceiptResponse(
            String id,
            String draftId,
            String approvalTokenId,
            int approvedVersion,
            String approvedContentHash,
            String canonicalJobFingerprint,
            String company,
            String jobTitle,
            SubmissionChannel channel,
            String confirmationUrl,
            String confirmationCode,
            String confirmationTextSnippet,
            Instant submittedAt,
            Instant recordedAt,
            ApplicationOutcomeStatus outcomeStatus,
            Instant outcomeUpdatedAt,
            String nextActionDate,
            String candidateNotes) {

        public static SubmissionReceiptResponse from(SubmissionReceipt r) {
            return new SubmissionReceiptResponse(
                    r.getId(),
                    r.getDraftId(),
                    r.getApprovalTokenId(),
                    r.getApprovedVersion(),
                    r.getApprovedContentHash(),
                    r.getCanonicalJobFingerprint(),
                    r.getCompany(),
                    r.getJobTitle(),
                    r.getChannel(),
                    r.getConfirmationUrl(),
                    r.getConfirmationCode(),
                    r.getConfirmationTextSnippet(),
                    r.getSubmittedAt(),
                    r.getRecordedAt(),
                    r.getOutcomeStatus(),
                    r.getOutcomeUpdatedAt(),
                    r.getNextActionDate(),
                    r.getCandidateNotes());
        }
    }

    public record AuditEventResponse(
            String id,
            String draftId,
            AuditEventType eventType,
            int draftVersion,
            String contentHash,
            AuditActor actor,
            String summary,
            Map<String, Object> metadata,
            Instant createdAt) {

        public static AuditEventResponse from(ApplicationAuditEvent e) {
            return new AuditEventResponse(
                    e.getId(),
                    e.getDraftId(),
                    e.getEventType(),
                    e.getDraftVersion(),
                    e.getContentHash(),
                    e.getActor(),
                    e.getSummary(),
                    e.getMetadata() == null ? Map.of() : Map.copyOf(e.getMetadata()),
                    e.getCreatedAt());
        }
    }

    public record AuditEventListResponse(List<AuditEventResponse> items) {
    }
}
