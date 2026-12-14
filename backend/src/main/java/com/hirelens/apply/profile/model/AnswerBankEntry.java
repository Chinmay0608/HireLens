package com.hirelens.apply.profile.model;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.Id;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.index.CompoundIndexes;
import org.springframework.data.mongodb.core.mapping.Document;

/**
 * Reusable candidate-owned answer for recurring job application screening questions.
 */
@Document(collection = "application_answer_bank")
@CompoundIndexes({
    @CompoundIndex(name = "idx_answer_bank_owner_category_key", def = "{'ownerId': 1, 'category': 1, 'questionKey': 1}"),
    @CompoundIndex(name = "idx_answer_bank_owner_key_unique", def = "{'ownerId': 1, 'questionKey': 1}", unique = true),
    @CompoundIndex(name = "idx_answer_bank_owner_updated", def = "{'ownerId': 1, 'updatedAt': -1}")
})
public class AnswerBankEntry {

    @Id
    private String id;

    private String ownerId;
    private AnswerCategory category;
    private String questionKey;
    private String questionLabel;
    private List<String> alternativePhrasings = new ArrayList<>();
    private String answerValue;
    private SensitivityLevel sensitivityLevel = SensitivityLevel.STANDARD;
    private boolean requiresConfirmationPerApplication;
    private boolean verifiedByCandidate;

    @CreatedDate
    private Instant createdAt;

    @LastModifiedDate
    private Instant updatedAt;

    public AnswerBankEntry() {
    }

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public String getOwnerId() {
        return ownerId;
    }

    public void setOwnerId(String ownerId) {
        this.ownerId = ownerId;
    }

    public AnswerCategory getCategory() {
        return category;
    }

    public void setCategory(AnswerCategory category) {
        this.category = category;
    }

    public String getQuestionKey() {
        return questionKey;
    }

    public void setQuestionKey(String questionKey) {
        this.questionKey = questionKey;
    }

    public String getQuestionLabel() {
        return questionLabel;
    }

    public void setQuestionLabel(String questionLabel) {
        this.questionLabel = questionLabel;
    }

    public List<String> getAlternativePhrasings() {
        return alternativePhrasings;
    }

    public void setAlternativePhrasings(List<String> alternativePhrasings) {
        this.alternativePhrasings = alternativePhrasings == null
                ? new ArrayList<>()
                : new ArrayList<>(alternativePhrasings);
    }

    public String getAnswerValue() {
        return answerValue;
    }

    public void setAnswerValue(String answerValue) {
        this.answerValue = answerValue;
    }

    public SensitivityLevel getSensitivityLevel() {
        return sensitivityLevel;
    }

    public void setSensitivityLevel(SensitivityLevel sensitivityLevel) {
        this.sensitivityLevel = sensitivityLevel == null ? SensitivityLevel.STANDARD : sensitivityLevel;
        if (this.sensitivityLevel.isMandatoryPerApplicationConfirmation()) {
            this.requiresConfirmationPerApplication = true;
        }
    }

    public boolean isRequiresConfirmationPerApplication() {
        return requiresConfirmationPerApplication
                || (sensitivityLevel != null && sensitivityLevel.isMandatoryPerApplicationConfirmation());
    }

    public void setRequiresConfirmationPerApplication(boolean requiresConfirmationPerApplication) {
        if (this.sensitivityLevel != null && this.sensitivityLevel.isMandatoryPerApplicationConfirmation()) {
            this.requiresConfirmationPerApplication = true;
        } else {
            this.requiresConfirmationPerApplication = requiresConfirmationPerApplication;
        }
    }

    public boolean isVerifiedByCandidate() {
        return verifiedByCandidate;
    }

    public void setVerifiedByCandidate(boolean verifiedByCandidate) {
        this.verifiedByCandidate = verifiedByCandidate;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(Instant createdAt) {
        this.createdAt = createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(Instant updatedAt) {
        this.updatedAt = updatedAt;
    }
}
