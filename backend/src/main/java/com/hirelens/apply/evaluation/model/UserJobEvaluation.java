package com.hirelens.apply.evaluation.model;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.index.CompoundIndexes;
import org.springframework.data.mongodb.core.mapping.Document;

/**
 * Per-user deterministic evaluation of a {@code DiscoveredJob} across eligibility policy,
 * 5-state compensation classification, and profile-driven stack/role fit scoring.
 */
@Document(collection = "user_job_evaluations")
@CompoundIndexes({
    @CompoundIndex(name = "idx_user_job_eval_owner_job_unique", def = "{'ownerId': 1, 'jobId': 1}", unique = true),
    @CompoundIndex(name = "idx_user_job_eval_owner_workflow_fit", def = "{'ownerId': 1, 'workflowStatus': 1, 'fitScore': -1}"),
    @CompoundIndex(name = "idx_user_job_eval_owner_salary_fit", def = "{'ownerId': 1, 'salaryClassification': 1, 'fitScore': -1}"),
    @CompoundIndex(name = "idx_user_job_eval_owner_elig_evalat", def = "{'ownerId': 1, 'eligibilityStatus': 1, 'evaluatedAt': -1}")
})
public class UserJobEvaluation {

    @Id
    private String id;

    private String ownerId;
    private String jobId;
    private String canonicalJobFingerprint;

    // Denormalized job snapshot fields for fast Phase 4 listing
    private String company;
    private String title;
    private List<String> locations = new ArrayList<>();
    private String workplaceType;
    private boolean isRemoteClaimed;
    private String provider;
    private String canonicalApplyUrl;
    private String publishedAt;
    private String applicationDeadline;
    private boolean jobIsActive = true;

    // Workflow & eligibility
    private JobWorkflowStatus workflowStatus = JobWorkflowStatus.EVALUATED;
    private EligibilityStatus eligibilityStatus = EligibilityStatus.ELIGIBLE;
    private List<EligibilityReason> eligibilityReasons = new ArrayList<>();

    // Mandatory 5-state compensation classification
    private SalaryClassification salaryClassification = SalaryClassification.UNDISCLOSED;
    private Double parsedMinInrLpa;
    private Double parsedMaxInrLpa;
    private List<String> salaryEvidenceSnippets = new ArrayList<>();
    private String salaryExplanation;

    // Deterministic stack & role fit scoring
    private int fitScore;
    private List<String> matchedCoreSkills = new ArrayList<>();
    private List<String> matchedAdjacentSkills = new ArrayList<>();
    private List<String> missingSkills = new ArrayList<>();
    private List<String> fitReasons = new ArrayList<>();

    private String policyVersionHash;
    private Instant evaluatedAt;
    private Instant updatedAt;

