package com.hirelens.apply.profile.dto;

import com.hirelens.apply.profile.model.AnswerCategory;
import com.hirelens.apply.profile.model.SensitivityLevel;
import jakarta.validation.constraints.Size;
import java.util.List;

public record UpdateAnswerBankEntryRequest(
        AnswerCategory category,

        @Size(max = 100, message = "questionKey must be at most 100 characters")
        String questionKey,

        @Size(max = 250, message = "questionLabel must be at most 250 characters")
        String questionLabel,

        @Size(max = 20, message = "alternativePhrasings must contain at most 20 items")
        List<@Size(max = 250) String> alternativePhrasings,

        @Size(max = 4000, message = "answerValue must be at most 4000 characters")
        String answerValue,

        SensitivityLevel sensitivityLevel,
        Boolean requiresConfirmationPerApplication,
        Boolean verifiedByCandidate) {
}
