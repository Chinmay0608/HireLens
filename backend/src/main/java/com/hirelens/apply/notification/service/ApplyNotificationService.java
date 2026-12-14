package com.hirelens.apply.notification.service;

import com.hirelens.apply.evaluation.model.EligibilityStatus;
import com.hirelens.apply.evaluation.model.JobWorkflowStatus;
import com.hirelens.apply.evaluation.model.SalaryClassification;
import com.hirelens.apply.evaluation.model.UserJobEvaluation;
import com.hirelens.apply.events.model.ApplyStreamEventType;
import com.hirelens.apply.events.service.ApplyEventBroker;
import com.hirelens.apply.notification.dto.ApplyNotificationDtos.ApplyNotificationListResponse;
import com.hirelens.apply.notification.dto.ApplyNotificationDtos.ApplyNotificationResponse;
import com.hirelens.apply.notification.dto.ApplyNotificationDtos.MarkAllReadResponse;
import com.hirelens.apply.notification.model.ApplyNotification;
import com.hirelens.apply.notification.model.ApplyNotification.DigestJobHighlight;
import com.hirelens.apply.notification.repository.ApplyNotificationRepository;
import com.hirelens.apply.profile.model.CandidateProfile;
import com.hirelens.apply.profile.model.NotificationPreferences;
import com.hirelens.common.context.OwnerContext;
import com.hirelens.common.exception.ErrorCode;
import com.hirelens.common.exception.HireLensException;
import com.hirelens.common.util.HashUtils;
import com.hirelens.common.util.PaginationUtils;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.bson.types.ObjectId;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

/**
 * Generates deduplicated per-user in-app digest notifications after discovery batch evaluations.
 * Strictly separates {@code VERIFIED_AT_OR_ABOVE_MINIMUM}, {@code RANGE_OVERLAPS_MINIMUM}, and
 * {@code UNDISCLOSED} (Manual Review) counts—never merging undisclosed roles into verified counts.
 */
@Service
public class ApplyNotificationService {

    public static final String DIGEST_TYPE = "DISCOVERY_DIGEST";
    private static final Duration NOTIFICATION_TTL = Duration.ofDays(30);
    private static final DateTimeFormatter UTC_DATE = DateTimeFormatter.ISO_LOCAL_DATE.withZone(ZoneOffset.UTC);

    private final ApplyNotificationRepository notificationRepository;
    private final OwnerContext ownerContext;
    private final ApplyEventBroker eventBroker;

    @Autowired
    public ApplyNotificationService(
            ApplyNotificationRepository notificationRepository,
            OwnerContext ownerContext,
            @Nullable ApplyEventBroker eventBroker) {
        this.notificationRepository = notificationRepository;
        this.ownerContext = ownerContext;
        this.eventBroker = eventBroker;
    }

    /**
     * Generates and persists a deduplicated in-app digest notification for newly qualifying matches
     * evaluated for {@code profile}. Returns empty if notifications are disabled, no new qualifying
     * jobs exist on the current UTC date, or an identical {@code (ownerId, dedupKey)} already exists.
     */
    public Optional<ApplyNotification> generateDigestForEvaluations(
            CandidateProfile profile,
            String batchId,
            List<UserJobEvaluation> evaluations,
            Instant now) {
        if (profile == null || !StringUtils.hasText(profile.getOwnerId())
                || evaluations == null || evaluations.isEmpty()) {
            return Optional.empty();
        }
        NotificationPreferences prefs = profile.getNotificationPreferences();
        if (prefs != null && !prefs.isInAppDigestEnabled()) {
            return Optional.empty();
        }

        int minFit = prefs != null ? Math.max(0, prefs.getMinFitScoreForDigest()) : 70;
        boolean includeUndisclosed = prefs == null || prefs.isIncludeUndisclosedInDigest();
        Instant effectiveNow = now != null ? now : Instant.now();
        String digestDate = UTC_DATE.format(effectiveNow);
        String ownerId = profile.getOwnerId();

        // Collect jobIds already alerted for this user on the same UTC digestDate
        Set<String> alreadyAlertedJobIds = new HashSet<>();
        List<ApplyNotification> existingToday =
                notificationRepository.findByOwnerIdAndDigestDate(ownerId, digestDate);
        if (existingToday != null) {
            for (ApplyNotification existing : existingToday) {
                if (existing.getIncludedJobIds() != null) {
                    alreadyAlertedJobIds.addAll(existing.getIncludedJobIds());
                }
            }
        }

        List<UserJobEvaluation> qualifying = new ArrayList<>();
        Set<String> seenInCurrentBatch = new HashSet<>();
        int verifiedCount = 0;
        int rangeCount = 0;
        int undisclosedCount = 0;

        for (UserJobEvaluation eval : evaluations) {
            if (eval == null || !StringUtils.hasText(eval.getJobId())) {
                continue;
            }
            if (eval.getWorkflowStatus() == JobWorkflowStatus.DISMISSED) {
                continue;
            }
            if (eval.getEligibilityStatus() != EligibilityStatus.ELIGIBLE) {
                continue;
            }
            if (eval.getFitScore() < minFit) {
                continue;
            }
            if (alreadyAlertedJobIds.contains(eval.getJobId()) || !seenInCurrentBatch.add(eval.getJobId())) {
                continue;
            }

            SalaryClassification cls = eval.getSalaryClassification();
            if (cls == SalaryClassification.VERIFIED_AT_OR_ABOVE_MINIMUM) {
                verifiedCount++;
                qualifying.add(eval);
            } else if (cls == SalaryClassification.RANGE_OVERLAPS_MINIMUM) {
                rangeCount++;
                qualifying.add(eval);
            } else if (cls == SalaryClassification.UNDISCLOSED && includeUndisclosed) {
                undisclosedCount++;
                qualifying.add(eval);
            }
        }

        if (qualifying.isEmpty()) {
            return Optional.empty();
        }

        List<String> sortedJobIds = qualifying.stream()
                .map(UserJobEvaluation::getJobId)
                .sorted()
                .toList();
        String dedupKey = computeDedupKey(sortedJobIds, digestDate);

        List<DigestJobHighlight> highlights = qualifying.stream()
                .sorted(Comparator.comparingInt(UserJobEvaluation::getFitScore).reversed())
                .limit(5)
                .map(e -> new DigestJobHighlight(
                        e.getJobId(),
                        e.getCompany(),
                        e.getTitle(),
                        e.getFitScore(),
                        e.getSalaryClassification() != null ? e.getSalaryClassification().name() : "UNDISCLOSED"))
                .toList();

        int totalMatches = qualifying.size();
        String title = totalMatches == 1
                ? "1 new qualifying job match found"
                : totalMatches + " new qualifying job matches found";
        String summary = buildGroupedSummary(verifiedCount, rangeCount, undisclosedCount);

        ApplyNotification entity = new ApplyNotification();
        entity.setOwnerId(ownerId);
        entity.setDedupKey(dedupKey);
        entity.setType(DIGEST_TYPE);
        entity.setTitle(title);
        entity.setSummary(summary);
        entity.setBatchId(batchId);
        entity.setDigestDate(digestDate);
        entity.setVerifiedAtOrAboveMinCount(verifiedCount);
        entity.setRangeOverlapsMinCount(rangeCount);
        entity.setUndisclosedManualReviewCount(undisclosedCount);
        entity.setIncludedJobIds(sortedJobIds);
        entity.setTopHighlights(highlights);
        entity.setRead(false);
        entity.setCreatedAt(effectiveNow);
        entity.setExpiresAt(effectiveNow.plus(NOTIFICATION_TTL));

        ApplyNotification saved;
        try {
            saved = notificationRepository.save(entity);
        } catch (DuplicateKeyException ex) {
            return Optional.empty();
        }

        if (eventBroker != null) {
            eventBroker.publish(
                    ownerId,
                    ApplyStreamEventType.DIGEST_READY,
                    summary,
                    Map.of(
                            "notificationId", saved.getId() != null ? saved.getId() : "",
                            "verifiedAtOrAboveMinCount", verifiedCount,
                            "rangeOverlapsMinCount", rangeCount,
                            "undisclosedManualReviewCount", undisclosedCount,
                            "digestDate", digestDate));
        }
        return Optional.of(saved);
    }

