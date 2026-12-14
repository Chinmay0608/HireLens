package com.hirelens.apply.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.hirelens.apply.evaluation.model.EligibilityStatus;
import com.hirelens.apply.evaluation.model.JobWorkflowStatus;
import com.hirelens.apply.evaluation.model.SalaryClassification;
import com.hirelens.apply.evaluation.model.UserJobEvaluation;
import com.hirelens.apply.events.model.ApplyStreamEvent;
import com.hirelens.apply.events.model.ApplyStreamEventType;
import com.hirelens.apply.events.repository.ApplyStreamEventRepository;
import com.hirelens.apply.events.service.ApplyEventBroker;
import com.hirelens.apply.notification.model.ApplyNotification;
import com.hirelens.apply.notification.repository.ApplyNotificationRepository;
import com.hirelens.apply.notification.service.ApplyNotificationService;
import com.hirelens.apply.profile.model.CandidateProfile;
import com.hirelens.apply.profile.model.NotificationPreferences;
import com.hirelens.apply.submission.dto.ApplyTrackerDtos.ApplyTrackerListResponse;
import com.hirelens.apply.submission.dto.SubmissionDtos.SubmissionReceiptResponse;
import com.hirelens.apply.submission.model.ApplicationOutcomeStatus;
import com.hirelens.apply.submission.model.AuditActor;
import com.hirelens.apply.submission.model.AuditEventType;
import com.hirelens.apply.submission.model.SubmissionChannel;
import com.hirelens.apply.submission.model.SubmissionReceipt;
import com.hirelens.apply.submission.repository.SubmissionReceiptRepository;
import com.hirelens.apply.submission.service.ApplicationAuditService;
import com.hirelens.apply.submission.service.ApplyTrackerService;
import com.hirelens.common.context.OwnerContext;
import com.hirelens.common.exception.ErrorCode;
import com.hirelens.common.exception.HireLensException;
import com.hirelens.limits.config.LimitsProperties;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.domain.Pageable;

class ApplyNotificationAndTrackerTest {

    private ApplyNotificationRepository notificationRepository;
    private SubmissionReceiptRepository receiptRepository;
    private ApplyStreamEventRepository streamEventRepository;
    private ApplicationAuditService auditService;
    private OwnerContext ownerContext;
    private ApplyEventBroker eventBroker;
    private ApplyNotificationService notificationService;
    private ApplyTrackerService trackerService;

    private String ownerId;

    @BeforeEach
    void setUp() {
        notificationRepository = mock(ApplyNotificationRepository.class);
        receiptRepository = mock(SubmissionReceiptRepository.class);
        streamEventRepository = mock(ApplyStreamEventRepository.class);
        auditService = mock(ApplicationAuditService.class);
        ownerContext = mock(OwnerContext.class);

        ownerId = new ObjectId().toHexString();
        when(ownerContext.getCurrentOwnerId()).thenReturn(ownerId);
        when(streamEventRepository.save(any(ApplyStreamEvent.class)))
                .thenAnswer(inv -> inv.getArgument(0));
        when(notificationRepository.save(any(ApplyNotification.class))).thenAnswer(inv -> {
            ApplyNotification n = inv.getArgument(0);
            if (n.getId() == null) n.setId(new ObjectId().toHexString());
            return n;
        });

        LimitsProperties limits = new LimitsProperties();
        limits.getSse().setMaxConcurrentPerUser(2);
        eventBroker = new ApplyEventBroker(streamEventRepository, limits);
        notificationService = new ApplyNotificationService(notificationRepository, ownerContext, eventBroker);
        trackerService = new ApplyTrackerService(receiptRepository, auditService, ownerContext, eventBroker);
    }

