package com.hirelens.limits.service;

import com.hirelens.analysis.model.Analysis;
import com.hirelens.analysis.model.AnalysisStatus;
import com.hirelens.analysis.repository.AnalysisRepository;
import com.hirelens.common.exception.ErrorCode;
import com.hirelens.common.exception.HireLensException;
import com.hirelens.fixer.repository.ResumeFixerSessionRepository;
import com.hirelens.limits.config.LimitsProperties;
import com.hirelens.resume.repository.ResumeRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Supplier;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * Enforces per-user AI daily quotas (backed by a durable append-only UTC-day ledger immune to
 * cascade deletions), concurrent analysis limits (tracking both persisted and active in-JVM
 * executions), duplicate in-flight analysis prevention, active-resume storage caps, and
 * per-resume privacy lifecycle mutual exclusion.
 *
 * <p>Single-instance limitation: Striped locks and in-flight execution tracking reside in local JVM
 * memory. Horizontal scaling across multiple backend instances requires distributed coordination.
 */
@Service
public class UsageQuotaService {

    private static final int LOCK_STRIPE_COUNT = 256;
    private static final List<AnalysisStatus> IN_FLIGHT_STATUSES =
            List.of(AnalysisStatus.PENDING, AnalysisStatus.PROCESSING);

    private final LimitsProperties limitsProperties;
    private final ResumeRepository resumeRepository;
    private final AnalysisRepository analysisRepository;
    private final ResumeFixerSessionRepository fixerSessionRepository;
    private final DailyUsageLedger dailyUsageLedger;
    private final Clock clock;

    private final ReentrantLock[] lockStripes = createLockStripes();
    private final ConcurrentHashMap<String, AtomicInteger> syncInFlightAnalyses = new ConcurrentHashMap<>();
    private final Set<String> syncInFlightAnalysisKeys = ConcurrentHashMap.newKeySet();
    private final ConcurrentHashMap<String, Set<String>> activeMultiAgentByOwner = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, String> activeMultiAgentDupKeyById = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, AtomicInteger> inFlightFixerCreations = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, AtomicInteger> inFlightApplyAiDrafts = new ConcurrentHashMap<>();

    @Autowired
    public UsageQuotaService(
            LimitsProperties limitsProperties,
            ResumeRepository resumeRepository,
            AnalysisRepository analysisRepository,
            ResumeFixerSessionRepository fixerSessionRepository,
            DailyUsageLedger dailyUsageLedger) {
        this(
                limitsProperties,
                resumeRepository,
                analysisRepository,
                fixerSessionRepository,
                dailyUsageLedger,
                Clock.systemUTC());
    }

    public UsageQuotaService(
            LimitsProperties limitsProperties,
            ResumeRepository resumeRepository,
            AnalysisRepository analysisRepository,
            ResumeFixerSessionRepository fixerSessionRepository,
            Clock clock) {
        this(
                limitsProperties,
                resumeRepository,
                analysisRepository,
                fixerSessionRepository,
                DailyUsageLedger.inMemoryOnly(),
                clock);
    }

    public UsageQuotaService(
            LimitsProperties limitsProperties,
            ResumeRepository resumeRepository,
            AnalysisRepository analysisRepository,
            ResumeFixerSessionRepository fixerSessionRepository,
            DailyUsageLedger dailyUsageLedger,
            Clock clock) {
        this.limitsProperties = limitsProperties;
        this.resumeRepository = resumeRepository;
        this.analysisRepository = analysisRepository;
        this.fixerSessionRepository = fixerSessionRepository;
        this.dailyUsageLedger = dailyUsageLedger != null ? dailyUsageLedger : DailyUsageLedger.inMemoryOnly();
        this.clock = clock != null ? clock : Clock.systemUTC();
    }

    public static UsageQuotaService unlimited() {
        LimitsProperties disabled = new LimitsProperties();
        disabled.setEnabled(false);
        return new UsageQuotaService(
                disabled, null, null, null, DailyUsageLedger.inMemoryOnly(), Clock.systemUTC());
    }

    @FunctionalInterface
    public interface SlotLease extends AutoCloseable {
        @Override
        void close();
    }

