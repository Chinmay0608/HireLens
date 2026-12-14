package com.hirelens.limits.service;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.hirelens.limits.config.LimitsProperties;
import com.hirelens.limits.config.LimitsProperties.BucketRule;
import io.github.bucket4j.Bucket;
import io.github.bucket4j.ConsumptionProbe;
import java.time.Duration;
import java.util.EnumMap;
import java.util.Map;
import org.springframework.stereotype.Service;

/**
 * Thread-safe in-memory Bucket4j token-bucket rate limiter backed by isolated per-scope bounded
 * Caffeine caches (W-TinyLFU admission/eviction resists scan-eviction abuse and eliminates manual
 * sort races).
 *
 * <p>Single-instance limitation: Buckets reside in local JVM memory. Multi-instance horizontal
 * deployments require replacing the backing store with a distributed Bucket4j proxy (e.g., Redis).
 */
@Service
public class RateLimitService {

    private static final long MIN_BUCKET_IDLE_SECONDS = 300L;

    private final LimitsProperties limitsProperties;
    private final Map<RateLimitScope, Cache<String, Bucket>> scopeCaches =
            new EnumMap<>(RateLimitScope.class);

    public RateLimitService(LimitsProperties limitsProperties) {
        this.limitsProperties = limitsProperties;
    }

    public record RateLimitDecision(
            boolean allowed,
            long remainingTokens,
            long retryAfterSeconds) {
    }

    public RateLimitDecision tryConsume(RateLimitScope scope, String subjectKey) {
        if (!limitsProperties.isEnabled()) {
            return new RateLimitDecision(true, Long.MAX_VALUE, 0L);
        }

        BucketRule rule = resolveRule(scope);
        if (rule == null || rule.getCapacity() <= 0 || rule.getWindowSeconds() <= 0) {
            return new RateLimitDecision(true, Long.MAX_VALUE, 0L);
        }

        String normalizedKey = (subjectKey == null || subjectKey.isBlank()) ? "unknown" : subjectKey.trim();
        Cache<String, Bucket> cache = cacheForScope(scope, rule);
        Bucket bucket = cache.get(normalizedKey, k -> createBucket(rule));

        ConsumptionProbe probe = bucket.tryConsumeAndReturnRemaining(1L);
        if (probe.isConsumed()) {
            return new RateLimitDecision(true, probe.getRemainingTokens(), 0L);
        }

        long nanosToWait = Math.max(1_000_000_000L, probe.getNanosToWaitForRefill());
        long retryAfterSeconds = (long) Math.ceil(nanosToWait / 1_000_000_000.0);
        return new RateLimitDecision(false, 0L, Math.max(1L, retryAfterSeconds));
    }

    public void clearAll() {
        synchronized (scopeCaches) {
            scopeCaches.values().forEach(Cache::invalidateAll);
            scopeCaches.clear();
        }
    }

    public long estimatedTrackedBuckets(RateLimitScope scope) {
        synchronized (scopeCaches) {
            Cache<String, Bucket> cache = scopeCaches.get(scope);
            if (cache == null) {
                return 0L;
            }
            cache.cleanUp();
            return cache.estimatedSize();
        }
    }

    private Cache<String, Bucket> cacheForScope(RateLimitScope scope, BucketRule rule) {
        synchronized (scopeCaches) {
            return scopeCaches.computeIfAbsent(scope, s -> {
                long perScopeMax = Math.max(100L, limitsProperties.getMaxTrackedBuckets());
                long idleSeconds = Math.max(MIN_BUCKET_IDLE_SECONDS, rule.getWindowSeconds() * 2L);
                return Caffeine.newBuilder()
                        .maximumSize(perScopeMax)
                        .expireAfterAccess(Duration.ofSeconds(idleSeconds))
                        .build();
            });
        }
    }

    private BucketRule resolveRule(RateLimitScope scope) {
        LimitsProperties.RateLimitConfig cfg = limitsProperties.getRateLimit();
        return switch (scope) {
            case AUTH_REGISTER -> cfg.getAuthRegister();
            case AUTH_LOGIN -> cfg.getAuthLogin();
            case RESUME_UPLOAD -> cfg.getResumeUpload();
            case ANALYSIS_CREATE -> cfg.getAnalysisCreate();
            case FIXER_CREATE -> cfg.getFixerCreate();
            case FIXER_PREVIEW -> cfg.getFixerPreview();
            case FIXER_EXPORT -> cfg.getFixerExport();
            case FIXER_MUTATE -> cfg.getFixerMutate();
            case APPLY_PROFILE_MUTATE -> cfg.getApplyProfileMutate();
            case APPLY_ANSWER_MUTATE -> cfg.getApplyAnswerMutate();
            case APPLY_JOB_MUTATE -> cfg.getApplyJobMutate();
            case APPLY_DRAFT_MUTATE -> cfg.getApplyDraftMutate();
            case APPLY_AI_DRAFT -> cfg.getApplyAiDraft();
            case APPLY_EXTENSION_CALL -> cfg.getApplyExtensionCall();
            case HEALTH_CHECK -> cfg.getHealthCheck();
        };
    }

    private Bucket createBucket(BucketRule rule) {
        long capacity = rule.getCapacity();
        Duration window = Duration.ofSeconds(rule.getWindowSeconds());
        return Bucket.builder()
                .addLimit(limit -> limit.capacity(capacity).refillGreedy(capacity, window))
                .build();
    }
}
