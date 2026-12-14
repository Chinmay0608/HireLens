package com.hirelens.apply.autopilot.model;

import com.hirelens.apply.evaluation.model.SalaryClassification;
import com.hirelens.apply.profile.model.SensitivityLevel;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.mapping.Document;

/**
 * Single-command HireLens Apply Autopilot session tracking queued jobs, live browser autofill
 * progress, interactive unknown-question prompts, and daily progress counters.
 */
@Document(collection = "autopilot_sessions")
@CompoundIndex(
        name = "idx_autopilot_sessions_owner_status_updated",
        def = "{'ownerId': 1, 'status': 1, 'updatedAt': -1}")
public class AutopilotSession {

    @Id
    private String id;

    private String ownerId;
    private String commandPrompt;
    private String resumeId;
    private int dailyTarget = 50;
    private boolean includeUndisclosed = true;
    private Double parsedMinCtcLpa;
    private List<String> parsedRoleKeywords = new ArrayList<>();
    private AutopilotSessionStatus status = AutopilotSessionStatus.RUNNING;
    private AutopilotStats stats = new AutopilotStats();
    private List<AutopilotJobItem> activeQueue = new ArrayList<>();
    private List<AutopilotActivityEntry> activityFeed = new ArrayList<>();
    private Instant createdAt;
    private Instant updatedAt;

    public AutopilotSession() {
    }

    public void recalculateStats() {
        int inProgress = 0;
        int ready = 0;
        int submitted = 0;
        int skipped = 0;
        for (AutopilotJobItem item : activeQueue) {
            if (item == null || item.getItemStatus() == null) continue;
            switch (item.getItemStatus()) {
                case OPENING_BROWSER, AUTOFILLING, NEEDS_USER_INPUT -> inProgress++;
                case READY_FOR_USER_SUBMIT -> ready++;
                case SUBMITTED -> submitted++;
                case SKIPPED_CAPTCHA_OR_AUTH, FAILED -> skipped++;
                case QUEUED -> { }
            }
        }
        if (stats == null) {
            stats = new AutopilotStats();
        }
        stats.setMatchedCount(activeQueue.size());
        stats.setInProgressCount(inProgress);
        stats.setReadyToSubmitCount(ready);
        stats.setSubmittedCount(submitted);
        stats.setSkippedCount(skipped);
    }

    public void appendActivity(String level, String message, String jobId) {
        if (activityFeed == null) {
            activityFeed = new ArrayList<>();
        }
        activityFeed.add(new AutopilotActivityEntry(Instant.now(), level, message, jobId));
        if (activityFeed.size() > 60) {
            activityFeed = new ArrayList<>(activityFeed.subList(activityFeed.size() - 60, activityFeed.size()));
        }
    }

    public static class AutopilotStats {
        private int scannedCount;
        private int matchedCount;
        private int inProgressCount;
        private int readyToSubmitCount;
        private int submittedCount;
        private int skippedCount;

        public int getScannedCount() { return scannedCount; }
        public void setScannedCount(int scannedCount) { this.scannedCount = scannedCount; }
        public int getMatchedCount() { return matchedCount; }
        public void setMatchedCount(int matchedCount) { this.matchedCount = matchedCount; }
        public int getInProgressCount() { return inProgressCount; }
        public void setInProgressCount(int inProgressCount) { this.inProgressCount = inProgressCount; }
        public int getReadyToSubmitCount() { return readyToSubmitCount; }
        public void setReadyToSubmitCount(int readyToSubmitCount) { this.readyToSubmitCount = readyToSubmitCount; }
        public int getSubmittedCount() { return submittedCount; }
        public void setSubmittedCount(int submittedCount) { this.submittedCount = submittedCount; }
        public int getSkippedCount() { return skippedCount; }
        public void setSkippedCount(int skippedCount) { this.skippedCount = skippedCount; }
    }

