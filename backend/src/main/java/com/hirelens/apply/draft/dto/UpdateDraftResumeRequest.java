package com.hirelens.apply.draft.dto;

import com.hirelens.apply.draft.model.DraftResumeSourceType;
import jakarta.validation.constraints.NotBlank;

/**
 * Request body for {@code PATCH /api/v1/apply/drafts/{draftId}/resume}.
 */
public record UpdateDraftResumeRequest(
        @NotBlank(message = "resumeId is required.") String resumeId,
        String fixerSessionId,
        DraftResumeSourceType sourceType) {
}
