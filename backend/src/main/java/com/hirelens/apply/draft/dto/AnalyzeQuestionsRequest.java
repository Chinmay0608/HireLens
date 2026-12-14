package com.hirelens.apply.draft.dto;

import com.hirelens.apply.draft.model.QuestionInputType;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;
import java.util.List;

/**
 * Request body for {@code POST /api/v1/apply/drafts/{draftId}/questions/analyze}.
 */
public record AnalyzeQuestionsRequest(
        @NotEmpty(message = "At least one screening question is required.")
        @Size(max = 50, message = "At most 50 questions can be analyzed in a single request.")
        @Valid List<IncomingQuestionDto> questions) {

    public record IncomingQuestionDto(
            String questionKey,
            @NotBlank(message = "Question label is required.") String label,
            QuestionInputType inputType,
            boolean required,
            List<String> options) {
    }
}