    /**
     * Coordinates mutually exclusive resume lifecycle transitions (e.g., Resume deletion/scrubbing
     * vs. Resume Fixer session persistence) regardless of whether rate limits are enabled.
     */
    public <T> T executeWithResumeLifecycleLock(String ownerId, String resumeId, Supplier<T> action) {
        ReentrantLock lock = lockFor("resume-lifecycle:" + ownerId + ":" + resumeId);
        lock.lock();
        try {
            return action.get();
        } finally {
            lock.unlock();
        }
    }

    /**
     * Fast pre-check before expensive PDF/DOCX parsing so over-quota uploads fail quickly.
     */
    public void assertResumeStorageAvailableFast(String ownerId) {
        if (!isEnabled() || resumeRepository == null) {
            return;
        }
        int maxResumes = limitsProperties.getStorage().getMaxActiveResumesPerUser();
        if (maxResumes <= 0) {
            return;
        }
        long currentCount = resumeRepository.countByOwnerId(ownerId);
        if (currentCount >= maxResumes) {
            throw resumeStorageLimitException(maxResumes);
        }
    }

    /**
     * Atomically verifies active resume count and persists the new resume under a per-user lock
     * so concurrent uploads from the same user cannot exceed maxActiveResumesPerUser.
     */
    public <T> T executeWithResumeStorageGuard(String ownerId, Supplier<T> persistAction) {
        if (!isEnabled() || resumeRepository == null) {
            return persistAction.get();
        }
        int maxResumes = limitsProperties.getStorage().getMaxActiveResumesPerUser();
        if (maxResumes <= 0) {
            return persistAction.get();
        }
        ReentrantLock lock = lockFor("resume:" + ownerId);
        lock.lock();
        try {
            long currentCount = resumeRepository.countByOwnerId(ownerId);
            if (currentCount >= maxResumes) {
                throw resumeStorageLimitException(maxResumes);
            }
            return persistAction.get();
        } finally {
            lock.unlock();
        }
    }

    /**
     * Backward-compatible overload that delegates to the tracked multi-agent creation guard.
     */
    public <T> T executeMultiAgentAnalysisCreation(
            String ownerId,
            String resumeId,
            String jobDescriptionHash,
            Supplier<T> persistPendingAnalysisAction) {
        return executeMultiAgentAnalysisCreation(
                ownerId,
                resumeId,
                "untracked-" + UUID.randomUUID(),
                jobDescriptionHash,
                persistPendingAnalysisAction,
                false);
    }

    /**
     * Atomically verifies duplicate in-flight, max concurrent analyses, and durable daily quota,
     * persists the PENDING multi-agent analysis inside the per-user lock, increments the append-only
     * UTC-day usage ledger, and registers the active execution so cascade deletion cannot reset
     * daily or concurrent accounting.
     */
    public <T> T executeMultiAgentAnalysisCreation(
            String ownerId,
            String resumeId,
            String analysisId,
            String jobDescriptionHash,
            Supplier<T> persistPendingAnalysisAction) {
        return executeMultiAgentAnalysisCreation(
                ownerId,
                resumeId,
                analysisId,
                jobDescriptionHash,
                persistPendingAnalysisAction,
                true);
    }

    private <T> T executeMultiAgentAnalysisCreation(
            String ownerId,
            String resumeId,
            String analysisId,
            String jobDescriptionHash,
            Supplier<T> persistPendingAnalysisAction,
            boolean trackActiveExecution) {
        if (!isEnabled() || analysisRepository == null) {
            return persistPendingAnalysisAction.get();
        }
        String dupKey = duplicateKey(ownerId, resumeId, jobDescriptionHash);
        ReentrantLock lock = lockFor("analysis:" + ownerId);
        lock.lock();
        try {
            verifyAnalysisLimitsLocked(ownerId, resumeId, jobDescriptionHash);
            T saved = persistPendingAnalysisAction.get();
            dailyUsageLedger.incrementAnalysisCount(ownerId, currentUtcDate(), clock.instant());
            if (trackActiveExecution && analysisId != null && !analysisId.isBlank()) {
                activeMultiAgentByOwner
                        .computeIfAbsent(ownerId, k -> ConcurrentHashMap.newKeySet())
                        .add(analysisId);
                activeMultiAgentDupKeyById.put(analysisId, dupKey);
            }
            return saved;
        } finally {
            lock.unlock();
        }
    }

