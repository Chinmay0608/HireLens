package com.hirelens.apply.submission.service;

import com.hirelens.apply.draft.dto.ApplicationDraftResponse;
import com.hirelens.apply.draft.model.ApplicationDraft;
import com.hirelens.apply.draft.model.DraftWorkflowStatus;
import com.hirelens.apply.draft.repository.ApplicationDraftRepository;
import com.hirelens.apply.evaluation.model.JobWorkflowStatus;
import com.hirelens.apply.evaluation.repository.UserJobEvaluationRepository;
import com.hirelens.apply.events.model.ApplyStreamEventType;
import com.hirelens.apply.events.service.ApplyEventBroker;
import com.hirelens.apply.submission.dto.SubmissionDtos.SubmissionReceiptResponse;
import com.hirelens.apply.submission.model.ApplicationOutcomeStatus;
import com.hirelens.apply.submission.model.ApprovedDraftSnapshot;
import com.hirelens.apply.submission.model.AuditActor;
import com.hirelens.apply.submission.model.AuditEventType;
import com.hirelens.apply.submission.model.SubmissionChannel;
import com.hirelens.apply.submission.model.SubmissionReceipt;
import com.hirelens.apply.submission.repository.ApprovedDraftSnapshotRepository;
import com.hirelens.apply.submission.repository.SubmissionReceiptRepository;
import com.hirelens.common.context.OwnerContext;
import com.hirelens.common.exception.ErrorCode;
import com.hirelens.common.exception.HireLensException;
import com.hirelens.common.util.TextSanitizer;
import com.hirelens.resume.parser.ResumeLinkNormalizer;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import org.bson.types.ObjectId;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

/**
 * Manages single-use submission execution locks, verified submission receipts, and failure /
 * manual-action outcome recording with append-only audit logging.
 */
@Service
public class SubmissionVerificationService {

    private final ApplicationDraftRepository draftRepository;
    private final ApprovedDraftSnapshotRepository snapshotRepository;
    private final SubmissionReceiptRepository receiptRepository;
    private final UserJobEvaluationRepository evaluationRepository;
    private final ApplicationAuditService auditService;
    private final MongoTemplate mongoTemplate;
    private final OwnerContext ownerContext;
    private final ApplyEventBroker eventBroker;

    public SubmissionVerificationService(
            ApplicationDraftRepository draftRepository,
            ApprovedDraftSnapshotRepository snapshotRepository,
            SubmissionReceiptRepository receiptRepository,
            UserJobEvaluationRepository evaluationRepository,
            ApplicationAuditService auditService,
            MongoTemplate mongoTemplate,
            OwnerContext ownerContext) {
        this(
                draftRepository,
                snapshotRepository,
                receiptRepository,
                evaluationRepository,
                auditService,
                mongoTemplate,
                ownerContext,
                null);
    }

    @Autowired
    public SubmissionVerificationService(
            ApplicationDraftRepository draftRepository,
            ApprovedDraftSnapshotRepository snapshotRepository,
            SubmissionReceiptRepository receiptRepository,
            UserJobEvaluationRepository evaluationRepository,
            ApplicationAuditService auditService,
            MongoTemplate mongoTemplate,
            OwnerContext ownerContext,
            @Nullable ApplyEventBroker eventBroker) {
        this.draftRepository = draftRepository;
        this.snapshotRepository = snapshotRepository;
        this.receiptRepository = receiptRepository;
        this.evaluationRepository = evaluationRepository;
        this.auditService = auditService;
        this.mongoTemplate = mongoTemplate;
        this.ownerContext = ownerContext;
        this.eventBroker = eventBroker;
    }

