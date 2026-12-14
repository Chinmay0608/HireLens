package com.hirelens.fixer.model;

import com.hirelens.ai.AiExecutionMetadata;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.index.CompoundIndexes;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

@Document(collection = "resume_fixer_sessions")
@CompoundIndexes({
    @CompoundIndex(name = "idx_fixer_owner_created", def = "{'ownerId': 1, 'createdAt': -1}"),
    @CompoundIndex(name = "idx_fixer_owner_analysis", def = "{'ownerId': 1, 'analysisId': 1}"),
    @CompoundIndex(name = "idx_fixer_owner_resume", def = "{'ownerId': 1, 'resumeId': 1}")
})
public class ResumeFixerSession {

    @Id
    private String id;

    @Indexed
    private String ownerId;

    private String analysisId;
    private String resumeId;
    private String originalFileName;
    private String originalDocumentType;
    private Integer originalPageCount;
    private String jobTitle;

    /**
     * Immutable snapshot of the original resume text captured when the fixer session was created.
     * The source Resume document is never modified by Phase 6 operations.
     */
    private String originalResumeText;
    private List<String> detectedSections = new ArrayList<>();

    private String optimizationSummary;
    private List<FixerSuggestion> suggestions = new ArrayList<>();
    private List<MissingSkillRecommendation> missingSkillRecommendations = new ArrayList<>();
    private int rejectedByGuardrailCount;
    private AiExecutionMetadata modelMetadata;
    private int revisionNumber = 1;

    private FixerSessionStatus sessionStatus = FixerSessionStatus.ACTIVE;
    private boolean resumeDeleted;
    private Instant invalidatedAt;
    private String invalidationReason;

    @CreatedDate
    private Instant createdAt;
    private Instant updatedAt;

    public ResumeFixerSession() {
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

    public String getAnalysisId() {
        return analysisId;
    }

    public void setAnalysisId(String analysisId) {
        this.analysisId = analysisId;
    }

    public String getResumeId() {
        return resumeId;
    }

    public void setResumeId(String resumeId) {
        this.resumeId = resumeId;
    }

    public String getOriginalFileName() {
        return originalFileName;
    }

    public void setOriginalFileName(String originalFileName) {
        this.originalFileName = originalFileName;
    }

    public String getOriginalDocumentType() {
        return originalDocumentType;
    }

    public void setOriginalDocumentType(String originalDocumentType) {
        this.originalDocumentType = originalDocumentType;
    }

    public Integer getOriginalPageCount() {
        return originalPageCount;
    }

    public void setOriginalPageCount(Integer originalPageCount) {
        this.originalPageCount = originalPageCount;
    }

    public String getJobTitle() {
        return jobTitle;
    }

    public void setJobTitle(String jobTitle) {
        this.jobTitle = jobTitle;
    }

    public String getOriginalResumeText() {
        return originalResumeText;
    }

    public void setOriginalResumeText(String originalResumeText) {
        this.originalResumeText = originalResumeText;
    }

    public List<String> getDetectedSections() {
        return detectedSections;
    }

    public void setDetectedSections(List<String> detectedSections) {
        this.detectedSections = detectedSections != null ? detectedSections : new ArrayList<>();
    }

    public String getOptimizationSummary() {
        return optimizationSummary;
    }

    public void setOptimizationSummary(String optimizationSummary) {
        this.optimizationSummary = optimizationSummary;
    }

    public List<FixerSuggestion> getSuggestions() {
        return suggestions;
    }

    public void setSuggestions(List<FixerSuggestion> suggestions) {
        this.suggestions = suggestions != null ? suggestions : new ArrayList<>();
    }

    public List<MissingSkillRecommendation> getMissingSkillRecommendations() {
        return missingSkillRecommendations;
    }

    public void setMissingSkillRecommendations(List<MissingSkillRecommendation> missingSkillRecommendations) {
        this.missingSkillRecommendations = missingSkillRecommendations != null
                ? missingSkillRecommendations
                : new ArrayList<>();
    }

    public int getRejectedByGuardrailCount() {
        return rejectedByGuardrailCount;
    }

    public void setRejectedByGuardrailCount(int rejectedByGuardrailCount) {
        this.rejectedByGuardrailCount = rejectedByGuardrailCount;
    }

    public AiExecutionMetadata getModelMetadata() {
        return modelMetadata;
    }

    public void setModelMetadata(AiExecutionMetadata modelMetadata) {
        this.modelMetadata = modelMetadata;
    }

    public int getRevisionNumber() {
        return revisionNumber;
    }

    public void setRevisionNumber(int revisionNumber) {
        this.revisionNumber = revisionNumber;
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

    public FixerSessionStatus getSessionStatus() {
        return sessionStatus != null ? sessionStatus : FixerSessionStatus.ACTIVE;
    }

    public void setSessionStatus(FixerSessionStatus sessionStatus) {
        this.sessionStatus = sessionStatus != null ? sessionStatus : FixerSessionStatus.ACTIVE;
    }

    public boolean isResumeDeleted() {
        return resumeDeleted;
    }

    public void setResumeDeleted(boolean resumeDeleted) {
        this.resumeDeleted = resumeDeleted;
    }

    public Instant getInvalidatedAt() {
        return invalidatedAt;
    }

    public void setInvalidatedAt(Instant invalidatedAt) {
        this.invalidatedAt = invalidatedAt;
    }

    public String getInvalidationReason() {
        return invalidationReason;
    }

    public void setInvalidationReason(String invalidationReason) {
        this.invalidationReason = invalidationReason;
    }

    public boolean isInvalidated() {
        return getSessionStatus() == FixerSessionStatus.INVALIDATED || resumeDeleted;
    }
}
