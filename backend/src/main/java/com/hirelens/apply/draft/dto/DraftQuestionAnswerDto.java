package com.hirelens.apply.draft.dto;

import com.hirelens.apply.draft.model.AnswerSourceType;
import com.hirelens.apply.draft.model.DraftQuestionAnswer;
import com.hirelens.apply.draft.model.QuestionInputType;
import com.hirelens.apply.profile.model.SensitivityLevel;
import java.time.Instant;
import java.util.List;

public record DraftQuestionAnswerDto(
        String questionId,
        String questionKey,
        String label,
        QuestionInputType inputType,
        boolean required,
        List<String> options,
        SensitivityLevel sensitivityLevel,
        AnswerSourceType source,
        String answerText,
        boolean confirmedByCandidate,
        Instant confirmedAt,
        List<String> groundingCitations,
        String needsCandidateReason) {

    public static DraftQuestionAnswerDto from(DraftQuestionAnswer qa) {
        return new DraftQuestionAnswerDto(
                qa.getQuestionId(),
                qa.getQuestionKey(),
                qa.getLabel(),
                qa.getInputType(),
                qa.isRequired(),
                qa.getOptions() == null ? List.of() : List.copyOf(qa.getOptions()),
                qa.getSensitivityLevel(),
                qa.getSource(),
                qa.getAnswerText(),
                qa.isConfirmedByCandidate(),
                qa.getConfirmedAt(),
                qa.getGroundingCitations() == null ? List.of() : List.copyOf(qa.getGroundingCitations()),
                qa.getNeedsCandidateReason());
    }
}
