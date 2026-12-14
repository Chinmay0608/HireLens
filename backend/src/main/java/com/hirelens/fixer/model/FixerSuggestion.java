package com.hirelens.fixer.model;

import com.hirelens.agent.fixer.FixerChangeType;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

public class FixerSuggestion {

    private String id;
    private String sectionId;
    private String originalText;
    private String proposedText;
    private String activeText;
    private boolean manuallyEdited;
    private String reason;
    private String relatedJobRequirement;
    private String supportingEvidence;
    private FixerChangeType changeType;
    private int confidenceScore;
    private boolean safeToAutoApply;
    private boolean requiresCandidateConfirmation;
    private SuggestionStatus status = SuggestionStatus.PENDING;
    private Instant decidedAt;
    private List<SuggestionRevision> revisionHistory = new ArrayList<>();

    public FixerSuggestion() {
    }

    public FixerSuggestion(
            String id,
            String sectionId,
            String originalText,
            String proposedText,
            String reason,
            String relatedJobRequirement,
            String supportingEvidence,
            FixerChangeType changeType,
            int confidenceScore,
            boolean safeToAutoApply,
            boolean requiresCandidateConfirmation,
            Instant generatedAt) {
        this.id = id;
        this.sectionId = sectionId;
        this.originalText = originalText;
        this.proposedText = proposedText;
        this.activeText = proposedText;
        this.manuallyEdited = false;
        this.reason = reason;
        this.relatedJobRequirement = relatedJobRequirement;
        this.supportingEvidence = supportingEvidence;
        this.changeType = changeType;
        this.confidenceScore = confidenceScore;
        this.safeToAutoApply = safeToAutoApply;
        this.requiresCandidateConfirmation = requiresCandidateConfirmation;
        this.status = SuggestionStatus.PENDING;
        this.revisionHistory.add(new SuggestionRevision(
                1, "GENERATED", originalText, proposedText, generatedAt));
    }

    public void approve(Instant now) {
        this.status = SuggestionStatus.APPROVED;
        this.decidedAt = now;
        this.revisionHistory.add(new SuggestionRevision(
                revisionHistory.size() + 1, "APPROVED", this.activeText, this.activeText, now));
    }

    public void reject(Instant now) {
        this.status = SuggestionStatus.REJECTED;
        this.decidedAt = now;
        this.revisionHistory.add(new SuggestionRevision(
                revisionHistory.size() + 1, "REJECTED", this.activeText, this.activeText, now));
    }

    public void editText(String updatedText, boolean approveAfterEdit, Instant now) {
        String previous = this.activeText;
        this.activeText = updatedText;
        this.manuallyEdited = true;
        this.revisionHistory.add(new SuggestionRevision(
                revisionHistory.size() + 1, "EDITED", previous, updatedText, now));
        if (approveAfterEdit) {
            approve(now);
        }
    }

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public String getSectionId() {
        return sectionId;
    }

    public void setSectionId(String sectionId) {
        this.sectionId = sectionId;
    }

    public String getOriginalText() {
        return originalText;
    }

    public void setOriginalText(String originalText) {
        this.originalText = originalText;
    }

    public String getProposedText() {
        return proposedText;
    }

    public void setProposedText(String proposedText) {
        this.proposedText = proposedText;
    }

    public String getActiveText() {
        return activeText;
    }

    public void setActiveText(String activeText) {
        this.activeText = activeText;
    }

    public boolean isManuallyEdited() {
        return manuallyEdited;
    }

    public void setManuallyEdited(boolean manuallyEdited) {
        this.manuallyEdited = manuallyEdited;
    }

    public String getReason() {
        return reason;
    }

    public void setReason(String reason) {
        this.reason = reason;
    }

    public String getRelatedJobRequirement() {
        return relatedJobRequirement;
    }

    public void setRelatedJobRequirement(String relatedJobRequirement) {
        this.relatedJobRequirement = relatedJobRequirement;
    }

    public String getSupportingEvidence() {
        return supportingEvidence;
    }

    public void setSupportingEvidence(String supportingEvidence) {
        this.supportingEvidence = supportingEvidence;
    }

    public FixerChangeType getChangeType() {
        return changeType;
    }

    public void setChangeType(FixerChangeType changeType) {
        this.changeType = changeType;
    }

    public int getConfidenceScore() {
        return confidenceScore;
    }

    public void setConfidenceScore(int confidenceScore) {
        this.confidenceScore = confidenceScore;
    }

    public boolean isSafeToAutoApply() {
        return safeToAutoApply;
    }

    public void setSafeToAutoApply(boolean safeToAutoApply) {
        this.safeToAutoApply = safeToAutoApply;
    }

    public boolean isRequiresCandidateConfirmation() {
        return requiresCandidateConfirmation;
    }

    public void setRequiresCandidateConfirmation(boolean requiresCandidateConfirmation) {
        this.requiresCandidateConfirmation = requiresCandidateConfirmation;
    }

    public SuggestionStatus getStatus() {
        return status;
    }

    public void setStatus(SuggestionStatus status) {
        this.status = status;
    }

    public Instant getDecidedAt() {
        return decidedAt;
    }

    public void setDecidedAt(Instant decidedAt) {
        this.decidedAt = decidedAt;
    }

    public List<SuggestionRevision> getRevisionHistory() {
        return revisionHistory;
    }

    public void setRevisionHistory(List<SuggestionRevision> revisionHistory) {
        this.revisionHistory = revisionHistory != null ? revisionHistory : new ArrayList<>();
    }
}
