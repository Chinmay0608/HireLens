package com.hirelens.apply.draft.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;
import java.util.List;

/**
 * Request body for {@code PATCH /api/v1/apply/drafts/{draftId}/answers}.
 */
public record UpdateDraftAnswersRequest(
        @NotEmpty(message = "At least one answer patch is required.")
        @Size(max = 50, message = "At most 50 answers can be updated in a single request.")
        @Valid List<AnswerPatchDto> answers,
        boolean saveVerifiedToAnswerBank) {

    public record AnswerPatchDto(
            @NotBlank(message = "questionId is required.") String questionId,
            String answerText,
            Boolean confirmedByCandidate) {
    }
}