    public static class AutopilotJobItem {
        private String jobId;
        private String canonicalJobFingerprint;
        private String company;
        private String title;
        private String applyUrl;
        private int fitScore;
        private SalaryClassification salaryClassification;
        private Double parsedMinInrLpa;
        private Double parsedMaxInrLpa;
        private AutopilotJobItemStatus itemStatus = AutopilotJobItemStatus.QUEUED;
        private List<PendingQuestion> pendingQuestions = new ArrayList<>();
        private Map<String, String> resolvedAnswers = new LinkedHashMap<>();
        private String statusMessage;
        private Instant updatedAt;

        public String getJobId() { return jobId; }
        public void setJobId(String jobId) { this.jobId = jobId; }
        public String getCanonicalJobFingerprint() { return canonicalJobFingerprint; }
        public void setCanonicalJobFingerprint(String canonicalJobFingerprint) { this.canonicalJobFingerprint = canonicalJobFingerprint; }
        public String getCompany() { return company; }
        public void setCompany(String company) { this.company = company; }
        public String getTitle() { return title; }
        public void setTitle(String title) { this.title = title; }
        public String getApplyUrl() { return applyUrl; }
        public void setApplyUrl(String applyUrl) { this.applyUrl = applyUrl; }
        public int getFitScore() { return fitScore; }
        public void setFitScore(int fitScore) { this.fitScore = fitScore; }
        public SalaryClassification getSalaryClassification() { return salaryClassification; }
        public void setSalaryClassification(SalaryClassification salaryClassification) { this.salaryClassification = salaryClassification; }
        public Double getParsedMinInrLpa() { return parsedMinInrLpa; }
        public void setParsedMinInrLpa(Double parsedMinInrLpa) { this.parsedMinInrLpa = parsedMinInrLpa; }
        public Double getParsedMaxInrLpa() { return parsedMaxInrLpa; }
        public void setParsedMaxInrLpa(Double parsedMaxInrLpa) { this.parsedMaxInrLpa = parsedMaxInrLpa; }
        public AutopilotJobItemStatus getItemStatus() { return itemStatus; }
        public void setItemStatus(AutopilotJobItemStatus itemStatus) { this.itemStatus = itemStatus; }
        public List<PendingQuestion> getPendingQuestions() {
            if (pendingQuestions == null) pendingQuestions = new ArrayList<>();
            return pendingQuestions;
        }
        public void setPendingQuestions(List<PendingQuestion> pendingQuestions) {
            this.pendingQuestions = pendingQuestions == null ? new ArrayList<>() : new ArrayList<>(pendingQuestions);
        }
        public Map<String, String> getResolvedAnswers() {
            if (resolvedAnswers == null) resolvedAnswers = new LinkedHashMap<>();
            return resolvedAnswers;
        }
        public void setResolvedAnswers(Map<String, String> resolvedAnswers) {
            this.resolvedAnswers = resolvedAnswers == null ? new LinkedHashMap<>() : new LinkedHashMap<>(resolvedAnswers);
        }
        public String getStatusMessage() { return statusMessage; }
        public void setStatusMessage(String statusMessage) { this.statusMessage = statusMessage; }
        public Instant getUpdatedAt() { return updatedAt; }
        public void setUpdatedAt(Instant updatedAt) { this.updatedAt = updatedAt; }
    }

    public static class PendingQuestion {
        private String questionId;
        private String fieldKey;
        private String label;
        private String inputType;
        private List<String> options = new ArrayList<>();
        private SensitivityLevel sensitivityLevel = SensitivityLevel.STANDARD;
        private String suggestedAnswer;
        private boolean required = true;

        public PendingQuestion() {
        }

        public PendingQuestion(
                String questionId,
                String fieldKey,
                String label,
                String inputType,
                List<String> options,
                SensitivityLevel sensitivityLevel,
                String suggestedAnswer,
                boolean required) {
            this.questionId = questionId;
            this.fieldKey = fieldKey;
            this.label = label;
            this.inputType = inputType;
            this.options = options == null ? new ArrayList<>() : new ArrayList<>(options);
            this.sensitivityLevel = sensitivityLevel == null ? SensitivityLevel.STANDARD : sensitivityLevel;
            this.suggestedAnswer = suggestedAnswer;
            this.required = required;
        }

