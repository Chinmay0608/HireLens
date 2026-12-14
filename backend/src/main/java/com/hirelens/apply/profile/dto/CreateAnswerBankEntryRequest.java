package com.hirelens.apply.profile.dto;

import com.hirelens.apply.profile.model.AnswerCategory;
import com.hirelens.apply.profile.model.SensitivityLevel;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;

public record CreateAnswerBankEntryRequest(
        @NotNull(message = "category is required")
        AnswerCategory category,

        @NotBlank(message = "questionKey is required")
        @Size(max = 100, message = "questionKey must be at most 100 characters")
        String questionKey,

        @NotBlank(message = "questionLabel is required")
        @Size(max = 250, message = "questionLabel must be at most 250 characters")
        String questionLabel,

        @Size(max = 20, message = "alternativePhrasings must contain at most 20 items")
        List<@Size(max = 250) String> alternativePhrasings,

        @NotBlank(message = "answerValue is required")
        @Size(max = 4000, message = "answerValue must be at most 4000 characters")
        String answerValue,

        @NotNull(message = "sensitivityLevel is required")
        SensitivityLevel sensitivityLevel,

        Boolean requiresConfirmationPerApplication,
        Boolean verifiedByCandidate) {
}
