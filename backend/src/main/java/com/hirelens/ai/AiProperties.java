package com.hirelens.ai;

import java.util.Arrays;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

@Component
@ConfigurationProperties(prefix = "hirelens.ai")
public class AiProperties {

    private String apiKey = "";
    private String defaultModel = "gemini-3.1-flash-lite";
    private String fallbackModels = "";
    private double temperature = 0.2;
    private int maxOutputTokens = 4096;
    private int requestTimeoutSeconds = 30;
    private int totalRequestDeadlineSeconds = 55;
    private int fixerDeadlineSeconds = 45;
    private int maxRetries = 2;
    private long initialRetryBackoffMs = 1000;
    private long maxRetryBackoffMs = 6000;
    private int maxResumeChars = 30_000;
    private int maxJobDescriptionChars = 20_000;
    private CircuitBreakerConfig circuitBreaker = new CircuitBreakerConfig();

    public boolean isApiKeyConfigured() {
        return StringUtils.hasText(apiKey) && !"unconfigured".equalsIgnoreCase(apiKey.trim());
    }

    public List<String> getFallbackModelList() {
        if (!StringUtils.hasText(fallbackModels)) {
            return List.of();
        }
        return Arrays.stream(fallbackModels.split(","))
                .map(String::trim)
                .filter(StringUtils::hasText)
                .distinct()
                .toList();
    }

    public String getApiKey() {
        return apiKey;
    }

    public void setApiKey(String apiKey) {
        this.apiKey = apiKey;
    }

    public String getDefaultModel() {
        return defaultModel;
    }

    public void setDefaultModel(String defaultModel) {
        this.defaultModel = defaultModel;
    }

    public String getFallbackModels() {
        return fallbackModels;
    }

    public void setFallbackModels(String fallbackModels) {
        this.fallbackModels = fallbackModels != null ? fallbackModels : "";
    }

    public double getTemperature() {
        return temperature;
    }

    public void setTemperature(double temperature) {
        this.temperature = temperature;
    }

    public int getMaxOutputTokens() {
        return maxOutputTokens;
    }

    public void setMaxOutputTokens(int maxOutputTokens) {
        this.maxOutputTokens = maxOutputTokens;
    }

    public int getRequestTimeoutSeconds() {
        return requestTimeoutSeconds;
    }

    public void setRequestTimeoutSeconds(int requestTimeoutSeconds) {
        this.requestTimeoutSeconds = requestTimeoutSeconds;
    }

    public int getTotalRequestDeadlineSeconds() {
        return totalRequestDeadlineSeconds;
    }

    public void setTotalRequestDeadlineSeconds(int totalRequestDeadlineSeconds) {
        this.totalRequestDeadlineSeconds = totalRequestDeadlineSeconds;
    }

    public int getFixerDeadlineSeconds() {
        return fixerDeadlineSeconds;
    }

    public void setFixerDeadlineSeconds(int fixerDeadlineSeconds) {
        this.fixerDeadlineSeconds = fixerDeadlineSeconds;
    }

    public int getMaxRetries() {
        return maxRetries;
    }

    public void setMaxRetries(int maxRetries) {
        this.maxRetries = maxRetries;
    }

    public long getInitialRetryBackoffMs() {
        return initialRetryBackoffMs;
    }

    public void setInitialRetryBackoffMs(long initialRetryBackoffMs) {
        this.initialRetryBackoffMs = initialRetryBackoffMs;
    }

    public long getMaxRetryBackoffMs() {
        return maxRetryBackoffMs;
    }

    public void setMaxRetryBackoffMs(long maxRetryBackoffMs) {
        this.maxRetryBackoffMs = maxRetryBackoffMs;
    }

    public int getMaxResumeChars() {
        return maxResumeChars;
    }

    public void setMaxResumeChars(int maxResumeChars) {
        this.maxResumeChars = maxResumeChars;
    }

    public int getMaxJobDescriptionChars() {
        return maxJobDescriptionChars;
    }

    public void setMaxJobDescriptionChars(int maxJobDescriptionChars) {
        this.maxJobDescriptionChars = maxJobDescriptionChars;
    }

    public CircuitBreakerConfig getCircuitBreaker() {
        return circuitBreaker;
    }

    public void setCircuitBreaker(CircuitBreakerConfig circuitBreaker) {
        this.circuitBreaker = circuitBreaker != null ? circuitBreaker : new CircuitBreakerConfig();
    }

    public static class CircuitBreakerConfig {
        private boolean enabled = true;
        private int failureThreshold = 5;
        private long openSeconds = 45;
        private int halfOpenMaxProbes = 1;

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        public int getFailureThreshold() {
            return failureThreshold;
        }

        public void setFailureThreshold(int failureThreshold) {
            this.failureThreshold = failureThreshold;
        }

        public long getOpenSeconds() {
            return openSeconds;
        }

        public void setOpenSeconds(long openSeconds) {
            this.openSeconds = openSeconds;
        }

        public int getHalfOpenMaxProbes() {
            return halfOpenMaxProbes;
        }

        public void setHalfOpenMaxProbes(int halfOpenMaxProbes) {
            this.halfOpenMaxProbes = halfOpenMaxProbes;
        }
    }
}
