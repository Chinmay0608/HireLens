package com.hirelens.apply.submission.service;

import com.hirelens.apply.draft.dto.ApplicationDraftResponse;
import com.hirelens.apply.draft.model.ApplicationDraft;
import com.hirelens.apply.draft.model.DraftQuestionAnswer;
import com.hirelens.apply.draft.model.DraftWorkflowStatus;
import com.hirelens.apply.draft.model.ResumeArtifactSnapshot;
import com.hirelens.apply.draft.repository.ApplicationDraftRepository;
import com.hirelens.apply.events.model.ApplyStreamEventType;
import com.hirelens.apply.events.service.ApplyEventBroker;
import com.hirelens.apply.submission.model.ApprovedDraftSnapshot;
import com.hirelens.apply.submission.model.AuditActor;
import com.hirelens.apply.submission.model.AuditEventType;
import com.hirelens.apply.submission.repository.ApprovedDraftSnapshotRepository;
import com.hirelens.common.context.OwnerContext;
import com.hirelens.common.exception.ErrorCode;
import com.hirelens.common.exception.HireLensException;
import com.hirelens.common.util.TextSanitizer;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.bson.types.ObjectId;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

/**
 * Enforces individual, cryptographic per-draft approval signing, immutable approval snapshots,
 * and automatic approval invalidation on any draft mutation.
 *
 * <p>By strict product policy, no bulk "approve all" operation exists.
 */
@Service
public class ApplicationApprovalService {

    private final ApplicationDraftRepository draftRepository;
    private final ApprovedDraftSnapshotRepository snapshotRepository;
    private final ApplicationAuditService auditService;
    private final OwnerContext ownerContext;
    private final ApplyEventBroker eventBroker;

    public ApplicationApprovalService(
            ApplicationDraftRepository draftRepository,
            ApprovedDraftSnapshotRepository snapshotRepository,
            ApplicationAuditService auditService,
            OwnerContext ownerContext) {
        this(draftRepository, snapshotRepository, auditService, ownerContext, null);
    }

    @Autowired
    public ApplicationApprovalService(
            ApplicationDraftRepository draftRepository,
            ApprovedDraftSnapshotRepository snapshotRepository,
            ApplicationAuditService auditService,
            OwnerContext ownerContext,
            @Nullable ApplyEventBroker eventBroker) {
        this.draftRepository = draftRepository;
        this.snapshotRepository = snapshotRepository;
        this.auditService = auditService;
        this.ownerContext = ownerContext;
        this.eventBroker = eventBroker;
    }