    /**
     * Releases JVM-level active execution tracking once a multi-agent run finishes or is reaped.
     * Safe to invoke multiple times (idempotent).
     */
    public void releaseActiveMultiAgentExecution(String ownerId, String analysisId) {
        if (analysisId == null || analysisId.isBlank()) {
            return;
        }
        activeMultiAgentDupKeyById.remove(analysisId);
        if (ownerId == null || ownerId.isBlank()) {
            activeMultiAgentByOwner.values().forEach(set -> set.remove(analysisId));
            return;
        }
        activeMultiAgentByOwner.computeIfPresent(ownerId, (k, set) -> {
            set.remove(analysisId);
            return set.isEmpty() ? null : set;
        });
    }

    /**
     * Reserves a slot for a synchronous Phase 3 analysis before invoking Gemini, releasing the
     * per-user lock before the AI call and releasing the in-flight reservation when closed.
     */
    public SlotLease acquireSyncAnalysisSlot(String ownerId, String resumeId, String jobDescriptionHash) {
        if (!isEnabled() || analysisRepository == null) {
            return () -> {};
        }
        String dupKey = duplicateKey(ownerId, resumeId, jobDescriptionHash);
        ReentrantLock lock = lockFor("analysis:" + ownerId);
        lock.lock();
        try {
            verifyAnalysisLimitsLocked(ownerId, resumeId, jobDescriptionHash);
            syncInFlightAnalyses.computeIfAbsent(ownerId, k -> new AtomicInteger()).incrementAndGet();
            syncInFlightAnalysisKeys.add(dupKey);
        } finally {
            lock.unlock();
        }

        return () -> {
            syncInFlightAnalysisKeys.remove(dupKey);
            decrementAndCleanup(syncInFlightAnalyses, ownerId);
        };
    }

    /**
     * Durably records a committed synchronous analysis in the append-only UTC-day ledger.
     */
    public void recordSyncAnalysisCommitted(String ownerId) {
        if (!isEnabled()) {
            return;
        }
        dailyUsageLedger.incrementAnalysisCount(ownerId, currentUtcDate(), clock.instant());
    }

    /**
     * Reserves a daily Resume Fixer quota slot under a per-user lock before calling Gemini,
     * ensuring concurrent fixer requests cannot exceed maxFixerSessionsPerDay.
     */
    public SlotLease acquireFixerSessionSlot(String ownerId) {
        if (!isEnabled() || fixerSessionRepository == null) {
            return () -> {};
        }
        int maxPerDay = limitsProperties.getQuota().getMaxFixerSessionsPerDay();
        if (maxPerDay <= 0) {
            return () -> {};
        }

        ReentrantLock lock = lockFor("fixer:" + ownerId);
        lock.lock();
        try {
            long persistedToday = fixerSessionRepository.countByOwnerIdAndCreatedAtGreaterThanEqual(
                    ownerId, startOfCurrentUtcDay());
            long durableToday = dailyUsageLedger.getFixerSessionCount(ownerId, currentUtcDate());
            long effectiveToday = Math.max(persistedToday, durableToday);
            int inFlight = currentCount(inFlightFixerCreations, ownerId);
            if (effectiveToday + inFlight >= maxPerDay) {
                throw new HireLensException(
                        ErrorCode.QUOTA_EXCEEDED,
                        "Daily Resume Fixer session limit reached (" + maxPerDay
                                + " sessions per UTC day). Please try again tomorrow.");
            }
            inFlightFixerCreations.computeIfAbsent(ownerId, k -> new AtomicInteger()).incrementAndGet();
        } finally {
            lock.unlock();
        }

        return () -> decrementAndCleanup(inFlightFixerCreations, ownerId);
    }

    /**
     * Durably records a committed Resume Fixer session in the append-only UTC-day ledger.
     */
    public void recordFixerSessionCommitted(String ownerId) {
        if (!isEnabled()) {
            return;
        }
        dailyUsageLedger.incrementFixerSessionCount(ownerId, currentUtcDate(), clock.instant());
    }

