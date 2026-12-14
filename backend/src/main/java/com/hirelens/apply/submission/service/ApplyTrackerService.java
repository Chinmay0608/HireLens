package com.hirelens.apply.submission.service;

import com.hirelens.apply.events.model.ApplyStreamEventType;
import com.hirelens.apply.events.service.ApplyEventBroker;
import com.hirelens.apply.submission.dto.ApplyTrackerDtos.ApplyTrackerListResponse;
import com.hirelens.apply.submission.dto.ApplyTrackerDtos.TrackerFunnelCounts;
import com.hirelens.apply.submission.dto.SubmissionDtos.SubmissionReceiptResponse;
import com.hirelens.apply.submission.model.ApplicationOutcomeStatus;
import com.hirelens.apply.submission.model.AuditActor;
import com.hirelens.apply.submission.model.AuditEventType;
import com.hirelens.apply.submission.model.SubmissionReceipt;
import com.hirelens.apply.submission.repository.SubmissionReceiptRepository;
import com.hirelens.common.context.OwnerContext;
import com.hirelens.common.exception.ErrorCode;
import com.hirelens.common.exception.HireLensException;
import com.hirelens.common.util.PaginationUtils;
import com.hirelens.common.util.TextSanitizer;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Map;
import org.bson.types.ObjectId;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

/**
 * Post-submission Application Outcome Tracker service providing paginated confirmed receipts,
 * funnel aggregations, candidate-controlled outcome stage updates, and append-only audit logging.
 */
@Service
public class ApplyTrackerService {

    private static final int MAX_NOTES_LENGTH = 2000;

    private final SubmissionReceiptRepository receiptRepository;
    private final ApplicationAuditService auditService;
    private final OwnerContext ownerContext;
    private final ApplyEventBroker eventBroker;

    @Autowired
    public ApplyTrackerService(
            SubmissionReceiptRepository receiptRepository,
            ApplicationAuditService auditService,
            OwnerContext ownerContext,
            @Nullable ApplyEventBroker eventBroker) {
        this.receiptRepository = receiptRepository;
        this.auditService = auditService;
        this.ownerContext = ownerContext;
        this.eventBroker = eventBroker;
    }

    public ApplyTrackerListResponse listTrackedApplications(
            ApplicationOutcomeStatus filterStatus, int page, int size) {
        if (page < 0) {
            throw new HireLensException(ErrorCode.VALIDATION_FAILED, "Query parameter 'page' must be >= 0.");
        }
        if (page > PaginationUtils.MAX_PAGE) {
            throw new HireLensException(
                    ErrorCode.VALIDATION_FAILED,
                    "Query parameter 'page' must not exceed " + PaginationUtils.MAX_PAGE + ".");
        }
        int clampedSize = PaginationUtils.clampSize(size);
        String ownerId = ownerContext.getCurrentOwnerId();
        Pageable pageable = PageRequest.of(page, clampedSize, Sort.by(Sort.Direction.DESC, "submittedAt"));

        List<SubmissionReceipt> receipts;
        long totalCount;
        if (filterStatus != null) {
            receipts = receiptRepository.findByOwnerIdAndOutcomeStatusOrderBySubmittedAtDesc(
                    ownerId, filterStatus, pageable);
            totalCount = receiptRepository.countByOwnerIdAndOutcomeStatus(ownerId, filterStatus);
        } else {
            receipts = receiptRepository.findByOwnerIdOrderBySubmittedAtDesc(ownerId, pageable);
            totalCount = receiptRepository.countByOwnerId(ownerId);
        }

        TrackerFunnelCounts funnel = computeFunnelCounts(ownerId);
        List<SubmissionReceiptResponse> items = receipts.stream()
                .map(SubmissionReceiptResponse::from)
                .toList();

        return new ApplyTrackerListResponse(
                items,
                funnel,
                totalCount,
                page,
                clampedSize,
                PaginationUtils.hasMore(page, clampedSize, totalCount));
    }