    @Test
    void digestStrictlySeparatesVerifiedRangeAndUndisclosedCountsAndDeduplicatesSameDayJobs() {
        CandidateProfile profile = new CandidateProfile(ownerId);
        profile.setNotificationPreferences(new NotificationPreferences(true, 70, true));

        UserJobEvaluation verified = eval("job-1", "Stripe", 92, SalaryClassification.VERIFIED_AT_OR_ABOVE_MINIMUM);
        UserJobEvaluation range = eval("job-2", "Uber", 84, SalaryClassification.RANGE_OVERLAPS_MINIMUM);
        UserJobEvaluation undisclosed = eval("job-3", "Atlassian", 88, SalaryClassification.UNDISCLOSED);
        UserJobEvaluation belowMin = eval("job-4", "LowPayCo", 90, SalaryClassification.BELOW_MINIMUM);
        UserJobEvaluation lowFit = eval("job-5", "LowFitCo", 55, SalaryClassification.VERIFIED_AT_OR_ABOVE_MINIMUM);

        Instant now = Instant.parse("2026-12-08T06:00:00Z");
        when(notificationRepository.findByOwnerIdAndDigestDate(ownerId, "2026-12-08"))
                .thenReturn(List.of());

        Optional<ApplyNotification> createdOpt = notificationService.generateDigestForEvaluations(
                profile, "batch-1", List.of(verified, range, undisclosed, belowMin, lowFit), now);

        assertThat(createdOpt).isPresent();
        ApplyNotification notif = createdOpt.get();
        // Undisclosed MUST NEVER be merged into verifiedAtOrAboveMinCount!
        assertThat(notif.getVerifiedAtOrAboveMinCount()).isEqualTo(1);
        assertThat(notif.getRangeOverlapsMinCount()).isEqualTo(1);
        assertThat(notif.getUndisclosedManualReviewCount()).isEqualTo(1);
        assertThat(notif.getIncludedJobIds()).containsExactly("job-1", "job-2", "job-3");
        assertThat(notif.getDedupKey()).startsWith("digest:2026-12-08:");

        // Re-evaluating the exact same jobs on the same UTC date creates zero duplicate alerts
        when(notificationRepository.findByOwnerIdAndDigestDate(ownerId, "2026-12-08"))
                .thenReturn(List.of(notif));
        Optional<ApplyNotification> secondRun = notificationService.generateDigestForEvaluations(
                profile, "batch-2", List.of(verified, range, undisclosed), now);
        assertThat(secondRun).isEmpty();
    }

    @Test
    void digestHonorsDisabledPreferenceExcludeUndisclosedAndDuplicateKeyCollision() {
        CandidateProfile disabledProfile = new CandidateProfile(ownerId);
        disabledProfile.setNotificationPreferences(new NotificationPreferences(false, 70, true));

        UserJobEvaluation verified = eval("job-1", "Stripe", 92, SalaryClassification.VERIFIED_AT_OR_ABOVE_MINIMUM);
        UserJobEvaluation undisclosed = eval("job-2", "Atlassian", 88, SalaryClassification.UNDISCLOSED);
        Instant now = Instant.parse("2026-12-08T06:00:00Z");

        assertThat(notificationService.generateDigestForEvaluations(
                disabledProfile, "batch-1", List.of(verified), now)).isEmpty();

        CandidateProfile noUndisclosed = new CandidateProfile(ownerId);
        noUndisclosed.setNotificationPreferences(new NotificationPreferences(true, 70, false));
        when(notificationRepository.findByOwnerIdAndDigestDate(ownerId, "2026-12-08")).thenReturn(List.of());
        assertThat(notificationService.generateDigestForEvaluations(
                noUndisclosed, "batch-1", List.of(undisclosed), now)).isEmpty();

        // Concurrent unique index collision on (ownerId, dedupKey) is swallowed cleanly
        when(notificationRepository.save(any(ApplyNotification.class)))
                .thenThrow(new DuplicateKeyException("dup"));
        assertThat(notificationService.generateDigestForEvaluations(
                noUndisclosed, "batch-1", List.of(verified), now)).isEmpty();
    }