    public ApplicationDraftResponse startSubmission(
            String draftId, Integer expectedVersion, String approvalTokenId) {
        String normalizedDraftId = requireValidObjectId(draftId, "draftId");
        if (expectedVersion == null || !StringUtils.hasText(approvalTokenId)) {
            throw new HireLensException(
                    ErrorCode.VALIDATION_FAILED,
                    "expectedVersion and approvalTokenId are required to start submission.");
        }
        String normalizedToken = approvalTokenId.trim();
        String ownerId = ownerContext.getCurrentOwnerId();

        ApplicationDraft draft = draftRepository.findMetadataByIdAndOwnerId(normalizedDraftId, ownerId)
                .orElseThrow(() -> new HireLensException(
                        ErrorCode.RESOURCE_NOT_FOUND,
                        "Application draft not found for draftId: " + normalizedDraftId));

        if (draft.getWorkflowStatus() != DraftWorkflowStatus.APPROVED) {
            throw new HireLensException(
                    ErrorCode.CONFLICT,
                    "Draft must be APPROVED before starting submission (current status: "
                            + draft.getWorkflowStatus().name() + ").");
        }
        if (!expectedVersion.equals(draft.getVersion())) {
            throw new HireLensException(
                    ErrorCode.CONFLICT,
                    "Draft version mismatch: expected v" + expectedVersion
                            + " but current draft is v" + draft.getVersion() + ".");
        }
        if (!normalizedToken.equals(draft.getActiveApprovalTokenId())) {
            throw new HireLensException(
                    ErrorCode.CONFLICT,
                    "Provided approvalTokenId does not match the active approval on this draft.");
        }

        ApprovedDraftSnapshot snapshot = snapshotRepository
                .findByApprovalTokenIdAndOwnerId(normalizedToken, ownerId)
                .orElseThrow(() -> new HireLensException(
                        ErrorCode.CONFLICT,
                        "Approved draft snapshot not found for approvalTokenId."));

        if (snapshot.isRevoked()
                || !draft.getId().equals(snapshot.getDraftId())
                || snapshot.getVersion() != draft.getVersion()
                || !StringUtils.hasText(draft.getContentHash())
                || !draft.getContentHash().equals(snapshot.getContentHash())) {
            throw new HireLensException(
                    ErrorCode.CONFLICT,
                    "Approval snapshot is revoked or no longer matches the current draft contentHash.");
        }

        Instant now = Instant.now();
        ApplicationDraft locked;
        if (mongoTemplate != null) {
            Query casQuery = Query.query(Criteria.where("_id").is(normalizedDraftId)
                    .and("ownerId").is(ownerId)
                    .and("workflowStatus").is(DraftWorkflowStatus.APPROVED)
                    .and("version").is(expectedVersion)
                    .and("activeApprovalTokenId").is(normalizedToken));
            Update update = new Update()
                    .set("workflowStatus", DraftWorkflowStatus.SUBMISSION_IN_PROGRESS)
                    .set("lastSubmissionError", null)
                    .set("manualActionReason", null)
                    .set("updatedAt", now);
            locked = mongoTemplate.findAndModify(
                    casQuery,
                    update,
                    FindAndModifyOptions.options().returnNew(true),
                    ApplicationDraft.class);
            if (locked == null) {
                throw new HireLensException(
                        ErrorCode.CONFLICT,
                        "Submission is already in progress or draft approval state changed concurrently.");
            }
        } else {
            draft.setWorkflowStatus(DraftWorkflowStatus.SUBMISSION_IN_PROGRESS);
            draft.setLastSubmissionError(null);
            draft.setManualActionReason(null);
            draft.setUpdatedAt(now);
            locked = draftRepository.save(draft);
        }

        auditService.recordEvent(
                ownerId,
                locked.getId(),
                AuditEventType.SUBMISSION_STARTED,
                locked.getVersion(),
                locked.getContentHash(),
                AuditActor.CANDIDATE_WEB,
                "Acquired single-use submission lock for approved draft v" + locked.getVersion() + ".",
                Map.of("approvalTokenId", normalizedToken));

        if (eventBroker != null) {
            eventBroker.publish(
                    ownerId,
                    ApplyStreamEventType.DRAFT_STATUS_CHANGED,
                    "Submission started for " + locked.getCompany(),
                    Map.of("draftId", locked.getId(), "workflowStatus", locked.getWorkflowStatus().name()));
        }

        return ApplicationDraftResponse.from(locked);
    }