    public SubmissionReceiptResponse updateOutcome(
            String draftId,
            ApplicationOutcomeStatus outcomeStatus,
            String rawNextActionDate,
            String rawCandidateNotes) {
        if (!StringUtils.hasText(draftId) || !ObjectId.isValid(draftId.trim())) {
            throw new HireLensException(
                    ErrorCode.INVALID_IDENTIFIER,
                    "Invalid draftId format: '" + draftId + "'. Expected a 24-character hex identifier.");
        }
        if (outcomeStatus == null) {
            throw new HireLensException(ErrorCode.VALIDATION_FAILED, "outcomeStatus is required.");
        }

        String sanitizedDate = null;
        if (StringUtils.hasText(rawNextActionDate)) {
            String trimmed = rawNextActionDate.trim();
            try {
                sanitizedDate = LocalDate.parse(trimmed).toString();
            } catch (DateTimeParseException ex) {
                throw new HireLensException(
                        ErrorCode.VALIDATION_FAILED,
                        "nextActionDate must be a valid ISO date (YYYY-MM-DD).");
            }
        }

        String sanitizedNotes = null;
        if (rawCandidateNotes != null) {
            String cleaned = TextSanitizer.normalizeExtractedText(rawCandidateNotes);
            if (cleaned.length() > MAX_NOTES_LENGTH) {
                cleaned = cleaned.substring(0, MAX_NOTES_LENGTH).trim();
            }
            sanitizedNotes = cleaned.isEmpty() ? null : cleaned;
        }

        String normalizedDraftId = draftId.trim();
        String ownerId = ownerContext.getCurrentOwnerId();

        SubmissionReceipt receipt = receiptRepository
                .findByOwnerIdAndDraftId(ownerId, normalizedDraftId)
                .orElseThrow(() -> new HireLensException(
                        ErrorCode.RESOURCE_NOT_FOUND,
                        "Confirmed submission receipt not found for draftId: " + normalizedDraftId));

        ApplicationOutcomeStatus previousStatus = receipt.getOutcomeStatus();
        Instant now = Instant.now();
        receipt.setOutcomeStatus(outcomeStatus);
        receipt.setOutcomeUpdatedAt(now);
        receipt.setNextActionDate(sanitizedDate);
        receipt.setCandidateNotes(sanitizedNotes);

        SubmissionReceipt saved = receiptRepository.save(receipt);

        if (auditService != null) {
            auditService.recordEvent(
                    ownerId,
                    saved.getDraftId(),
                    AuditEventType.OUTCOME_UPDATED,
                    saved.getApprovedVersion(),
                    saved.getApprovedContentHash(),
                    AuditActor.CANDIDATE_WEB,
                    "Updated application outcome from " + previousStatus.name() + " to " + outcomeStatus.name() + ".",
                    Map.of(
                            "previousOutcomeStatus", previousStatus.name(),
                            "outcomeStatus", outcomeStatus.name(),
                            "nextActionDate", sanitizedDate == null ? "" : sanitizedDate));
        }

        if (eventBroker != null) {
            eventBroker.publish(
                    ownerId,
                    ApplyStreamEventType.DRAFT_STATUS_CHANGED,
                    "Application outcome updated to " + outcomeStatus.name() + " for " + saved.getCompany(),
                    Map.of(
                            "draftId", saved.getDraftId(),
                            "outcomeStatus", outcomeStatus.name()));
        }

        return SubmissionReceiptResponse.from(saved);
    }

    private TrackerFunnelCounts computeFunnelCounts(String ownerId) {
        long submitted = receiptRepository.countByOwnerIdAndOutcomeStatus(
                ownerId, ApplicationOutcomeStatus.SUBMITTED_AWAITING_RESPONSE);
        long assessment = receiptRepository.countByOwnerIdAndOutcomeStatus(
                ownerId, ApplicationOutcomeStatus.ASSESSMENT_OA);
        long interviewing = receiptRepository.countByOwnerIdAndOutcomeStatus(
                ownerId, ApplicationOutcomeStatus.INTERVIEWING);
        long offer = receiptRepository.countByOwnerIdAndOutcomeStatus(
                ownerId, ApplicationOutcomeStatus.OFFER_RECEIVED);
        long rejected = receiptRepository.countByOwnerIdAndOutcomeStatus(
                ownerId, ApplicationOutcomeStatus.REJECTED);
        long withdrawn = receiptRepository.countByOwnerIdAndOutcomeStatus(
                ownerId, ApplicationOutcomeStatus.WITHDRAWN);
        long total = submitted + assessment + interviewing + offer + rejected + withdrawn;
        return new TrackerFunnelCounts(total, submitted, assessment, interviewing, offer, rejected, withdrawn);
    }
}
