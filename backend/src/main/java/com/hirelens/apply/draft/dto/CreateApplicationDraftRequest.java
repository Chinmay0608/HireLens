package com.hirelens.apply.draft.dto;

import com.hirelens.apply.draft.model.DraftResumeSourceType;
import jakarta.validation.constraints.NotBlank;

/**
 * Request body for {@code POST /api/v1/apply/drafts}.
 */
public record CreateApplicationDraftRequest(
        @NotBlank(message = "jobId is required.") String jobId,
        @NotBlank(message = "resumeId is required.") String resumeId,
        String fixerSessionId,
        DraftResumeSourceType sourceType) {
}
