package com.hirelens.apply.submission;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.hirelens.apply.draft.dto.ApplicationDraftResponse;
import com.hirelens.apply.draft.dto.UpdateDraftAnswersRequest.AnswerPatchDto;
import com.hirelens.apply.draft.model.AnswerSourceType;
import com.hirelens.apply.draft.model.ApplicationDraft;
import com.hirelens.apply.draft.model.DraftQuestionAnswer;
import com.hirelens.apply.draft.model.DraftResumeSourceType;
import com.hirelens.apply.draft.model.DraftWorkflowStatus;
import com.hirelens.apply.draft.model.QuestionInputType;
import com.hirelens.apply.draft.model.ResumeArtifactSnapshot;
import com.hirelens.apply.draft.repository.ApplicationDraftRepository;
import com.hirelens.apply.draft.service.ApplicationDraftService;
import com.hirelens.apply.draft.service.ApplicationQuestionService;
import com.hirelens.apply.evaluation.repository.UserJobEvaluationRepository;
import com.hirelens.apply.profile.model.SensitivityLevel;
import com.hirelens.apply.profile.repository.AnswerBankEntryRepository;
import com.hirelens.apply.profile.repository.CandidateProfileRepository;
import com.hirelens.apply.submission.dto.SubmissionDtos.SubmissionReceiptResponse;
import com.hirelens.apply.submission.model.ApplicationAuditEvent;
import com.hirelens.apply.submission.model.ApprovedDraftSnapshot;
import com.hirelens.apply.submission.model.AuditEventType;
import com.hirelens.apply.submission.model.SubmissionChannel;
import com.hirelens.apply.submission.model.SubmissionReceipt;
import com.hirelens.apply.submission.repository.ApplicationAuditEventRepository;
import com.hirelens.apply.submission.repository.ApprovedDraftSnapshotRepository;
import com.hirelens.apply.submission.repository.SubmissionReceiptRepository;
import com.hirelens.apply.submission.service.ApplicationApprovalService;
import com.hirelens.apply.submission.service.ApplicationAuditService;
import com.hirelens.apply.submission.service.SubmissionVerificationService;
import com.hirelens.common.context.OwnerContext;
import com.hirelens.common.exception.ErrorCode;
import com.hirelens.common.exception.HireLensException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;

class ApplicationApprovalAndSubmissionTest {

    private ApplicationDraftRepository draftRepository;
    private ApprovedDraftSnapshotRepository snapshotRepository;
    private SubmissionReceiptRepository receiptRepository;
    private ApplicationAuditEventRepository auditRepository;
    private UserJobEvaluationRepository evaluationRepository;
    private CandidateProfileRepository profileRepository;
    private AnswerBankEntryRepository answerBankRepository;
    private MongoTemplate mongoTemplate;
    private OwnerContext ownerContext;

    private ApplicationAuditService auditService;
    private ApplicationApprovalService approvalService;
    private SubmissionVerificationService verificationService;
    private ApplicationQuestionService questionService;

    private String ownerId;
    private String draftId;
    private ApplicationDraft readyDraft;

    @BeforeEach
    void setUp() {
        draftRepository = mock(ApplicationDraftRepository.class);
        snapshotRepository = mock(ApprovedDraftSnapshotRepository.class);
        receiptRepository = mock(SubmissionReceiptRepository.class);
        auditRepository = mock(ApplicationAuditEventRepository.class);
        evaluationRepository = mock(UserJobEvaluationRepository.class);
        profileRepository = mock(CandidateProfileRepository.class);
        answerBankRepository = mock(AnswerBankEntryRepository.class);
        mongoTemplate = mock(MongoTemplate.class);
        ownerContext = mock(OwnerContext.class);

        ownerId = new ObjectId().toHexString();
        draftId = new ObjectId().toHexString();
        when(ownerContext.getCurrentOwnerId()).thenReturn(ownerId);

        when(auditRepository.save(any(ApplicationAuditEvent.class)))
                .thenAnswer(inv -> {
                    ApplicationAuditEvent ev = inv.getArgument(0);
                    if (ev.getId() == null) ev.setId(new ObjectId().toHexString());
                    return ev;
                });
        when(draftRepository.save(any(ApplicationDraft.class))).thenAnswer(inv -> inv.getArgument(0));
        when(snapshotRepository.save(any(ApprovedDraftSnapshot.class))).thenAnswer(inv -> {
            ApprovedDraftSnapshot s = inv.getArgument(0);
            if (s.getId() == null) s.setId(new ObjectId().toHexString());
            return s;
        });
        when(receiptRepository.save(any(SubmissionReceipt.class))).thenAnswer(inv -> {
            SubmissionReceipt r = inv.getArgument(0);
            if (r.getId() == null) r.setId(new ObjectId().toHexString());
            return r;
        });

        auditService = new ApplicationAuditService(auditRepository, draftRepository, ownerContext);
        approvalService = new ApplicationApprovalService(
                draftRepository, snapshotRepository, auditService, ownerContext);
        verificationService = new SubmissionVerificationService(
                draftRepository,
                snapshotRepository,
                receiptRepository,
                evaluationRepository,
                auditService,
                mongoTemplate,
                ownerContext);
        questionService = new ApplicationQuestionService(
                draftRepository,
                profileRepository,
                answerBankRepository,
                ownerContext,
                approvalService,
                auditService);

        readyDraft = buildReadyDraft();
    }