    @Test
    void trackerAggregatesFunnelCountsUpdatesOutcomeAndAppendsAuditEvent() {
        String draftId = new ObjectId().toHexString();
        SubmissionReceipt receipt = new SubmissionReceipt();
        receipt.setId(new ObjectId().toHexString());
        receipt.setOwnerId(ownerId);
        receipt.setDraftId(draftId);
        receipt.setApprovedVersion(3);
        receipt.setApprovedContentHash("a".repeat(64));
        receipt.setCompany("Stripe India");
        receipt.setJobTitle("Software Engineer");
        receipt.setChannel(SubmissionChannel.MANUAL_PORTAL_CONFIRMED);
        receipt.setConfirmationTextSnippet("Application received.");
        receipt.setSubmittedAt(Instant.now());
        receipt.setOutcomeStatus(ApplicationOutcomeStatus.SUBMITTED_AWAITING_RESPONSE);

        when(receiptRepository.findByOwnerIdOrderBySubmittedAtDesc(eq(ownerId), any(Pageable.class)))
                .thenReturn(List.of(receipt));
        when(receiptRepository.countByOwnerId(ownerId)).thenReturn(5L);
        when(receiptRepository.countByOwnerIdAndOutcomeStatus(ownerId, ApplicationOutcomeStatus.SUBMITTED_AWAITING_RESPONSE))
                .thenReturn(2L);
        when(receiptRepository.countByOwnerIdAndOutcomeStatus(ownerId, ApplicationOutcomeStatus.ASSESSMENT_OA))
                .thenReturn(1L);
        when(receiptRepository.countByOwnerIdAndOutcomeStatus(ownerId, ApplicationOutcomeStatus.INTERVIEWING))
                .thenReturn(1L);
        when(receiptRepository.countByOwnerIdAndOutcomeStatus(ownerId, ApplicationOutcomeStatus.OFFER_RECEIVED))
                .thenReturn(1L);
        when(receiptRepository.countByOwnerIdAndOutcomeStatus(ownerId, ApplicationOutcomeStatus.REJECTED))
                .thenReturn(0L);
        when(receiptRepository.countByOwnerIdAndOutcomeStatus(ownerId, ApplicationOutcomeStatus.WITHDRAWN))
                .thenReturn(0L);

        ApplyTrackerListResponse list = trackerService.listTrackedApplications(null, 0, 20);
        assertThat(list.funnelCounts().totalApplications()).isEqualTo(5L);
        assertThat(list.funnelCounts().submittedCount()).isEqualTo(2L);
        assertThat(list.funnelCounts().assessmentCount()).isEqualTo(1L);
        assertThat(list.funnelCounts().interviewingCount()).isEqualTo(1L);
        assertThat(list.funnelCounts().offerCount()).isEqualTo(1L);

        // Invalid date rejected with 400 VALIDATION_FAILED
        assertThatThrownBy(() -> trackerService.updateOutcome(
                draftId, ApplicationOutcomeStatus.ASSESSMENT_OA, "12/08/2026", "OA note"))
                .isInstanceOf(HireLensException.class)
                .extracting(e -> ((HireLensException) e).getErrorCode())
                .isEqualTo(ErrorCode.VALIDATION_FAILED);

        // Valid update persists sanitized notes and logs OUTCOME_UPDATED audit event
        when(receiptRepository.findByOwnerIdAndDraftId(ownerId, draftId)).thenReturn(Optional.of(receipt));
        when(receiptRepository.save(any(SubmissionReceipt.class))).thenAnswer(inv -> inv.getArgument(0));

        SubmissionReceiptResponse updated = trackerService.updateOutcome(
                draftId,
                ApplicationOutcomeStatus.INTERVIEWING,
                "2026-12-15",
                "  Round 1 technical interview\u0000 scheduled  ");

        assertThat(updated.outcomeStatus()).isEqualTo(ApplicationOutcomeStatus.INTERVIEWING);
        assertThat(updated.nextActionDate()).isEqualTo("2026-12-15");
        assertThat(updated.candidateNotes()).isEqualTo("Round 1 technical interview scheduled");

        verify(auditService).recordEvent(
                eq(ownerId),
                eq(draftId),
                eq(AuditEventType.OUTCOME_UPDATED),
                eq(3),
                eq("a".repeat(64)),
                eq(AuditActor.CANDIDATE_WEB),
                any(String.class),
                any(Map.class));
        verify(streamEventRepository).save(any(ApplyStreamEvent.class));
    }

    @Test
    void eventBrokerEnforcesPerUserConcurrentStreamCapAndParsesLastEventId() {
        assertThat(eventBroker.parseLastSequence(ownerId + ":1733610000123")).isEqualTo(1733610000123L);
        assertThat(eventBroker.parseLastSequence("invalid")).isEqualTo(0L);

        when(streamEventRepository.findTop20ByOwnerIdOrderBySequenceDesc(ownerId)).thenReturn(List.of());
        eventBroker.subscribe(ownerId, null);
        eventBroker.subscribe(ownerId, null);
        assertThat(eventBroker.activeSubscriberCountForOwner(ownerId)).isEqualTo(2);

        assertThatThrownBy(() -> eventBroker.subscribe(ownerId, null))
                .isInstanceOf(HireLensException.class)
                .extracting(e -> ((HireLensException) e).getErrorCode())
                .isEqualTo(ErrorCode.CONCURRENT_LIMIT_EXCEEDED);
        verify(auditService, never()).recordEvent(any(), any(), any(), eq(0), any(), any(), any(), any());
    }

    private UserJobEvaluation eval(
            String jobId, String company, int fitScore, SalaryClassification salaryCls) {
        UserJobEvaluation e = new UserJobEvaluation();
        e.setOwnerId(ownerId);
        e.setJobId(jobId);
        e.setCompany(company);
        e.setTitle("Software Engineer");
        e.setWorkflowStatus(JobWorkflowStatus.EVALUATED);
        e.setEligibilityStatus(EligibilityStatus.ELIGIBLE);
        e.setSalaryClassification(salaryCls);
        e.setFitScore(fitScore);
        return e;
    }
}