    public SubmissionReceiptResponse confirmSubmission(
            String draftId,
            String approvalTokenId,
            SubmissionChannel requestedChannel,
            String confirmationUrl,
            String confirmationCode,
            String confirmationTextSnippet) {
        String normalizedDraftId = requireValidObjectId(draftId, "draftId");
        if (!StringUtils.hasText(approvalTokenId)) {
            throw new HireLensException(
                    ErrorCode.VALIDATION_FAILED, "approvalTokenId is required.");
        }
        String sanitizedSnippet = confirmationTextSnippet == null
                ? ""
                : TextSanitizer.normalizeExtractedText(confirmationTextSnippet);
        if (sanitizedSnippet.length() < 3) {
            throw new HireLensException(
                    ErrorCode.VALIDATION_FAILED,
                    "Non-blank confirmationTextSnippet evidence (at least 3 characters) is required to confirm submission.");
        }
        if (sanitizedSnippet.length() > 1500) {
            sanitizedSnippet = sanitizedSnippet.substring(0, 1500);
        }

        String sanitizedUrl = null;
        if (StringUtils.hasText(confirmationUrl)) {
            Optional<String> validUrl = ResumeLinkNormalizer.normalizeAndValidate(confirmationUrl.trim());
            if (validUrl.isEmpty()) {
                throw new HireLensException(
                        ErrorCode.VALIDATION_FAILED,
                        "confirmationUrl must be a valid http or https URL.");
            }
            sanitizedUrl = validUrl.get();
        }
        String sanitizedCode = StringUtils.hasText(confirmationCode)
                ? TextSanitizer.normalizeExtractedText(confirmationCode).replaceAll("\\s+", " ").trim()
                : null;
        if (sanitizedCode != null && sanitizedCode.length() > 120) {
            sanitizedCode = sanitizedCode.substring(0, 120);
        }

        String normalizedToken = approvalTokenId.trim();
        String ownerId = ownerContext.getCurrentOwnerId();

        ApplicationDraft draft = draftRepository.findByIdAndOwnerId(normalizedDraftId, ownerId)
                .orElseThrow(() -> new HireLensException(
                        ErrorCode.RESOURCE_NOT_FOUND,
                        "Application draft not found for draftId: " + normalizedDraftId));

        if (draft.getWorkflowStatus() != DraftWorkflowStatus.SUBMISSION_IN_PROGRESS
                && draft.getWorkflowStatus() != DraftWorkflowStatus.MANUAL_ACTION_REQUIRED) {
            throw new HireLensException(
                    ErrorCode.CONFLICT,
                    "Draft must be in SUBMISSION_IN_PROGRESS or MANUAL_ACTION_REQUIRED to record confirmation (current status: "
                            + draft.getWorkflowStatus().name() + ").");
        }

        ApprovedDraftSnapshot snapshot = snapshotRepository
                .findByApprovalTokenIdAndOwnerId(normalizedToken, ownerId)
                .orElseThrow(() -> new HireLensException(
                        ErrorCode.CONFLICT,
                        "Approved draft snapshot not found for approvalTokenId."));

        if (snapshot.isRevoked()
                || !draft.getId().equals(snapshot.getDraftId())
                || !normalizedToken.equals(draft.getActiveApprovalTokenId())) {
            throw new HireLensException(
                    ErrorCode.CONFLICT,
                    "Approval token is revoked or does not match the active approved snapshot for this draft.");
        }

        if (receiptRepository.findByOwnerIdAndDraftId(ownerId, draft.getId()).isPresent()) {
            throw new HireLensException(
                    ErrorCode.CONFLICT,
                    "A verified submission receipt already exists for this application draft.");
        }

        Instant now = Instant.now();
        SubmissionChannel channel = requestedChannel == null
                ? SubmissionChannel.MANUAL_PORTAL_CONFIRMED
                : requestedChannel;

        SubmissionReceipt receipt = new SubmissionReceipt();
        receipt.setOwnerId(ownerId);
        receipt.setDraftId(draft.getId());
        receipt.setApprovalTokenId(normalizedToken);
        receipt.setApprovedVersion(snapshot.getVersion());
        receipt.setApprovedContentHash(snapshot.getContentHash());
        receipt.setCanonicalJobFingerprint(draft.getCanonicalJobFingerprint());
        receipt.setCompany(draft.getCompany());
        receipt.setJobTitle(draft.getJobTitle());
        receipt.setChannel(channel);
        receipt.setConfirmationUrl(sanitizedUrl);
        receipt.setConfirmationCode(sanitizedCode);
        receipt.setConfirmationTextSnippet(sanitizedSnippet);
        receipt.setSubmittedAt(now);
        receipt.setRecordedAt(now);
        receipt.setOutcomeStatus(ApplicationOutcomeStatus.SUBMITTED_AWAITING_RESPONSE);
        receipt.setOutcomeUpdatedAt(now);

        SubmissionReceipt savedReceipt;
        try {
            savedReceipt = receiptRepository.save(receipt);
        } catch (DuplicateKeyException ex) {
            throw new HireLensException(
                    ErrorCode.CONFLICT,
                    "A verified submission receipt already exists for this application draft.");
        }

        draft.setWorkflowStatus(DraftWorkflowStatus.SUBMITTED_CONFIRMED);
        draft.setLastSubmissionError(null);
        draft.setManualActionReason(null);
        draft.setUpdatedAt(now);
        draftRepository.save(draft);

        if (evaluationRepository != null && StringUtils.hasText(draft.getJobId())) {
            evaluationRepository.findByOwnerIdAndJobId(ownerId, draft.getJobId()).ifPresent(eval -> {
                if (eval.getWorkflowStatus() != JobWorkflowStatus.SHORTLISTED) {
                    eval.setWorkflowStatus(JobWorkflowStatus.SHORTLISTED);
                    eval.setUpdatedAt(now);
                    evaluationRepository.save(eval);
                }
            });
        }

        auditService.recordEvent(
                ownerId,
                draft.getId(),
                AuditEventType.SUBMISSION_CONFIRMED,
                snapshot.getVersion(),
                snapshot.getContentHash(),
                channel == SubmissionChannel.CHROME_EXTENSION_ASSISTED
                        ? AuditActor.CHROME_EXTENSION
                        : AuditActor.CANDIDATE_WEB,
                "Recorded verified submission receipt via " + channel.name() + ".",
                Map.of(
                        "receiptId", savedReceipt.getId() != null ? savedReceipt.getId() : "",
                        "channel", channel.name()));

        if (eventBroker != null) {
            eventBroker.publish(
                    ownerId,
                    ApplyStreamEventType.DRAFT_STATUS_CHANGED,
                    "Submission confirmed for " + draft.getCompany(),
                    Map.of(
                            "draftId", draft.getId(),
                            "workflowStatus", DraftWorkflowStatus.SUBMITTED_CONFIRMED.name()));
        }

        return SubmissionReceiptResponse.from(savedReceipt);
    }