    public ApplicationDraftResponse approveDraft(
            String draftId,
            Integer expectedVersion,
            String expectedContentHash,
            boolean confirmAllReviewed) {
        String normalizedDraftId = requireValidObjectId(draftId, "draftId");
        if (!confirmAllReviewed) {
            throw new HireLensException(
                    ErrorCode.VALIDATION_FAILED,
                    "Explicit confirmation (confirmAllReviewed=true) is required to approve this application draft.");
        }
        if (expectedVersion == null || !StringUtils.hasText(expectedContentHash)) {
            throw new HireLensException(
                    ErrorCode.VALIDATION_FAILED,
                    "Both expectedVersion and expectedContentHash are required for approval.");
        }

        String ownerId = ownerContext.getCurrentOwnerId();
        ApplicationDraft draft = draftRepository.findByIdAndOwnerId(normalizedDraftId, ownerId)
                .orElseThrow(() -> new HireLensException(
                        ErrorCode.RESOURCE_NOT_FOUND,
                        "Application draft not found for draftId: " + normalizedDraftId));

        if (draft.getWorkflowStatus() == DraftWorkflowStatus.SUBMITTED_CONFIRMED
                || draft.getWorkflowStatus() == DraftWorkflowStatus.SUBMISSION_IN_PROGRESS) {
            throw new HireLensException(
                    ErrorCode.CONFLICT,
                    "Draft cannot be approved in current status: " + draft.getWorkflowStatus().name());
        }

        // Recalculate blockers strictly before allowing approval
        draft.recalculateWorkflowStatus();
        if (draft.getWorkflowStatus() != DraftWorkflowStatus.READY_FOR_REVIEW
                || (draft.getReviewBlockers() != null && !draft.getReviewBlockers().isEmpty())) {
            throw new HireLensException(
                    ErrorCode.CONFLICT,
                    "Draft must be in READY_FOR_REVIEW with zero review blockers before approval (current status: "
                            + draft.getWorkflowStatus().name() + ").",
                    Map.of(
                            "workflowStatus", draft.getWorkflowStatus().name(),
                            "reviewBlockersCount", draft.getReviewBlockers() == null ? 0 : draft.getReviewBlockers().size()));
        }

        if (!expectedVersion.equals(draft.getVersion())) {
            throw new HireLensException(
                    ErrorCode.CONFLICT,
                    "Draft version mismatch: expected v" + expectedVersion + " but current draft is v" + draft.getVersion() + ".",
                    Map.of("currentVersion", draft.getVersion(), "expectedVersion", expectedVersion));
        }

        String normalizedHash = expectedContentHash.trim();
        if (!normalizedHash.equals(draft.getContentHash())) {
            throw new HireLensException(
                    ErrorCode.CONFLICT,
                    "Draft contentHash mismatch. Reload and re-review the latest draft version before approving.",
                    Map.of("currentContentHash", draft.getContentHash() == null ? "" : draft.getContentHash()));
        }

        Instant now = Instant.now();
        String approvalTokenId = UUID.randomUUID().toString();

        ApprovedDraftSnapshot snapshot = new ApprovedDraftSnapshot();
        snapshot.setApprovalTokenId(approvalTokenId);
        snapshot.setOwnerId(ownerId);
        snapshot.setDraftId(draft.getId());
        snapshot.setVersion(draft.getVersion());
        snapshot.setContentHash(draft.getContentHash());
        snapshot.setCanonicalJobFingerprint(draft.getCanonicalJobFingerprint());
        snapshot.setCompany(draft.getCompany());
        snapshot.setJobTitle(draft.getJobTitle());
        snapshot.setCanonicalApplyUrl(draft.getCanonicalApplyUrl());
        snapshot.setResumeSnapshot(deepCopyResumeSnapshot(draft.getResumeSnapshot()));
        snapshot.setApprovedQuestionAnswers(deepCopyQuestionAnswers(draft.getQuestionAnswers()));
        snapshot.setApprovedAt(now);
        snapshotRepository.save(snapshot);

        draft.setActiveApprovalTokenId(approvalTokenId);
        draft.setApprovedVersion(draft.getVersion());
        draft.setApprovedContentHash(draft.getContentHash());
        draft.setWorkflowStatus(DraftWorkflowStatus.APPROVED);
        draft.setUpdatedAt(now);
        ApplicationDraft saved = draftRepository.save(draft);

        auditService.recordEvent(
                ownerId,
                saved.getId(),
                AuditEventType.APPROVAL_GRANTED,
                saved.getVersion(),
                saved.getContentHash(),
                AuditActor.CANDIDATE_WEB,
                "Candidate approved draft v" + saved.getVersion() + " for individual submission.",
                Map.of("approvalTokenId", approvalTokenId));

        if (eventBroker != null) {
            eventBroker.publish(
                    ownerId,
                    ApplyStreamEventType.DRAFT_STATUS_CHANGED,
                    "Draft v" + saved.getVersion() + " approved for " + saved.getCompany(),
                    Map.of("draftId", saved.getId(), "workflowStatus", saved.getWorkflowStatus().name()));
        }

        return ApplicationDraftResponse.from(saved);
    }

    public ApplicationDraftResponse revokeApproval(String draftId, String rawReason) {
        String normalizedDraftId = requireValidObjectId(draftId, "draftId");
        String ownerId = ownerContext.getCurrentOwnerId();

        ApplicationDraft draft = draftRepository.findByIdAndOwnerId(normalizedDraftId, ownerId)
                .orElseThrow(() -> new HireLensException(
                        ErrorCode.RESOURCE_NOT_FOUND,
                        "Application draft not found for draftId: " + normalizedDraftId));

        if (draft.getWorkflowStatus() == DraftWorkflowStatus.SUBMITTED_CONFIRMED
                || draft.getWorkflowStatus() == DraftWorkflowStatus.SUBMISSION_IN_PROGRESS) {
            throw new HireLensException(
                    ErrorCode.CONFLICT,
                    "Cannot revoke approval while submission is in progress or already confirmed.");
        }

        String reason = StringUtils.hasText(rawReason)
                ? TextSanitizer.normalizeExtractedText(rawReason)
                : "Candidate explicitly revoked approval.";
        Instant now = Instant.now();
        String priorTokenId = draft.getActiveApprovalTokenId();

        revokeActiveSnapshot(ownerId, priorTokenId, reason, now);

        draft.setActiveApprovalTokenId(null);
        draft.setApprovedVersion(null);
        draft.setApprovedContentHash(null);
        if (draft.getWorkflowStatus() == DraftWorkflowStatus.APPROVED
                || draft.getWorkflowStatus() == DraftWorkflowStatus.SUBMISSION_FAILED
                || draft.getWorkflowStatus() == DraftWorkflowStatus.MANUAL_ACTION_REQUIRED) {
            draft.setWorkflowStatus(DraftWorkflowStatus.READY_FOR_REVIEW);
        }
        draft.recalculateWorkflowStatus();
        draft.setUpdatedAt(now);
        ApplicationDraft saved = draftRepository.save(draft);

        auditService.recordEvent(
                ownerId,
                saved.getId(),
                AuditEventType.APPROVAL_REVOKED,
                saved.getVersion(),
                saved.getContentHash(),
                AuditActor.CANDIDATE_WEB,
                reason,
                priorTokenId != null ? Map.of("revokedApprovalTokenId", priorTokenId) : Map.of());

        if (eventBroker != null) {
            eventBroker.publish(
                    ownerId,
                    ApplyStreamEventType.DRAFT_STATUS_CHANGED,
                    "Approval revoked for " + saved.getCompany(),
                    Map.of("draftId", saved.getId(), "workflowStatus", saved.getWorkflowStatus().name()));
        }

        return ApplicationDraftResponse.from(saved);
    }