    /**
     * Reserves a daily Apply AI answer drafting quota slot under a per-user lock before invoking
     * Gemini, enforcing {@code maxApplyAiDraftsPerDay} against the durable UTC-day ledger.
     */
    public SlotLease acquireApplyAiDraftSlot(String ownerId) {
        if (!isEnabled()) {
            return () -> {};
        }
        int maxPerDay = limitsProperties.getQuota().getMaxApplyAiDraftsPerDay();
        if (maxPerDay <= 0) {
            return () -> {};
        }

        ReentrantLock lock = lockFor("apply-ai-draft:" + ownerId);
        lock.lock();
        try {
            long durableToday = dailyUsageLedger.getApplyAiDraftCount(ownerId, currentUtcDate());
            int inFlight = currentCount(inFlightApplyAiDrafts, ownerId);
            if (durableToday + inFlight >= maxPerDay) {
                throw new HireLensException(
                        ErrorCode.QUOTA_EXCEEDED,
                        "Daily Apply AI answer drafting limit reached (" + maxPerDay
                                + " AI drafts per UTC day). Please try again tomorrow.");
            }
            inFlightApplyAiDrafts.computeIfAbsent(ownerId, k -> new AtomicInteger()).incrementAndGet();
        } finally {
            lock.unlock();
        }

        return () -> decrementAndCleanup(inFlightApplyAiDrafts, ownerId);
    }

    /**
     * Durably records a committed Apply AI answer drafting call in the append-only UTC-day ledger.
     */
    public void recordApplyAiDraftCommitted(String ownerId) {
        if (!isEnabled()) {
            return;
        }
        dailyUsageLedger.incrementApplyAiDraftCount(ownerId, currentUtcDate(), clock.instant());
    }

    /**
     * Clears JVM-local tracking and in-memory ledger fallback (for test isolation).
     */
    public void clearRuntimeTracking() {
        syncInFlightAnalyses.clear();
        syncInFlightAnalysisKeys.clear();
        activeMultiAgentByOwner.clear();
        activeMultiAgentDupKeyById.clear();
        inFlightFixerCreations.clear();
        inFlightApplyAiDrafts.clear();
        dailyUsageLedger.clearInMemory();
    }

    public int activeMultiAgentCount(String ownerId) {
        Set<String> set = activeMultiAgentByOwner.get(ownerId);
        return set != null ? set.size() : 0;
    }

    /**
     * Self-heals tracked JVM executions whose DB documents have already reached a terminal state,
     * while preserving tracking for executions whose DB documents were cascade-deleted mid-flight
     * (missing from DB) or are still PENDING/PROCESSING.
     */
    private void pruneTerminalTrackedMultiAgentExecutions(String ownerId) {
        Set<String> tracked = activeMultiAgentByOwner.get(ownerId);
        if (tracked == null || tracked.isEmpty() || analysisRepository == null) {
            return;
        }
        for (String analysisId : List.copyOf(tracked)) {
            Optional<Analysis> doc = analysisRepository.findByIdAndOwnerId(analysisId, ownerId);
            if (doc.isPresent()
                    && doc.get().getAnalysisStatus() != null
                    && doc.get().getAnalysisStatus().isTerminal()) {
                releaseActiveMultiAgentExecution(ownerId, analysisId);
            }
        }
    }