    public ApplicationDraftResponse recordSubmissionOutcome(
            String draftId, DraftWorkflowStatus outcomeType, String rawReason) {
        String normalizedDraftId = requireValidObjectId(draftId, "draftId");
        if (outcomeType != DraftWorkflowStatus.SUBMISSION_FAILED
                && outcomeType != DraftWorkflowStatus.MANUAL_ACTION_REQUIRED) {
            throw new HireLensException(
                    ErrorCode.VALIDATION_FAILED,
                    "outcomeType must be SUBMISSION_FAILED or MANUAL_ACTION_REQUIRED.");
        }
        String reason = rawReason == null ? "" : TextSanitizer.normalizeExtractedText(rawReason);
        if (reason.isEmpty()) {
            throw new HireLensException(ErrorCode.VALIDATION_FAILED, "reason must not be blank.");
        }
        if (reason.length() > 500) {
            reason = reason.substring(0, 500);
        }

        String ownerId = ownerContext.getCurrentOwnerId();
        ApplicationDraft draft = draftRepository.findByIdAndOwnerId(normalizedDraftId, ownerId)
                .orElseThrow(() -> new HireLensException(
                        ErrorCode.RESOURCE_NOT_FOUND,
                        "Application draft not found for draftId: " + normalizedDraftId));

        if (draft.getWorkflowStatus() == DraftWorkflowStatus.SUBMITTED_CONFIRMED) {
            throw new HireLensException(
                    ErrorCode.CONFLICT,
                    "Draft is already SUBMITTED_CONFIRMED and cannot transition to " + outcomeType.name() + ".");
        }
        if (draft.getWorkflowStatus() != DraftWorkflowStatus.APPROVED
                && draft.getWorkflowStatus() != DraftWorkflowStatus.SUBMISSION_IN_PROGRESS
                && draft.getWorkflowStatus() != DraftWorkflowStatus.MANUAL_ACTION_REQUIRED
                && draft.getWorkflowStatus() != DraftWorkflowStatus.SUBMISSION_FAILED) {
            throw new HireLensException(
                    ErrorCode.CONFLICT,
                    "Draft must be APPROVED or in a submission state before recording outcome (current status: "
                            + draft.getWorkflowStatus().name() + ").");
        }

        Instant now = Instant.now();
        draft.setWorkflowStatus(outcomeType);
        if (outcomeType == DraftWorkflowStatus.SUBMISSION_FAILED) {
            draft.setLastSubmissionError(reason);
        } else {
            draft.setManualActionReason(reason);
        }
        draft.setUpdatedAt(now);
        ApplicationDraft saved = draftRepository.save(draft);

        auditService.recordEvent(
                ownerId,
                saved.getId(),
                outcomeType == DraftWorkflowStatus.SUBMISSION_FAILED
                        ? AuditEventType.SUBMISSION_FAILED
                        : AuditEventType.MANUAL_ACTION_REQUIRED,
                saved.getVersion(),
                saved.getContentHash(),
                AuditActor.CANDIDATE_WEB,
                reason,
                Map.of("outcomeType", outcomeType.name()));

        if (eventBroker != null) {
            eventBroker.publish(
                    ownerId,
                    ApplyStreamEventType.DRAFT_STATUS_CHANGED,
                    "Draft transitioned to " + outcomeType.name() + " for " + saved.getCompany(),
                    Map.of("draftId", saved.getId(), "workflowStatus", outcomeType.name()));
        }

        return ApplicationDraftResponse.from(saved);
    }

    public SubmissionReceiptResponse getReceipt(String draftId) {
        String normalizedDraftId = requireValidObjectId(draftId, "draftId");
        String ownerId = ownerContext.getCurrentOwnerId();

        SubmissionReceipt receipt = receiptRepository
                .findByOwnerIdAndDraftId(ownerId, normalizedDraftId)
                .orElseThrow(() -> new HireLensException(
                        ErrorCode.RESOURCE_NOT_FOUND,
                        "Submission receipt not found for draftId: " + normalizedDraftId));

        return SubmissionReceiptResponse.from(receipt);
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
