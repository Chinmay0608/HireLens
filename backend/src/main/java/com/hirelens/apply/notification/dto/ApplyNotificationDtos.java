package com.hirelens.apply.notification.dto;

import com.hirelens.apply.notification.model.ApplyNotification;
import com.hirelens.apply.notification.model.ApplyNotification.DigestJobHighlight;
import java.time.Instant;
import java.util.List;

public final class ApplyNotificationDtos {

    private ApplyNotificationDtos() {
    }

    public record ApplyNotificationResponse(
            String id,
            String dedupKey,
            String type,
            String title,
            String summary,
            String batchId,
            String digestDate,
            int verifiedAtOrAboveMinCount,
            int rangeOverlapsMinCount,
            int undisclosedManualReviewCount,
            List<DigestJobHighlight> topHighlights,
            boolean read,
            Instant readAt,
            Instant createdAt) {

        public static ApplyNotificationResponse from(ApplyNotification n) {
            return new ApplyNotificationResponse(
                    n.getId(),
                    n.getDedupKey(),
                    n.getType(),
                    n.getTitle(),
                    n.getSummary(),
                    n.getBatchId(),
                    n.getDigestDate(),
                    n.getVerifiedAtOrAboveMinCount(),
                    n.getRangeOverlapsMinCount(),
                    n.getUndisclosedManualReviewCount(),
                    n.getTopHighlights() == null ? List.of() : List.copyOf(n.getTopHighlights()),
                    n.isRead(),
                    n.getReadAt(),
                    n.getCreatedAt());
        }
    }

    public record ApplyNotificationListResponse(
            List<ApplyNotificationResponse> items,
            long unreadCount,
            long totalCount,
            int page,
            int size,
            boolean hasMore) {
    }

    public record MarkAllReadResponse(long markedReadCount, long unreadCount) {
    }
}
