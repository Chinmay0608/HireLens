package com.hirelens.apply.evaluation.dto;

import com.hirelens.apply.evaluation.model.ApplyJobTab;
import java.util.List;
import java.util.Map;

/**
 * Paginated response for the HireLens Apply Job Radar & Shortlist dashboard.
 */
public record ApplyJobListResponse(
        List<ApplyJobSummaryResponse> items,
        long totalCount,
        int page,
        int size,
        boolean hasMore,
        Map<ApplyJobTab, Long> countsByTab) {
}
