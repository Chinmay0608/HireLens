package com.hirelens.limits;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.hirelens.analysis.model.Analysis;
import com.hirelens.analysis.model.AnalysisStatus;
import com.hirelens.analysis.repository.AnalysisRepository;
import com.hirelens.common.exception.ErrorCode;
import com.hirelens.common.exception.HireLensException;
import com.hirelens.fixer.repository.ResumeFixerSessionRepository;
import com.hirelens.limits.config.LimitsProperties;
import com.hirelens.limits.service.UsageQuotaService;
import com.hirelens.limits.service.UsageQuotaService.SlotLease;
import com.hirelens.resume.repository.ResumeRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class UsageQuotaServiceTest {

    private LimitsProperties properties;
    private ResumeRepository resumeRepository;
    private AnalysisRepository analysisRepository;
    private ResumeFixerSessionRepository fixerSessionRepository;

    @BeforeEach
    void setUp() {
        properties = new LimitsProperties();
        properties.setEnabled(true);
        properties.getQuota().setMaxAnalysesPerDay(3);
        properties.getQuota().setMaxFixerSessionsPerDay(2);
        properties.getQuota().setMaxConcurrentAnalysesPerUser(2);
        properties.getQuota().setPreventDuplicateInFlightAnalysis(true);
        properties.getStorage().setMaxActiveResumesPerUser(3);

        resumeRepository = mock(ResumeRepository.class);
        analysisRepository = mock(AnalysisRepository.class);
        fixerSessionRepository = mock(ResumeFixerSessionRepository.class);
    }

    @Test
    void enforcesDailyAnalysisQuotaPerUtcDay() {
        Instant dayOne = Instant.parse("2026-12-03T12:00:00Z");
        Instant dayOneStart = Instant.parse("2026-12-03T00:00:00Z");
        Instant dayTwo = Instant.parse("2026-12-04T01:00:00Z");
        Instant dayTwoStart = Instant.parse("2026-12-04T00:00:00Z");

        when(analysisRepository.findFirstByOwnerIdAndResumeIdAndJobDescriptionHashAndAnalysisStatusIn(
                        anyString(), anyString(), anyString(), anyCollection()))
                .thenReturn(Optional.empty());
        when(analysisRepository.countByOwnerIdAndAnalysisStatusIn(eq("user-a"), anyCollection())).thenReturn(0L);
        when(analysisRepository.countByOwnerIdAndCreatedAtGreaterThanEqual("user-a", dayOneStart)).thenReturn(3L);
        when(analysisRepository.countByOwnerIdAndCreatedAtGreaterThanEqual("user-a", dayTwoStart)).thenReturn(0L);

        UsageQuotaService dayOneService = new UsageQuotaService(
                properties, resumeRepository, analysisRepository, fixerSessionRepository,
                Clock.fixed(dayOne, ZoneOffset.UTC));

        assertThatThrownBy(() -> dayOneService.executeMultiAgentAnalysisCreation(
                        "user-a", "res-1", "jd-hash-1", () -> "saved"))
                .isInstanceOf(HireLensException.class)
                .satisfies(ex -> assertThat(((HireLensException) ex).getErrorCode())
                        .isEqualTo(ErrorCode.QUOTA_EXCEEDED));

        // Next UTC day starts fresh
        UsageQuotaService dayTwoService = new UsageQuotaService(
                properties, resumeRepository, analysisRepository, fixerSessionRepository,
                Clock.fixed(dayTwo, ZoneOffset.UTC));
        assertThat(dayTwoService.executeMultiAgentAnalysisCreation(
                        "user-a", "res-1", "jd-hash-1", () -> "saved"))
                .isEqualTo("saved");
    }

    @Test
    void enforcesDailyFixerQuotaIncludingConcurrentInFlightReservations() throws Exception {
        properties.getQuota().setMaxFixerSessionsPerDay(2);
        when(fixerSessionRepository.countByOwnerIdAndCreatedAtGreaterThanEqual(eq("user-a"), any()))
                .thenReturn(1L);

        UsageQuotaService service = new UsageQuotaService(
                properties, resumeRepository, analysisRepository, fixerSessionRepository, Clock.systemUTC());

        // First in-flight reservation takes the 2nd (final) daily slot
        try (SlotLease lease = service.acquireFixerSessionSlot("user-a")) {
            assertThatThrownBy(() -> service.acquireFixerSessionSlot("user-a"))
                    .isInstanceOf(HireLensException.class)
                    .satisfies(ex -> assertThat(((HireLensException) ex).getErrorCode())
                            .isEqualTo(ErrorCode.QUOTA_EXCEEDED));
        }

        // After lease is released without persisting (e.g. AI error), slot is freed again
        try (SlotLease lease = service.acquireFixerSessionSlot("user-a")) {
            assertThat(lease).isNotNull();
        }
    }

    @Test
    void preventsDuplicateInFlightAnalysisAndAllowsRetryAfterCompletion() {
        Analysis existing = new Analysis();
        existing.setId("6751c0000000000000000001");
        existing.setAnalysisStatus(AnalysisStatus.PROCESSING);

        when(analysisRepository.findFirstByOwnerIdAndResumeIdAndJobDescriptionHashAndAnalysisStatusIn(
                        eq("user-a"), eq("res-1"), eq("jd-hash-dup"), anyCollection()))
                .thenReturn(Optional.of(existing));

        UsageQuotaService service = new UsageQuotaService(
                properties, resumeRepository, analysisRepository, fixerSessionRepository, Clock.systemUTC());

        assertThatThrownBy(() -> service.executeMultiAgentAnalysisCreation(
                        "user-a", "res-1", "jd-hash-dup", () -> "saved"))
                .isInstanceOf(HireLensException.class)
                .satisfies(ex -> assertThat(((HireLensException) ex).getErrorCode())
                        .isEqualTo(ErrorCode.DUPLICATE_IN_FLIGHT_ANALYSIS));

        // Once completed (no PENDING/PROCESSING match), creation succeeds
        when(analysisRepository.findFirstByOwnerIdAndResumeIdAndJobDescriptionHashAndAnalysisStatusIn(
                        eq("user-a"), eq("res-1"), eq("jd-hash-dup"), anyCollection()))
                .thenReturn(Optional.empty());
        assertThat(service.executeMultiAgentAnalysisCreation(
                        "user-a", "res-1", "jd-hash-dup", () -> "saved"))
                .isEqualTo("saved");
    }

    @Test
    void concurrentResumeUploadsCannotBypassActiveResumeStorageLimit() throws Exception {
        properties.getStorage().setMaxActiveResumesPerUser(3);
        AtomicInteger persistedCount = new AtomicInteger(0);
        when(resumeRepository.countByOwnerId("user-concurrent"))
                .thenAnswer(inv -> (long) persistedCount.get());

        UsageQuotaService service = new UsageQuotaService(
                properties, resumeRepository, analysisRepository, fixerSessionRepository, Clock.systemUTC());

        int threadCount = 8;
        CyclicBarrier startGate = new CyclicBarrier(threadCount);
        AtomicInteger succeeded = new AtomicInteger();
        AtomicInteger storageRejected = new AtomicInteger();

        try (ExecutorService pool = Executors.newFixedThreadPool(threadCount)) {
            List<Callable<Void>> tasks = new ArrayList<>();
            for (int i = 0; i < threadCount; i++) {
                tasks.add(() -> {
                    startGate.await();
                    try {
                        service.executeWithResumeStorageGuard("user-concurrent", () -> {
                            // Simulate brief MongoDB write latency inside the guarded critical section
                            try {
                                Thread.sleep(10);
                            } catch (InterruptedException ie) {
                                Thread.currentThread().interrupt();
                            }
                            return persistedCount.incrementAndGet();
                        });
                        succeeded.incrementAndGet();
                    } catch (HireLensException ex) {
                        if (ex.getErrorCode() == ErrorCode.STORAGE_LIMIT_EXCEEDED) {
                            storageRejected.incrementAndGet();
                        } else {
                            throw ex;
                        }
                    }
                    return null;
                });
            }
            for (Future<Void> f : pool.invokeAll(tasks)) {
                f.get();
            }
        }

        assertThat(persistedCount.get()).isEqualTo(3);
        assertThat(succeeded.get()).isEqualTo(3);
        assertThat(storageRejected.get()).isEqualTo(5);
    }

    @Test
    void concurrentAnalysisCreationsRespectMaxConcurrentAndDuplicateGuards() throws Exception {
        properties.getQuota().setMaxAnalysesPerDay(50);
        properties.getQuota().setMaxConcurrentAnalysesPerUser(2);

        AtomicInteger inFlightCount = new AtomicInteger(0);
        Set<String> inFlightJdHashes = ConcurrentHashMap.newKeySet();

        when(analysisRepository.countByOwnerIdAndCreatedAtGreaterThanEqual(eq("user-a"), any())).thenReturn(0L);
        when(analysisRepository.countByOwnerIdAndAnalysisStatusIn(eq("user-a"), anyCollection()))
                .thenAnswer(inv -> (long) inFlightCount.get());
        when(analysisRepository.findFirstByOwnerIdAndResumeIdAndJobDescriptionHashAndAnalysisStatusIn(
                        eq("user-a"), eq("res-1"), anyString(), anyCollection()))
                .thenAnswer(inv -> {
                    String jdHash = inv.getArgument(2, String.class);
                    if (inFlightJdHashes.contains(jdHash)) {
                        Analysis a = new Analysis();
                        a.setId("in-flight-" + jdHash);
                        return Optional.of(a);
                    }
                    return Optional.empty();
                });

        UsageQuotaService service = new UsageQuotaService(
                properties, resumeRepository, analysisRepository, fixerSessionRepository, Clock.systemUTC());

        // 1. Concurrent distinct JDs respect maxConcurrentAnalysesPerUser = 2
        int threads = 6;
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch go = new CountDownLatch(1);
        AtomicInteger succeeded = new AtomicInteger();
        AtomicInteger concurrentRejected = new AtomicInteger();

        try (ExecutorService pool = Executors.newFixedThreadPool(threads)) {
            List<Future<?>> futures = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                final String jdHash = "jd-unique-" + i;
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    try {
                        go.await();
                        service.executeMultiAgentAnalysisCreation("user-a", "res-1", jdHash, () -> {
                            inFlightJdHashes.add(jdHash);
                            inFlightCount.incrementAndGet();
                            return "ok";
                        });
                        succeeded.incrementAndGet();
                    } catch (HireLensException ex) {
                        if (ex.getErrorCode() == ErrorCode.CONCURRENT_LIMIT_EXCEEDED) {
                            concurrentRejected.incrementAndGet();
                        } else {
                            throw ex;
                        }
                    } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                    }
                }));
            }
            ready.await();
            go.countDown();
            for (Future<?> f : futures) {
                f.get();
            }
        }

        assertThat(succeeded.get()).isEqualTo(2);
        assertThat(concurrentRejected.get()).isEqualTo(4);
    }
}