    public ApplyNotificationListResponse listNotifications(int page, int size) {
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
        Pageable pageable = PageRequest.of(page, clampedSize, Sort.by(Sort.Direction.DESC, "createdAt"));

        List<ApplyNotificationResponse> items = notificationRepository
                .findByOwnerIdOrderByCreatedAtDesc(ownerId, pageable)
                .stream()
                .map(ApplyNotificationResponse::from)
                .toList();
        long totalCount = notificationRepository.countByOwnerId(ownerId);
        long unreadCount = notificationRepository.countByOwnerIdAndReadFalse(ownerId);

        return new ApplyNotificationListResponse(
                items,
                unreadCount,
                totalCount,
                page,
                clampedSize,
                PaginationUtils.hasMore(page, clampedSize, totalCount));
    }

    public ApplyNotificationResponse markRead(String notificationId) {
        if (!StringUtils.hasText(notificationId) || !ObjectId.isValid(notificationId.trim())) {
            throw new HireLensException(
                    ErrorCode.INVALID_IDENTIFIER,
                    "Invalid notification id format: '" + notificationId + "'.");
        }
        String ownerId = ownerContext.getCurrentOwnerId();
        ApplyNotification notification = notificationRepository
                .findByIdAndOwnerId(notificationId.trim(), ownerId)
                .orElseThrow(() -> new HireLensException(
                        ErrorCode.RESOURCE_NOT_FOUND,
                        "Notification not found for id: " + notificationId.trim()));
        if (!notification.isRead()) {
            notification.setRead(true);
            notification.setReadAt(Instant.now());
            notification = notificationRepository.save(notification);
        }
        return ApplyNotificationResponse.from(notification);
    }

    public MarkAllReadResponse markAllRead() {
        String ownerId = ownerContext.getCurrentOwnerId();
        List<ApplyNotification> unread = notificationRepository.findByOwnerIdAndReadFalse(ownerId);
        Instant now = Instant.now();
        long marked = 0;
        for (ApplyNotification n : unread) {
            n.setRead(true);
            n.setReadAt(now);
            notificationRepository.save(n);
            marked++;
        }
        return new MarkAllReadResponse(marked, 0L);
    }

    public static String computeDedupKey(List<String> sortedJobIds, String digestDate) {
        if (sortedJobIds.size() == 1) {
            return "job:" + sortedJobIds.get(0) + ":" + digestDate;
        }
        String joined = String.join(",", sortedJobIds);
        return "digest:" + digestDate + ":" + HashUtils.sha256Hex(joined).substring(0, 24);
    }

    private static String buildGroupedSummary(int verifiedCount, int rangeCount, int undisclosedCount) {
        return "Verified >= 10 LPA: " + verifiedCount
                + " | Range Overlaps 10 LPA: " + rangeCount
                + " | Undisclosed (Manual Review): " + undisclosedCount;
    }
}