    /**
     * Automatically revokes any active approval snapshot and clears approval fields when a draft's
     * bound resume or screening answers are mutated after approval.
     */
    public void invalidateApprovalOnMutation(
            ApplicationDraft draft, String reason, Instant now) {
        if (draft == null) {
            return;
        }
        boolean hadApproval = draft.getWorkflowStatus() == DraftWorkflowStatus.APPROVED
                || StringUtils.hasText(draft.getActiveApprovalTokenId());
        if (!hadApproval) {
            return;
        }

        String priorTokenId = draft.getActiveApprovalTokenId();
        revokeActiveSnapshot(draft.getOwnerId(), priorTokenId, reason, now);

        draft.setActiveApprovalTokenId(null);
        draft.setApprovedVersion(null);
        draft.setApprovedContentHash(null);
        if (draft.getWorkflowStatus() == DraftWorkflowStatus.APPROVED
                || draft.getWorkflowStatus() == DraftWorkflowStatus.SUBMISSION_FAILED
                || draft.getWorkflowStatus() == DraftWorkflowStatus.MANUAL_ACTION_REQUIRED) {
            draft.setWorkflowStatus(DraftWorkflowStatus.READY_FOR_REVIEW);
        }

        if (auditService != null && draft.getId() != null) {
            auditService.recordEvent(
                    draft.getOwnerId(),
                    draft.getId(),
                    AuditEventType.APPROVAL_INVALIDATED,
                    draft.getVersion(),
                    draft.getContentHash(),
                    AuditActor.SYSTEM,
                    reason,
                    priorTokenId != null ? Map.of("invalidatedApprovalTokenId", priorTokenId) : Map.of());
        }
    }

    private void revokeActiveSnapshot(String ownerId, String approvalTokenId, String reason, Instant now) {
        if (snapshotRepository == null || !StringUtils.hasText(approvalTokenId)) {
            return;
        }
        snapshotRepository.findByApprovalTokenIdAndOwnerId(approvalTokenId, ownerId).ifPresent(snap -> {
            if (!snap.isRevoked()) {
                snap.setRevokedAt(now);
                snap.setRevocationReason(reason);
                snapshotRepository.save(snap);
            }
        });
    }

    private static ResumeArtifactSnapshot deepCopyResumeSnapshot(ResumeArtifactSnapshot src) {
        if (src == null) return null;
        return new ResumeArtifactSnapshot(
                src.getResumeId(),
                src.getFixerSessionId(),
                src.getSourceType(),
                src.getFilename(),
                src.getMimeType(),
                src.getArtifactSha256(),
                src.getStructuralAtsScore(),
                src.getDetectedLinkCount(),
                src.isPreservationSafe(),
                src.getPreservationWarnings(),
                src.getSnapshotCreatedAt());
    }

    private static List<DraftQuestionAnswer> deepCopyQuestionAnswers(List<DraftQuestionAnswer> src) {
        if (src == null || src.isEmpty()) return List.of();
        List<DraftQuestionAnswer> copy = new ArrayList<>(src.size());
        for (DraftQuestionAnswer qa : src) {
            if (qa == null) continue;
            DraftQuestionAnswer item = new DraftQuestionAnswer();
            item.setQuestionId(qa.getQuestionId());
            item.setQuestionKey(qa.getQuestionKey());
            item.setLabel(qa.getLabel());
            item.setInputType(qa.getInputType());
            item.setRequired(qa.isRequired());
            item.setOptions(qa.getOptions());
            item.setSensitivityLevel(qa.getSensitivityLevel());
            item.setSource(qa.getSource());
            item.setAnswerText(qa.getAnswerText());
            item.setConfirmedByCandidate(qa.isConfirmedByCandidate());
            item.setConfirmedAt(qa.getConfirmedAt());
            item.setGroundingCitations(qa.getGroundingCitations());
            item.setNeedsCandidateReason(qa.getNeedsCandidateReason());
            copy.add(item);
        }
        return copy;
    }

    private static String requireValidObjectId(String value, String fieldName) {
        if (!StringUtils.hasText(value) || !ObjectId.isValid(value.trim())) {
            throw new HireLensException(
                    ErrorCode.INVALID_IDENTIFIER,
                    "Invalid " + fieldName + " format: '" + value + "'. Expected a 24-character hex identifier.");
        }
        return value.trim();
    }
}