    @Test
    void approveRejectsUncheckedConfirmationAndStaleVersionOrHash() {
        when(draftRepository.findByIdAndOwnerId(draftId, ownerId)).thenReturn(Optional.of(readyDraft));

        // 1. confirmAllReviewed = false -> 400 VALIDATION_FAILED
        assertThatThrownBy(() -> approvalService.approveDraft(
                draftId, readyDraft.getVersion(), readyDraft.getContentHash(), false))
                .isInstanceOf(HireLensException.class)
                .extracting(e -> ((HireLensException) e).getErrorCode())
                .isEqualTo(ErrorCode.VALIDATION_FAILED);

        // 2. Stale expectedVersion -> 409 CONFLICT
        assertThatThrownBy(() -> approvalService.approveDraft(
                draftId, readyDraft.getVersion() - 1, readyDraft.getContentHash(), true))
                .isInstanceOf(HireLensException.class)
                .extracting(e -> ((HireLensException) e).getErrorCode())
                .isEqualTo(ErrorCode.CONFLICT);

        // 3. Stale expectedContentHash -> 409 CONFLICT
        assertThatThrownBy(() -> approvalService.approveDraft(
                draftId, readyDraft.getVersion(), "0".repeat(64), true))
                .isInstanceOf(HireLensException.class)
                .extracting(e -> ((HireLensException) e).getErrorCode())
                .isEqualTo(ErrorCode.CONFLICT);
    }

    @Test
    void approveCreatesImmutableSnapshotAndEditingAnswerAutoInvalidatesApproval() {
        when(draftRepository.findByIdAndOwnerId(draftId, ownerId)).thenReturn(Optional.of(readyDraft));

        ApplicationDraftResponse approved = approvalService.approveDraft(
                draftId, readyDraft.getVersion(), readyDraft.getContentHash(), true);

        assertThat(approved.workflowStatus()).isEqualTo(DraftWorkflowStatus.APPROVED);
        assertThat(approved.activeApprovalTokenId()).isNotBlank();
        assertThat(approved.approvedVersion()).isEqualTo(2);
        assertThat(approved.approvedContentHash()).isEqualTo(readyDraft.getContentHash());

        ArgumentCaptor<ApprovedDraftSnapshot> snapCaptor =
                ArgumentCaptor.forClass(ApprovedDraftSnapshot.class);
        verify(snapshotRepository).save(snapCaptor.capture());
        ApprovedDraftSnapshot savedSnap = snapCaptor.getValue();
        assertThat(savedSnap.getApprovalTokenId()).isEqualTo(approved.activeApprovalTokenId());
        assertThat(savedSnap.getContentHash()).isEqualTo(approved.approvedContentHash());
        assertThat(savedSnap.isRevoked()).isFalse();

        // Now edit an answer on the approved draft -> must auto-invalidate approval and revoke snapshot
        when(snapshotRepository.findByApprovalTokenIdAndOwnerId(approved.activeApprovalTokenId(), ownerId))
                .thenReturn(Optional.of(savedSnap));

        ApplicationDraftResponse edited = questionService.updateDraftAnswers(
                draftId,
                List.of(new AnswerPatchDto("why_role", "Updated motivation answer.", true)),
                false);

        assertThat(edited.version()).isEqualTo(3);
        assertThat(edited.workflowStatus()).isEqualTo(DraftWorkflowStatus.READY_FOR_REVIEW);
        assertThat(edited.activeApprovalTokenId()).isNull();
        assertThat(edited.approvedVersion()).isNull();
        assertThat(edited.approvedContentHash()).isNull();
        assertThat(savedSnap.isRevoked()).isTrue();
        assertThat(savedSnap.getRevocationReason()).contains("draft answers were edited");

        ArgumentCaptor<ApplicationAuditEvent> auditCaptor =
                ArgumentCaptor.forClass(ApplicationAuditEvent.class);
        verify(auditRepository, org.mockito.Mockito.atLeast(3)).save(auditCaptor.capture());
        assertThat(auditCaptor.getAllValues())
                .extracting(ApplicationAuditEvent::getEventType)
                .contains(
                        AuditEventType.APPROVAL_GRANTED,
                        AuditEventType.APPROVAL_INVALIDATED,
                        AuditEventType.ANSWERS_UPDATED);
    }