        public String getQuestionId() { return questionId; }
        public void setQuestionId(String questionId) { this.questionId = questionId; }
        public String getFieldKey() { return fieldKey; }
        public void setFieldKey(String fieldKey) { this.fieldKey = fieldKey; }
        public String getLabel() { return label; }
        public void setLabel(String label) { this.label = label; }
        public String getInputType() { return inputType; }
        public void setInputType(String inputType) { this.inputType = inputType; }
        public List<String> getOptions() { return options; }
        public void setOptions(List<String> options) { this.options = options == null ? new ArrayList<>() : new ArrayList<>(options); }
        public SensitivityLevel getSensitivityLevel() { return sensitivityLevel; }
        public void setSensitivityLevel(SensitivityLevel sensitivityLevel) { this.sensitivityLevel = sensitivityLevel; }
        public String getSuggestedAnswer() { return suggestedAnswer; }
        public void setSuggestedAnswer(String suggestedAnswer) { this.suggestedAnswer = suggestedAnswer; }
        public boolean isRequired() { return required; }
        public void setRequired(boolean required) { this.required = required; }
    }

    public record AutopilotActivityEntry(
            Instant timestamp,
            String level,
            String message,
            String jobId) {
    }

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }
    public String getOwnerId() { return ownerId; }
    public void setOwnerId(String ownerId) { this.ownerId = ownerId; }
    public String getCommandPrompt() { return commandPrompt; }
    public void setCommandPrompt(String commandPrompt) { this.commandPrompt = commandPrompt; }
    public String getResumeId() { return resumeId; }
    public void setResumeId(String resumeId) { this.resumeId = resumeId; }
    public int getDailyTarget() { return dailyTarget; }
    public void setDailyTarget(int dailyTarget) { this.dailyTarget = dailyTarget; }
    public boolean isIncludeUndisclosed() { return includeUndisclosed; }
    public void setIncludeUndisclosed(boolean includeUndisclosed) { this.includeUndisclosed = includeUndisclosed; }
    public Double getParsedMinCtcLpa() { return parsedMinCtcLpa; }
    public void setParsedMinCtcLpa(Double parsedMinCtcLpa) { this.parsedMinCtcLpa = parsedMinCtcLpa; }
    public List<String> getParsedRoleKeywords() { return parsedRoleKeywords; }
    public void setParsedRoleKeywords(List<String> parsedRoleKeywords) {
        this.parsedRoleKeywords = parsedRoleKeywords == null ? new ArrayList<>() : new ArrayList<>(parsedRoleKeywords);
    }
    public AutopilotSessionStatus getStatus() { return status; }
    public void setStatus(AutopilotSessionStatus status) { this.status = status; }
    public AutopilotStats getStats() {
        if (stats == null) stats = new AutopilotStats();
        return stats;
    }
    public void setStats(AutopilotStats stats) { this.stats = stats == null ? new AutopilotStats() : stats; }
    public List<AutopilotJobItem> getActiveQueue() {
        if (activeQueue == null) activeQueue = new ArrayList<>();
        return activeQueue;
    }
    public void setActiveQueue(List<AutopilotJobItem> activeQueue) {
        this.activeQueue = activeQueue == null ? new ArrayList<>() : new ArrayList<>(activeQueue);
    }
    public List<AutopilotActivityEntry> getActivityFeed() {
        if (activityFeed == null) activityFeed = new ArrayList<>();
        return activityFeed;
    }
    public void setActivityFeed(List<AutopilotActivityEntry> activityFeed) {
        this.activityFeed = activityFeed == null ? new ArrayList<>() : new ArrayList<>(activityFeed);
    }
    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(Instant updatedAt) { this.updatedAt = updatedAt; }
}
