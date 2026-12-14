package com.hirelens.apply.draft.dto;

import java.util.List;

/**
 * Request body for {@code POST /api/v1/apply/drafts/{draftId}/questions/draft-ai}.
 */
public record DraftAiAnswersRequest(
        List<String> questionIds) {
}