    public UserJobEvaluation() {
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

    public String getJobId() {
        return jobId;
    }

    public void setJobId(String jobId) {
        this.jobId = jobId;
    }

    public String getCanonicalJobFingerprint() {
        return canonicalJobFingerprint;
    }

    public void setCanonicalJobFingerprint(String canonicalJobFingerprint) {
        this.canonicalJobFingerprint = canonicalJobFingerprint;
    }

    public String getCompany() {
        return company;
    }

    public void setCompany(String company) {
        this.company = company;
    }

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public List<String> getLocations() {
        return locations;
    }

    public void setLocations(List<String> locations) {
        this.locations = locations == null ? new ArrayList<>() : new ArrayList<>(locations);
    }

    public String getWorkplaceType() {
        return workplaceType;
    }

    public void setWorkplaceType(String workplaceType) {
        this.workplaceType = workplaceType;
    }

    public boolean isRemoteClaimed() {
        return isRemoteClaimed;
    }

    public void setRemoteClaimed(boolean remoteClaimed) {
        isRemoteClaimed = remoteClaimed;
    }

    public String getProvider() {
        return provider;
    }

    public void setProvider(String provider) {
        this.provider = provider;
    }

    public String getCanonicalApplyUrl() {
        return canonicalApplyUrl;
    }

    public void setCanonicalApplyUrl(String canonicalApplyUrl) {
        this.canonicalApplyUrl = canonicalApplyUrl;
    }

    public String getPublishedAt() {
        return publishedAt;
    }

    public void setPublishedAt(String publishedAt) {
        this.publishedAt = publishedAt;
    }

    public String getApplicationDeadline() {
        return applicationDeadline;
    }

    public void setApplicationDeadline(String applicationDeadline) {
        this.applicationDeadline = applicationDeadline;
    }

    public boolean isJobIsActive() {
        return jobIsActive;
    }

    public void setJobIsActive(boolean jobIsActive) {
        this.jobIsActive = jobIsActive;
    }

    public JobWorkflowStatus getWorkflowStatus() {
        return workflowStatus;
    }

    public void setWorkflowStatus(JobWorkflowStatus workflowStatus) {
        this.workflowStatus = workflowStatus == null ? JobWorkflowStatus.EVALUATED : workflowStatus;
    }

    public EligibilityStatus getEligibilityStatus() {
        return eligibilityStatus;
    }

    public void setEligibilityStatus(EligibilityStatus eligibilityStatus) {
        this.eligibilityStatus = eligibilityStatus;
    }

    public List<EligibilityReason> getEligibilityReasons() {
        return eligibilityReasons;
    }

    public void setEligibilityReasons(List<EligibilityReason> eligibilityReasons) {
        this.eligibilityReasons = eligibilityReasons == null ? new ArrayList<>() : new ArrayList<>(eligibilityReasons);
    }

    public SalaryClassification getSalaryClassification() {
        return salaryClassification;
    }

    public void setSalaryClassification(SalaryClassification salaryClassification) {
        this.salaryClassification = salaryClassification;
    }

    public Double getParsedMinInrLpa() {
        return parsedMinInrLpa;
    }

    public void setParsedMinInrLpa(Double parsedMinInrLpa) {
        this.parsedMinInrLpa = parsedMinInrLpa;
    }

    public Double getParsedMaxInrLpa() {
        return parsedMaxInrLpa;
    }

    public void setParsedMaxInrLpa(Double parsedMaxInrLpa) {
        this.parsedMaxInrLpa = parsedMaxInrLpa;
    }

    public List<String> getSalaryEvidenceSnippets() {
        return salaryEvidenceSnippets;
    }

    public void setSalaryEvidenceSnippets(List<String> salaryEvidenceSnippets) {
        this.salaryEvidenceSnippets = salaryEvidenceSnippets == null ? new ArrayList<>() : new ArrayList<>(salaryEvidenceSnippets);
    }

    public String getSalaryExplanation() {
        return salaryExplanation;
    }

    public void setSalaryExplanation(String salaryExplanation) {
        this.salaryExplanation = salaryExplanation;
    }

    public int getFitScore() {
        return fitScore;
    }

    public void setFitScore(int fitScore) {
        this.fitScore = fitScore;
    }

    public List<String> getMatchedCoreSkills() {
        return matchedCoreSkills;
    }

    public void setMatchedCoreSkills(List<String> matchedCoreSkills) {
        this.matchedCoreSkills = matchedCoreSkills == null ? new ArrayList<>() : new ArrayList<>(matchedCoreSkills);
    }

    public List<String> getMatchedAdjacentSkills() {
        return matchedAdjacentSkills;
    }

    public void setMatchedAdjacentSkills(List<String> matchedAdjacentSkills) {
        this.matchedAdjacentSkills = matchedAdjacentSkills == null ? new ArrayList<>() : new ArrayList<>(matchedAdjacentSkills);
    }

    public List<String> getMissingSkills() {
        return missingSkills;
    }

    public void setMissingSkills(List<String> missingSkills) {
        this.missingSkills = missingSkills == null ? new ArrayList<>() : new ArrayList<>(missingSkills);
    }

    public List<String> getFitReasons() {
        return fitReasons;
    }

    public void setFitReasons(List<String> fitReasons) {
        this.fitReasons = fitReasons == null ? new ArrayList<>() : new ArrayList<>(fitReasons);
    }

    public String getPolicyVersionHash() {
        return policyVersionHash;
    }

    public void setPolicyVersionHash(String policyVersionHash) {
        this.policyVersionHash = policyVersionHash;
    }

    public Instant getEvaluatedAt() {
        return evaluatedAt;
    }

    public void setEvaluatedAt(Instant evaluatedAt) {
        this.evaluatedAt = evaluatedAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(Instant updatedAt) {
        this.updatedAt = updatedAt;
    }
}
