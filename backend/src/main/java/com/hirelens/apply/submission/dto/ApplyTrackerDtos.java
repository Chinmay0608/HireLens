package com.hirelens.apply.submission.dto;

import com.hirelens.apply.submission.dto.SubmissionDtos.SubmissionReceiptResponse;
import com.hirelens.apply.submission.model.ApplicationOutcomeStatus;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;

public final class ApplyTrackerDtos {

    private ApplyTrackerDtos() {
    }

    public record UpdateOutcomeRequest(
            @NotNull(message = "outcomeStatus is required.")
            ApplicationOutcomeStatus outcomeStatus,

            @Size(max = 32, message = "nextActionDate must be at most 32 characters.")
            String nextActionDate,

            @Size(max = 2000, message = "candidateNotes must be at most 2000 characters.")
            String candidateNotes) {
    }

    public record TrackerFunnelCounts(
            long totalApplications,
            long submittedCount,
            long assessmentCount,
            long interviewingCount,
            long offerCount,
            long rejectedCount,
            long withdrawnCount) {
    }

    public record ApplyTrackerListResponse(
            List<SubmissionReceiptResponse> items,
            TrackerFunnelCounts funnelCounts,
            long totalCount,
            int page,
            int size,
            boolean hasMore) {
    }
}
