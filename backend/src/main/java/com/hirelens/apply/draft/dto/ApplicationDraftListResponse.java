package com.hirelens.apply.draft.dto;

import java.util.List;

/**
 * Paginated list response for {@code GET /api/v1/apply/drafts}.
 */
public record ApplicationDraftListResponse(
        List<ApplicationDraftResponse> items,
        long totalCount,
        int page,
        int size,
        boolean hasMore) {
}
