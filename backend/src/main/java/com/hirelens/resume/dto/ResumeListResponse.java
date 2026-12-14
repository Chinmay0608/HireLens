package com.hirelens.resume.dto;

import java.util.List;

public record ResumeListResponse(
        List<ResumeSummaryResponse> items,
        long totalCount,
        int page,
        int size,
        boolean hasMore) {

    public ResumeListResponse(List<ResumeSummaryResponse> items, int totalCount) {
        this(items, totalCount, 0, Math.max(1, items.size()), false);
    }
}
