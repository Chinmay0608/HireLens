package com.hirelens.apply.profile.dto;

import com.hirelens.apply.profile.model.AnswerBankEntry;
import com.hirelens.apply.profile.model.AnswerCategory;
import com.hirelens.apply.profile.model.SensitivityLevel;
import java.time.Instant;
import java.util.List;

public record AnswerBankEntryResponse(
        String id,
        AnswerCategory category,
        String questionKey,
        String questionLabel,
        List<String> alternativePhrasings,
        String answerValue,
        SensitivityLevel sensitivityLevel,
        boolean requiresConfirmationPerApplication,
        boolean verifiedByCandidate,
        Instant createdAt,
        Instant updatedAt) {

    public static AnswerBankEntryResponse from(AnswerBankEntry entry) {
        return new AnswerBankEntryResponse(
                entry.getId(),
                entry.getCategory(),
                entry.getQuestionKey(),
                entry.getQuestionLabel(),
                entry.getAlternativePhrasings() == null ? List.of() : List.copyOf(entry.getAlternativePhrasings()),
                entry.getAnswerValue(),
                entry.getSensitivityLevel(),
                entry.isRequiresConfirmationPerApplication(),
                entry.isVerifiedByCandidate(),
                entry.getCreatedAt(),
                entry.getUpdatedAt());
    }
}