    @Test
    void concurrentStartSubmissionCasConflictReturns409AndConfirmRequiresEvidenceSnippet() {
        String tokenId = "approval-tok-123";
        readyDraft.setWorkflowStatus(DraftWorkflowStatus.APPROVED);
        readyDraft.setActiveApprovalTokenId(tokenId);
        readyDraft.setApprovedVersion(readyDraft.getVersion());
        readyDraft.setApprovedContentHash(readyDraft.getContentHash());

        ApprovedDraftSnapshot snap = new ApprovedDraftSnapshot();
        snap.setApprovalTokenId(tokenId);
        snap.setOwnerId(ownerId);
        snap.setDraftId(draftId);
        snap.setVersion(readyDraft.getVersion());
        snap.setContentHash(readyDraft.getContentHash());

        when(draftRepository.findMetadataByIdAndOwnerId(draftId, ownerId))
                .thenReturn(Optional.of(readyDraft));
        when(draftRepository.findByIdAndOwnerId(draftId, ownerId))
                .thenReturn(Optional.of(readyDraft));
        when(snapshotRepository.findByApprovalTokenIdAndOwnerId(tokenId, ownerId))
                .thenReturn(Optional.of(snap));

        // 1. Atomic CAS returns null (already locked by concurrent request) -> 409 CONFLICT
        when(mongoTemplate.findAndModify(
                any(Query.class),
                any(Update.class),
                any(FindAndModifyOptions.class),
                eq(ApplicationDraft.class)))
                .thenReturn(null);

        assertThatThrownBy(() -> verificationService.startSubmission(draftId, readyDraft.getVersion(), tokenId))
                .isInstanceOf(HireLensException.class)
                .extracting(e -> ((HireLensException) e).getErrorCode())
                .isEqualTo(ErrorCode.CONFLICT);

        // 2. CAS succeeds -> transitions to SUBMISSION_IN_PROGRESS
        readyDraft.setWorkflowStatus(DraftWorkflowStatus.SUBMISSION_IN_PROGRESS);
        when(mongoTemplate.findAndModify(
                any(Query.class),
                any(Update.class),
                any(FindAndModifyOptions.class),
                eq(ApplicationDraft.class)))
                .thenReturn(readyDraft);
        readyDraft.setWorkflowStatus(DraftWorkflowStatus.APPROVED);

        ApplicationDraftResponse started = verificationService.startSubmission(
                draftId, readyDraft.getVersion(), tokenId);
        assertThat(started.workflowStatus()).isEqualTo(DraftWorkflowStatus.APPROVED); // mock returned same instance

        // 3. Confirm submission rejects blank snippet with 400 VALIDATION_FAILED
        readyDraft.setWorkflowStatus(DraftWorkflowStatus.SUBMISSION_IN_PROGRESS);
        assertThatThrownBy(() -> verificationService.confirmSubmission(
                draftId,
                tokenId,
                SubmissionChannel.MANUAL_PORTAL_CONFIRMED,
                "https://boards.greenhouse.io/stripe/jobs/1/confirmation",
                "REF-123",
                "  "))
                .isInstanceOf(HireLensException.class)
                .extracting(e -> ((HireLensException) e).getErrorCode())
                .isEqualTo(ErrorCode.VALIDATION_FAILED);

        // 4. Confirm submission with real evidence succeeds & transitions to SUBMITTED_CONFIRMED
        when(receiptRepository.findByOwnerIdAndDraftId(ownerId, draftId)).thenReturn(Optional.empty());
        SubmissionReceiptResponse receipt = verificationService.confirmSubmission(
                draftId,
                tokenId,
                SubmissionChannel.MANUAL_PORTAL_CONFIRMED,
                "https://boards.greenhouse.io/stripe/jobs/1/confirmation",
                "REF-123",
                "Thank you for applying to Stripe. Application received.");

        assertThat(receipt.channel()).isEqualTo(SubmissionChannel.MANUAL_PORTAL_CONFIRMED);
        assertThat(receipt.confirmationCode()).isEqualTo("REF-123");
        assertThat(receipt.confirmationTextSnippet()).contains("Application received.");
        assertThat(readyDraft.getWorkflowStatus()).isEqualTo(DraftWorkflowStatus.SUBMITTED_CONFIRMED);

        // 5. Locked SUBMITTED_CONFIRMED draft rejects answer edits -> 409 CONFLICT
        assertThatThrownBy(() -> questionService.updateDraftAnswers(
                draftId,
                List.of(new AnswerPatchDto("why_role", "Cannot edit after confirm", true)),
                false))
                .isInstanceOf(HireLensException.class)
                .extracting(e -> ((HireLensException) e).getErrorCode())
                .isEqualTo(ErrorCode.CONFLICT);
    }

