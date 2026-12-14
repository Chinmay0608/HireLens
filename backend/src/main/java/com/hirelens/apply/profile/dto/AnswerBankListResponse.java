package com.hirelens.apply.profile.dto;

import java.util.List;

public record AnswerBankListResponse(
        List<AnswerBankEntryResponse> items,
        long totalCount,
        int page,
        int size,
        boolean hasMore) {
}
