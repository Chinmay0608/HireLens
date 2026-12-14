package com.hirelens.ai;

import java.time.Instant;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.index.CompoundIndexes;
import org.springframework.data.mongodb.core.mapping.Document;

/**
 * Operational telemetry for AI calls. Never stores resume text, job descriptions, or personal data.
 */
@Document(collection = "ai_usage_logs")
@CompoundIndexes({
    @CompoundIndex(name = "idx_ai_usage_owner_created", def = "{'ownerId': 1, 'createdAt': -1}"),
    @CompoundIndex(name = "idx_ai_usage_owner_resume", def = "{'ownerId': 1, 'resumeId': 1}")
})
public class AiUsageLog {

    @Id
    private String id;
    private String ownerId;
    private String resumeId;
    private String agentName;
    private String provider;
    private String modelName;
    private String promptVersion;
    private long latencyMs;
    private Integer promptTokens;
    private Integer completionTokens;
    private Integer totalTokens;
    private int attempts;
    private String status;
    private String errorCode;

    @CreatedDate
    private Instant createdAt;

    public AiUsageLog() {
    }

    public AiUsageLog(
            String ownerId,
            String agentName,
            String provider,
            String modelName,
            String promptVersion,
            long latencyMs,
            Integer promptTokens,
            Integer completionTokens,
            Integer totalTokens,
            int attempts,
            String status,
            String errorCode) {
        this(
                ownerId,
                null,
                agentName,
                provider,
                modelName,
                promptVersion,
                latencyMs,
                promptTokens,
                completionTokens,
                totalTokens,
                attempts,
                status,
                errorCode);
    }

    public AiUsageLog(
            String ownerId,
            String resumeId,
            String agentName,
            String provider,
            String modelName,
            String promptVersion,
            long latencyMs,
            Integer promptTokens,
            Integer completionTokens,
            Integer totalTokens,
            int attempts,
            String status,
            String errorCode) {
        this.ownerId = ownerId;
        this.resumeId = resumeId;
        this.agentName = agentName;
        this.provider = provider;
        this.modelName = modelName;
        this.promptVersion = promptVersion;
        this.latencyMs = latencyMs;
        this.promptTokens = promptTokens;
        this.completionTokens = completionTokens;
        this.totalTokens = totalTokens;
        this.attempts = attempts;
        this.status = status;
        this.errorCode = errorCode;
        this.createdAt = Instant.now();
    }

    public String getId() {
        return id;
    }

    public String getOwnerId() {
        return ownerId;
    }

    public String getResumeId() {
        return resumeId;
    }

    public void setResumeId(String resumeId) {
        this.resumeId = resumeId;
    }

    public String getAgentName() {
        return agentName;
    }

    public String getProvider() {
        return provider;
    }

    public String getModelName() {
        return modelName;
    }

    public String getPromptVersion() {
        return promptVersion;
    }

    public long getLatencyMs() {
        return latencyMs;
    }

    public Integer getPromptTokens() {
        return promptTokens;
    }

    public Integer getCompletionTokens() {
        return completionTokens;
    }

    public Integer getTotalTokens() {
        return totalTokens;
    }

    public int getAttempts() {
        return attempts;
    }

    public String getStatus() {
        return status;
    }

    public String getErrorCode() {
        return errorCode;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