    @Test
    void recordSubmissionOutcomeHandlesManualActionRequiredAndSubmissionFailed() {
        readyDraft.setWorkflowStatus(DraftWorkflowStatus.SUBMISSION_IN_PROGRESS);
        when(draftRepository.findByIdAndOwnerId(draftId, ownerId)).thenReturn(Optional.of(readyDraft));

        ApplicationDraftResponse manual = verificationService.recordSubmissionOutcome(
                draftId,
                DraftWorkflowStatus.MANUAL_ACTION_REQUIRED,
                "Cloudflare Turnstile CAPTCHA encountered on ATS portal");
        assertThat(manual.workflowStatus()).isEqualTo(DraftWorkflowStatus.MANUAL_ACTION_REQUIRED);
        assertThat(manual.manualActionReason()).contains("Cloudflare Turnstile");

        ApplicationDraftResponse failed = verificationService.recordSubmissionOutcome(
                draftId,
                DraftWorkflowStatus.SUBMISSION_FAILED,
                "ATS portal timed out during upload");
        assertThat(failed.workflowStatus()).isEqualTo(DraftWorkflowStatus.SUBMISSION_FAILED);
        assertThat(failed.lastSubmissionError()).contains("timed out");
    }

    private ApplicationDraft buildReadyDraft() {
        ApplicationDraft draft = new ApplicationDraft();
        draft.setId(draftId);
        draft.setOwnerId(ownerId);
        draft.setJobId(new ObjectId().toHexString());
        draft.setCanonicalJobFingerprint("fp-stripe-001");
        draft.setCompany("Stripe");
        draft.setJobTitle("Software Engineer");
        draft.setCanonicalApplyUrl("https://boards.greenhouse.io/stripe/jobs/1");
        draft.setVersion(2);
        draft.setWorkflowStatus(DraftWorkflowStatus.READY_FOR_REVIEW);
        draft.setResumeSnapshot(new ResumeArtifactSnapshot(
                new ObjectId().toHexString(),
                null,
                DraftResumeSourceType.ORIGINAL_IMMUTABLE,
                "resume.pdf",
                "application/pdf",
                "a".repeat(64),
                92,
                4,
                true,
                List.of(),
                Instant.now()));

        DraftQuestionAnswer q = new DraftQuestionAnswer();
        q.setQuestionId("why_role");
        q.setQuestionKey("why_role");
        q.setLabel("Why are you interested in this role?");
        q.setInputType(QuestionInputType.TEXTAREA);
        q.setRequired(true);
        q.setSensitivityLevel(SensitivityLevel.STANDARD);
        q.setSource(AnswerSourceType.CANDIDATE_MANUAL);
        q.setAnswerText("Strong distributed systems alignment.");
        q.setConfirmedByCandidate(true);
        q.setConfirmedAt(Instant.now());
        draft.setQuestionAnswers(new ArrayList<>(List.of(q)));
        draft.recalculateWorkflowStatus();
        draft.setContentHash(ApplicationDraftService.computeContentHashForDraft(
                draft.getCanonicalJobFingerprint(),
                draft.getResumeSnapshot().getArtifactSha256(),
                draft.getQuestionAnswers(),
                draft.getCanonicalAnswers()));
        return draft;
    }
}