    private void verifyAnalysisLimitsLocked(String ownerId, String resumeId, String jobDescriptionHash) {
        pruneTerminalTrackedMultiAgentExecutions(ownerId);
        LimitsProperties.QuotaConfig quota = limitsProperties.getQuota();
        String dupKey = duplicateKey(ownerId, resumeId, jobDescriptionHash);

        // 1. Prevent duplicate in-flight analysis for same resume + job description
        if (quota.isPreventDuplicateInFlightAnalysis()) {
            if (syncInFlightAnalysisKeys.contains(dupKey)
                    || activeMultiAgentDupKeyById.containsValue(dupKey)) {
                throw new HireLensException(
                        ErrorCode.DUPLICATE_IN_FLIGHT_ANALYSIS,
                        "An analysis for this resume and job description is already in progress.");
            }
            Optional<Analysis> existing = analysisRepository
                    .findFirstByOwnerIdAndResumeIdAndJobDescriptionHashAndAnalysisStatusIn(
                            ownerId, resumeId, jobDescriptionHash, IN_FLIGHT_STATUSES);
            if (existing.isPresent()) {
                throw new HireLensException(
                        ErrorCode.DUPLICATE_IN_FLIGHT_ANALYSIS,
                        "An analysis for this resume and job description is already in progress (analysisId: "
                                + existing.get().getId() + ").");
            }
        }

        int syncActive = currentCount(syncInFlightAnalyses, ownerId);
        int activeMultiAgent = activeMultiAgentCount(ownerId);

        // 2. Enforce max concurrent in-flight analyses per user (persisted OR actively executing in JVM)
        int maxConcurrent = quota.getMaxConcurrentAnalysesPerUser();
        if (maxConcurrent > 0) {
            long dbInFlight = analysisRepository.countByOwnerIdAndAnalysisStatusIn(ownerId, IN_FLIGHT_STATUSES);
            long effectiveInFlight = Math.max(dbInFlight, activeMultiAgent) + syncActive;
            if (effectiveInFlight >= maxConcurrent) {
                throw new HireLensException(
                        ErrorCode.CONCURRENT_LIMIT_EXCEEDED,
                        "Maximum concurrent analyses limit reached (" + maxConcurrent
                                + " in-flight analyses per user). Wait for an active analysis to finish.");
            }
        }

        // 3. Enforce durable daily AI analysis quota (UTC day, immune to cascade deletion)
        int maxPerDay = quota.getMaxAnalysesPerDay();
        if (maxPerDay > 0) {
            long createdToday = analysisRepository.countByOwnerIdAndCreatedAtGreaterThanEqual(
                    ownerId, startOfCurrentUtcDay());
            long durableToday = dailyUsageLedger.getAnalysisCount(ownerId, currentUtcDate());
            long effectiveToday = Math.max(createdToday, durableToday);
            if (effectiveToday + syncActive >= maxPerDay) {
                throw new HireLensException(
                        ErrorCode.QUOTA_EXCEEDED,
                        "Daily AI analysis limit reached (" + maxPerDay
                                + " analyses per UTC day). Please try again tomorrow.");
            }
        }
    }

    private LocalDate currentUtcDate() {
        return LocalDate.now(clock);
    }

    private Instant startOfCurrentUtcDay() {
        return currentUtcDate().atStartOfDay().toInstant(ZoneOffset.UTC);
    }

    private boolean isEnabled() {
        return limitsProperties != null && limitsProperties.isEnabled();
    }

    private ReentrantLock lockFor(String key) {
        return lockStripes[Math.floorMod(key.hashCode(), LOCK_STRIPE_COUNT)];
    }

    private static ReentrantLock[] createLockStripes() {
        ReentrantLock[] stripes = new ReentrantLock[LOCK_STRIPE_COUNT];
        for (int i = 0; i < LOCK_STRIPE_COUNT; i++) {
            stripes[i] = new ReentrantLock();
        }
        return stripes;
    }

    private int currentCount(ConcurrentHashMap<String, AtomicInteger> map, String key) {
        AtomicInteger counter = map.get(key);
        return counter != null ? Math.max(0, counter.get()) : 0;
    }

    private void decrementAndCleanup(ConcurrentHashMap<String, AtomicInteger> map, String key) {
        map.computeIfPresent(key, (k, counter) -> counter.decrementAndGet() <= 0 ? null : counter);
    }

    private String duplicateKey(String ownerId, String resumeId, String jobDescriptionHash) {
        return ownerId + ":" + resumeId + ":" + jobDescriptionHash;
    }

    private HireLensException resumeStorageLimitException(int maxResumes) {
        return new HireLensException(
                ErrorCode.STORAGE_LIMIT_EXCEEDED,
                "Maximum active resumes limit reached (" + maxResumes
                        + " resumes per user). Delete an existing resume before uploading a new one.");
    }
}
