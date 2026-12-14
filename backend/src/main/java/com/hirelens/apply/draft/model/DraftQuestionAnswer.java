package com.hirelens.apply.draft.model;

import com.hirelens.apply.profile.model.SensitivityLevel;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * Embedded application screening question and its mapped, drafted, or candidate-confirmed answer.
 */
public class DraftQuestionAnswer {

    private String questionId;
    private String questionKey;
    private String label;
    private QuestionInputType inputType = QuestionInputType.TEXT;
    private boolean required;
    private List<String> options = new ArrayList<>();
    private SensitivityLevel sensitivityLevel = SensitivityLevel.STANDARD;
    private AnswerSourceType source = AnswerSourceType.UNANSWERED;
    private String answerText;
    private boolean confirmedByCandidate;
    private Instant confirmedAt;
    private List<String> groundingCitations = new ArrayList<>();
    private String needsCandidateReason;

    public DraftQuestionAnswer() {
    }

    public String getQuestionId() {
        return questionId;
    }

    public void setQuestionId(String questionId) {
        this.questionId = questionId;
    }

    public String getQuestionKey() {
        return questionKey;
    }

    public void setQuestionKey(String questionKey) {
        this.questionKey = questionKey;
    }

    public String getLabel() {
        return label;
    }

    public void setLabel(String label) {
        this.label = label;
    }

    public QuestionInputType getInputType() {
        return inputType == null ? QuestionInputType.TEXT : inputType;
    }

    public void setInputType(QuestionInputType inputType) {
        this.inputType = inputType == null ? QuestionInputType.TEXT : inputType;
    }

    public boolean isRequired() {
        return required;
    }

    public void setRequired(boolean required) {
        this.required = required;
    }

    public List<String> getOptions() {
        return options;
    }

    public void setOptions(List<String> options) {
        this.options = options == null ? new ArrayList<>() : new ArrayList<>(options);
    }

    public SensitivityLevel getSensitivityLevel() {
        return sensitivityLevel == null ? SensitivityLevel.STANDARD : sensitivityLevel;
    }

    public void setSensitivityLevel(SensitivityLevel sensitivityLevel) {
        this.sensitivityLevel = sensitivityLevel == null ? SensitivityLevel.STANDARD : sensitivityLevel;
    }

    public AnswerSourceType getSource() {
        return source == null ? AnswerSourceType.UNANSWERED : source;
    }

    public void setSource(AnswerSourceType source) {
        this.source = source == null ? AnswerSourceType.UNANSWERED : source;
    }

    public String getAnswerText() {
        return answerText;
    }

    public void setAnswerText(String answerText) {
        this.answerText = answerText;
    }

    public boolean isConfirmedByCandidate() {
        return confirmedByCandidate;
    }

    public void setConfirmedByCandidate(boolean confirmedByCandidate) {
        this.confirmedByCandidate = confirmedByCandidate;
    }

    public Instant getConfirmedAt() {
        return confirmedAt;
    }

    public void setConfirmedAt(Instant confirmedAt) {
        this.confirmedAt = confirmedAt;
    }

    public List<String> getGroundingCitations() {
        return groundingCitations;
    }

    public void setGroundingCitations(List<String> groundingCitations) {
        this.groundingCitations = groundingCitations == null
                ? new ArrayList<>()
                : new ArrayList<>(groundingCitations);
    }

    public String getNeedsCandidateReason() {
        return needsCandidateReason;
    }

    public void setNeedsCandidateReason(String needsCandidateReason) {
        this.needsCandidateReason = needsCandidateReason;
    }
}
