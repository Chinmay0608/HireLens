package com.hirelens.analysis.model;

import com.hirelens.agent.reviewer.AtsGatekeeperReport;
import com.hirelens.ai.AiExecutionMetadata;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.index.CompoundIndexes;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

@Document(collection = "analyses")
@CompoundIndexes({
    @CompoundIndex(name = "idx_analyses_owner_created", def = "{'ownerId': 1, 'createdAt': -1}"),
    @CompoundIndex(name = "idx_analyses_owner_resume", def = "{'ownerId': 1, 'resumeId': 1}")
})
public class Analysis {

    public static final String MODE_SINGLE_AGENT = "SINGLE_AGENT";
    public static final String MODE_MULTI_AGENT = "MULTI_AGENT";

    @Id
    private String id;

    @Indexed
    private String ownerId;

    private String resumeId;
    private String resumeFileName;
    private boolean resumeDeleted;
    private Instant resumeDeletedAt;
    private Map<String, Object> resumeSnapshot;

    private String jobTitle;
    private String jobDescription;
    private String jobDescriptionHash;
    private String seniorityLevel;
    private String executionMode = MODE_SINGLE_AGENT;

    private AnalysisStatus analysisStatus;
    private AtsGatekeeperReport atsGatekeeperReport;
    private AiExecutionMetadata modelMetadata;

    private int lastEventSequence;
    private Map<String, AgentExecutionRecord> agentExecutions = new LinkedHashMap<>();
    private Map<String, Object> agentReports = new LinkedHashMap<>();
    private FinalHiringReport finalHiringReport;
    private List<AnalysisProgressEvent> progressEvents = new ArrayList<>();
    private String failureReason;

    @CreatedDate
    private Instant createdAt;

    private Instant lastProgressAt;

    private Instant completedAt;

    public Analysis() {
    }

    public Analysis(
            String ownerId,
            String resumeId,
            String resumeFileName,
            String jobTitle,
            String jobDescription,
            String jobDescriptionHash,
            AnalysisStatus analysisStatus,
            AtsGatekeeperReport atsGatekeeperReport,
            AiExecutionMetadata modelMetadata,
            Instant createdAt,
            Instant completedAt) {
        this.ownerId = ownerId;
        this.resumeId = resumeId;
        this.resumeFileName = resumeFileName;
        this.jobTitle = jobTitle;
        this.jobDescription = jobDescription;
        this.jobDescriptionHash = jobDescriptionHash;
        this.analysisStatus = analysisStatus;
        this.atsGatekeeperReport = atsGatekeeperReport;
        this.modelMetadata = modelMetadata;
        this.createdAt = createdAt;
        this.completedAt = completedAt;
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

    public String getResumeId() {
        return resumeId;
    }

    public void setResumeId(String resumeId) {
        this.resumeId = resumeId;
    }

    public String getResumeFileName() {
        return resumeFileName;
    }

    public void setResumeFileName(String resumeFileName) {
        this.resumeFileName = resumeFileName;
    }

    public boolean isResumeDeleted() {
        return resumeDeleted;
    }

    public void setResumeDeleted(boolean resumeDeleted) {
        this.resumeDeleted = resumeDeleted;
    }

    public Instant getResumeDeletedAt() {
        return resumeDeletedAt;
    }

    public void setResumeDeletedAt(Instant resumeDeletedAt) {
        this.resumeDeletedAt = resumeDeletedAt;
    }

    public Map<String, Object> getResumeSnapshot() {
        return resumeSnapshot;
    }

    public void setResumeSnapshot(Map<String, Object> resumeSnapshot) {
        this.resumeSnapshot = resumeSnapshot;
    }

    public String getJobTitle() {
        return jobTitle;
    }

    public void setJobTitle(String jobTitle) {
        this.jobTitle = jobTitle;
    }

    public String getJobDescription() {
        return jobDescription;
    }

    public void setJobDescription(String jobDescription) {
        this.jobDescription = jobDescription;
    }

    public String getJobDescriptionHash() {
        return jobDescriptionHash;
    }

    public void setJobDescriptionHash(String jobDescriptionHash) {
        this.jobDescriptionHash = jobDescriptionHash;
    }

    public AnalysisStatus getAnalysisStatus() {
        return analysisStatus;
    }

    public void setAnalysisStatus(AnalysisStatus analysisStatus) {
        this.analysisStatus = analysisStatus;
    }

    public AtsGatekeeperReport getAtsGatekeeperReport() {
        return atsGatekeeperReport;
    }

    public void setAtsGatekeeperReport(AtsGatekeeperReport atsGatekeeperReport) {
        this.atsGatekeeperReport = atsGatekeeperReport;
    }

    public AiExecutionMetadata getModelMetadata() {
        return modelMetadata;
    }

    public void setModelMetadata(AiExecutionMetadata modelMetadata) {
        this.modelMetadata = modelMetadata;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(Instant createdAt) {
        this.createdAt = createdAt;
    }

    public Instant getCompletedAt() {
        return completedAt;
    }

    public void setCompletedAt(Instant completedAt) {
        this.completedAt = completedAt;
    }

    public String getSeniorityLevel() {
        return seniorityLevel;
    }

    public void setSeniorityLevel(String seniorityLevel) {
        this.seniorityLevel = seniorityLevel;
    }

    public String getExecutionMode() {
        return executionMode;
    }

    public void setExecutionMode(String executionMode) {
        this.executionMode = executionMode;
    }

    public int getLastEventSequence() {
        return lastEventSequence;
    }

    public void setLastEventSequence(int lastEventSequence) {
        this.lastEventSequence = lastEventSequence;
    }

    public Map<String, AgentExecutionRecord> getAgentExecutions() {
        return agentExecutions;
    }

    public void setAgentExecutions(Map<String, AgentExecutionRecord> agentExecutions) {
        this.agentExecutions = agentExecutions != null ? agentExecutions : new LinkedHashMap<>();
    }

    public Map<String, Object> getAgentReports() {
        return agentReports;
    }

    public void setAgentReports(Map<String, Object> agentReports) {
        this.agentReports = agentReports != null ? agentReports : new LinkedHashMap<>();
    }

    public FinalHiringReport getFinalHiringReport() {
        return finalHiringReport;
    }

    public void setFinalHiringReport(FinalHiringReport finalHiringReport) {
        this.finalHiringReport = finalHiringReport;
    }

    public List<AnalysisProgressEvent> getProgressEvents() {
        return progressEvents;
    }

    public void setProgressEvents(List<AnalysisProgressEvent> progressEvents) {
        this.progressEvents = progressEvents != null ? progressEvents : new ArrayList<>();
    }

    public String getFailureReason() {
        return failureReason;
    }

    public void setFailureReason(String failureReason) {
        this.failureReason = failureReason;
    }

    public Instant getLastProgressAt() {
        return lastProgressAt;
    }

    public void setLastProgressAt(Instant lastProgressAt) {
        this.lastProgressAt = lastProgressAt;
    }
}
