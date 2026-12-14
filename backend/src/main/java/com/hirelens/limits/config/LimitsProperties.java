package com.hirelens.limits.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * Configurable rate limits, AI usage quotas, concurrency guards, SSE subscription caps,
 * trusted proxy CIDR boundaries, and per-user storage caps.
 *
 * <p>Note: Rate-limit caches, SSE connection counters, and per-user concurrency locks are stored
 * in JVM memory for single-instance MVP deployments. Horizontal multi-instance scaling will
 * require a shared distributed store (e.g., Redis/Bucket4j proxy and distributed locks).
 */
@Component
@ConfigurationProperties(prefix = "hirelens.limits")
public class LimitsProperties {

    private boolean enabled = true;
    private boolean trustForwardedHeaders = false;
    private String trustedProxyCidrs =
            "127.0.0.1/32,::1/128,10.0.0.0/8,172.16.0.0/12,192.168.0.0/16";
    private int maxTrackedBuckets = 10_000;
    private RateLimitConfig rateLimit = new RateLimitConfig();
    private QuotaConfig quota = new QuotaConfig();
    private StorageConfig storage = new StorageConfig();
    private SseConfig sse = new SseConfig();

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public boolean isTrustForwardedHeaders() {
        return trustForwardedHeaders;
    }

    public void setTrustForwardedHeaders(boolean trustForwardedHeaders) {
        this.trustForwardedHeaders = trustForwardedHeaders;
    }

    public String getTrustedProxyCidrs() {
        return trustedProxyCidrs;
    }

    public void setTrustedProxyCidrs(String trustedProxyCidrs) {
        this.trustedProxyCidrs = trustedProxyCidrs;
    }

    public int getMaxTrackedBuckets() {
        return maxTrackedBuckets;
    }

    public void setMaxTrackedBuckets(int maxTrackedBuckets) {
        this.maxTrackedBuckets = maxTrackedBuckets;
    }

    public RateLimitConfig getRateLimit() {
        return rateLimit;
    }

    public void setRateLimit(RateLimitConfig rateLimit) {
        this.rateLimit = rateLimit;
    }

    public QuotaConfig getQuota() {
        return quota;
    }

    public void setQuota(QuotaConfig quota) {
        this.quota = quota;
    }

    public StorageConfig getStorage() {
        return storage;
    }

    public void setStorage(StorageConfig storage) {
        this.storage = storage;
    }

    public SseConfig getSse() {
        return sse;
    }

    public void setSse(SseConfig sse) {
        this.sse = sse;
    }

    public static class BucketRule {
        private long capacity;
        private long windowSeconds;

        public BucketRule() {
        }

        public BucketRule(long capacity, long windowSeconds) {
            this.capacity = capacity;
            this.windowSeconds = windowSeconds;
        }

        public long getCapacity() {
            return capacity;
        }

        public void setCapacity(long capacity) {
            this.capacity = capacity;
        }

        public long getWindowSeconds() {
            return windowSeconds;
        }

        public void setWindowSeconds(long windowSeconds) {
            this.windowSeconds = windowSeconds;
        }
    }

    public static class RateLimitConfig {
        private BucketRule authRegister = new BucketRule(5, 900);
        private BucketRule authLogin = new BucketRule(10, 300);
        private BucketRule resumeUpload = new BucketRule(10, 60);
        private BucketRule analysisCreate = new BucketRule(6, 60);
        private BucketRule fixerCreate = new BucketRule(6, 60);
        private BucketRule fixerPreview = new BucketRule(20, 60);
        private BucketRule fixerExport = new BucketRule(10, 60);
        private BucketRule fixerMutate = new BucketRule(30, 60);
        private BucketRule applyProfileMutate = new BucketRule(20, 60);
        private BucketRule applyAnswerMutate = new BucketRule(30, 60);
        private BucketRule applyJobMutate = new BucketRule(60, 60);
        private BucketRule applyDraftMutate = new BucketRule(30, 60);
        private BucketRule applyAiDraft = new BucketRule(10, 60);
        private BucketRule applyExtensionCall = new BucketRule(60, 60);
        private BucketRule healthCheck = new BucketRule(60, 60);

        public BucketRule getAuthRegister() {
            return authRegister;
        }

        public void setAuthRegister(BucketRule authRegister) {
            this.authRegister = authRegister;
        }

        public BucketRule getAuthLogin() {
            return authLogin;
        }

        public void setAuthLogin(BucketRule authLogin) {
            this.authLogin = authLogin;
        }

        public BucketRule getResumeUpload() {
            return resumeUpload;
        }

        public void setResumeUpload(BucketRule resumeUpload) {
            this.resumeUpload = resumeUpload;
        }

        public BucketRule getAnalysisCreate() {
            return analysisCreate;
        }

        public void setAnalysisCreate(BucketRule analysisCreate) {
            this.analysisCreate = analysisCreate;
        }

        public BucketRule getFixerCreate() {
            return fixerCreate;
        }

        public void setFixerCreate(BucketRule fixerCreate) {
            this.fixerCreate = fixerCreate;
        }

