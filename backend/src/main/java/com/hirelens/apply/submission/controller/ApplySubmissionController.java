package com.hirelens.apply.submission.controller;

import com.hirelens.apply.draft.dto.ApplicationDraftResponse;
import com.hirelens.apply.submission.dto.SubmissionDtos.ApproveDraftRequest;
import com.hirelens.apply.submission.dto.SubmissionDtos.AuditEventListResponse;
import com.hirelens.apply.submission.dto.SubmissionDtos.ConfirmSubmissionRequest;
import com.hirelens.apply.submission.dto.SubmissionDtos.RecordSubmissionOutcomeRequest;
import com.hirelens.apply.submission.dto.SubmissionDtos.RevokeApprovalRequest;
import com.hirelens.apply.submission.dto.SubmissionDtos.StartSubmissionRequest;
import com.hirelens.apply.submission.dto.SubmissionDtos.SubmissionReceiptResponse;
import com.hirelens.apply.submission.service.ApplicationApprovalService;
import com.hirelens.apply.submission.service.ApplicationAuditService;
import com.hirelens.apply.submission.service.SubmissionVerificationService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Individual per-draft approval signing, revocation, submission execution lock, receipt capture,
 * and append-only audit trail endpoints. Strictly requires full user web JWT ({@code ROLE_USER});
 * extension JWTs are rejected by {@code SecurityConfig} with {@code 403 Forbidden}.
 */
@RestController
@RequestMapping("/api/v1/apply/drafts/{draftId}")
public class ApplySubmissionController {

    private final ApplicationApprovalService approvalService;
    private final SubmissionVerificationService submissionService;
    private final ApplicationAuditService auditService;

    public ApplySubmissionController(
            ApplicationApprovalService approvalService,
            SubmissionVerificationService submissionService,
            ApplicationAuditService auditService) {
        this.approvalService = approvalService;
        this.submissionService = submissionService;
        this.auditService = auditService;
    }

    @PostMapping("/approve")
    public ResponseEntity<ApplicationDraftResponse> approveDraft(
            @PathVariable String draftId,
            @Valid @RequestBody ApproveDraftRequest request) {
        return ResponseEntity.ok(approvalService.approveDraft(
                draftId,
                request.expectedVersion(),
                request.expectedContentHash(),
                request.confirmAllReviewed()));
    }

    @PostMapping("/revoke-approval")
    public ResponseEntity<ApplicationDraftResponse> revokeApproval(
            @PathVariable String draftId,
            @RequestBody(required = false) RevokeApprovalRequest request) {
        String reason = request != null ? request.reason() : null;
        return ResponseEntity.ok(approvalService.revokeApproval(draftId, reason));
    }

    @PostMapping("/submission/start")
    public ResponseEntity<ApplicationDraftResponse> startSubmission(
            @PathVariable String draftId,
            @Valid @RequestBody StartSubmissionRequest request) {
        return ResponseEntity.ok(submissionService.startSubmission(
                draftId, request.expectedVersion(), request.approvalTokenId()));
    }

    @PostMapping("/submission/confirm")
    public ResponseEntity<SubmissionReceiptResponse> confirmSubmission(
            @PathVariable String draftId,
            @Valid @RequestBody ConfirmSubmissionRequest request) {
        return ResponseEntity.ok(submissionService.confirmSubmission(
                draftId,
                request.approvalTokenId(),
                request.channel(),
                request.confirmationUrl(),
                request.confirmationCode(),
                request.confirmationTextSnippet()));
    }

    @PostMapping("/submission/outcome")
    public ResponseEntity<ApplicationDraftResponse> recordSubmissionOutcome(
            @PathVariable String draftId,
            @Valid @RequestBody RecordSubmissionOutcomeRequest request) {
        return ResponseEntity.ok(submissionService.recordSubmissionOutcome(
                draftId, request.outcomeType(), request.reason()));
    }

    @GetMapping("/receipt")
    public ResponseEntity<SubmissionReceiptResponse> getReceipt(@PathVariable String draftId) {
        return ResponseEntity.ok(submissionService.getReceipt(draftId));
    }

    @GetMapping("/audit")
    public ResponseEntity<AuditEventListResponse> listAuditEvents(@PathVariable String draftId) {
        return ResponseEntity.ok(auditService.listAuditEvents(draftId));
    }
}
