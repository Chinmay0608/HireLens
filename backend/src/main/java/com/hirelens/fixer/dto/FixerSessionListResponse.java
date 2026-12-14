package com.hirelens.fixer.dto;

import com.hirelens.fixer.model.FixerSessionStatus;
import com.hirelens.fixer.model.ResumeFixerSession;
import com.hirelens.fixer.model.SuggestionStatus;
import java.time.Instant;
import java.util.List;

public record FixerSessionListResponse(
        List<FixerSessionSummary> items,
        long totalCount,
        int page,
        int size,
        boolean hasMore) {

    public FixerSessionListResponse(List<FixerSessionSummary> items, int totalCount) {
        this(items, totalCount, 0, Math.max(1, items.size()), false);
    }

    public record FixerSessionSummary(
            String id,
            String analysisId,
            String resumeId,
            String originalFileName,
            String jobTitle,
            int totalSuggestions,
            int approvedCount,
            int pendingCount,
            int rejectedCount,
            int revisionNumber,
            FixerSessionStatus sessionStatus,
            boolean resumeDeleted,
            Instant invalidatedAt,
            Instant createdAt,
            Instant updatedAt) {

        public static FixerSessionSummary from(ResumeFixerSession session) {
            int approved = (int) session.getSuggestions().stream()
                    .filter(s -> s.getStatus() == SuggestionStatus.APPROVED).count();
            int rejected = (int) session.getSuggestions().stream()
                    .filter(s -> s.getStatus() == SuggestionStatus.REJECTED).count();
            int total = session.getSuggestions().size();
            int pending = total - approved - rejected;
            return new FixerSessionSummary(
                    session.getId(),
                    session.getAnalysisId(),
                    session.getResumeId(),
                    session.getOriginalFileName(),
                    session.getJobTitle(),
                    total,
                    approved,
                    pending,
                    rejected,
                    session.getRevisionNumber(),
                    session.getSessionStatus(),
                    session.isResumeDeleted(),
                    session.getInvalidatedAt(),
                    session.getCreatedAt(),
                    session.getUpdatedAt());
        }
    }
}