        public BucketRule getFixerPreview() {
            return fixerPreview;
        }

        public void setFixerPreview(BucketRule fixerPreview) {
            this.fixerPreview = fixerPreview;
        }

        public BucketRule getFixerExport() {
            return fixerExport;
        }

        public void setFixerExport(BucketRule fixerExport) {
            this.fixerExport = fixerExport;
        }

        public BucketRule getFixerMutate() {
            return fixerMutate;
        }

        public void setFixerMutate(BucketRule fixerMutate) {
            this.fixerMutate = fixerMutate;
        }

        public BucketRule getApplyProfileMutate() {
            return applyProfileMutate;
        }

        public void setApplyProfileMutate(BucketRule applyProfileMutate) {
            this.applyProfileMutate = applyProfileMutate;
        }

        public BucketRule getApplyAnswerMutate() {
            return applyAnswerMutate;
        }

        public void setApplyAnswerMutate(BucketRule applyAnswerMutate) {
            this.applyAnswerMutate = applyAnswerMutate;
        }

        public BucketRule getApplyJobMutate() {
            return applyJobMutate;
        }

        public void setApplyJobMutate(BucketRule applyJobMutate) {
            this.applyJobMutate = applyJobMutate;
        }

        public BucketRule getApplyDraftMutate() {
            return applyDraftMutate;
        }

        public void setApplyDraftMutate(BucketRule applyDraftMutate) {
            this.applyDraftMutate = applyDraftMutate;
        }

        public BucketRule getApplyAiDraft() {
            return applyAiDraft;
        }

        public void setApplyAiDraft(BucketRule applyAiDraft) {
            this.applyAiDraft = applyAiDraft;
        }

        public BucketRule getApplyExtensionCall() {
            return applyExtensionCall;
        }

        public void setApplyExtensionCall(BucketRule applyExtensionCall) {
            this.applyExtensionCall = applyExtensionCall;
        }

        public BucketRule getHealthCheck() {
            return healthCheck;
        }

        public void setHealthCheck(BucketRule healthCheck) {
            this.healthCheck = healthCheck;
        }
    }

    public static class QuotaConfig {
        private int maxAnalysesPerDay = 20;
        private int maxFixerSessionsPerDay = 15;
        private int maxApplyAiDraftsPerDay = 30;
        private int maxConcurrentAnalysesPerUser = 2;
        private boolean preventDuplicateInFlightAnalysis = true;

        public int getMaxAnalysesPerDay() {
            return maxAnalysesPerDay;
        }

        public void setMaxAnalysesPerDay(int maxAnalysesPerDay) {
            this.maxAnalysesPerDay = maxAnalysesPerDay;
        }

        public int getMaxFixerSessionsPerDay() {
            return maxFixerSessionsPerDay;
        }

        public void setMaxFixerSessionsPerDay(int maxFixerSessionsPerDay) {
            this.maxFixerSessionsPerDay = maxFixerSessionsPerDay;
        }

        public int getMaxApplyAiDraftsPerDay() {
            return maxApplyAiDraftsPerDay;
        }

        public void setMaxApplyAiDraftsPerDay(int maxApplyAiDraftsPerDay) {
            this.maxApplyAiDraftsPerDay = maxApplyAiDraftsPerDay;
        }

        public int getMaxConcurrentAnalysesPerUser() {
            return maxConcurrentAnalysesPerUser;
        }

        public void setMaxConcurrentAnalysesPerUser(int maxConcurrentAnalysesPerUser) {
            this.maxConcurrentAnalysesPerUser = maxConcurrentAnalysesPerUser;
        }

        public boolean isPreventDuplicateInFlightAnalysis() {
            return preventDuplicateInFlightAnalysis;
        }

        public void setPreventDuplicateInFlightAnalysis(boolean preventDuplicateInFlightAnalysis) {
            this.preventDuplicateInFlightAnalysis = preventDuplicateInFlightAnalysis;
        }
    }

    public static class StorageConfig {
        private int maxActiveResumesPerUser = 10;

        public int getMaxActiveResumesPerUser() {
            return maxActiveResumesPerUser;
        }

        public void setMaxActiveResumesPerUser(int maxActiveResumesPerUser) {
            this.maxActiveResumesPerUser = maxActiveResumesPerUser;
        }
    }

    public static class SseConfig {
        private int maxConcurrentPerUser = 5;
        private int maxConcurrentPerAnalysis = 3;

        public int getMaxConcurrentPerUser() {
            return maxConcurrentPerUser;
        }

        public void setMaxConcurrentPerUser(int maxConcurrentPerUser) {
            this.maxConcurrentPerUser = maxConcurrentPerUser;
        }

        public int getMaxConcurrentPerAnalysis() {
            return maxConcurrentPerAnalysis;
        }

        public void setMaxConcurrentPerAnalysis(int maxConcurrentPerAnalysis) {
            this.maxConcurrentPerAnalysis = maxConcurrentPerAnalysis;
        }
    }
}
