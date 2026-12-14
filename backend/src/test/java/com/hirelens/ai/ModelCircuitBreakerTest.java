package com.hirelens.ai;

import static org.assertj.core.api.Assertions.assertThat;

import com.hirelens.ai.ModelCircuitBreaker.Permission;
import com.hirelens.ai.ModelCircuitBreaker.State;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class ModelCircuitBreakerTest {

    private AiProperties properties;
    private MutableClock clock;
    private ModelCircuitBreaker breaker;

    @BeforeEach
    void setUp() {
        properties = new AiProperties();
        properties.getCircuitBreaker().setEnabled(true);
        properties.getCircuitBreaker().setFailureThreshold(3);
        properties.getCircuitBreaker().setOpenSeconds(30);
        properties.getCircuitBreaker().setHalfOpenMaxProbes(1);

        clock = new MutableClock(Instant.parse("2026-12-03T15:00:00Z"));
        breaker = new ModelCircuitBreaker(properties, clock);
    }

    @Test
    void transitionsClosedToOpenToHalfOpenAndBackToClosedOnRecovery() {
        String model = "gemini-primary";
        assertThat(breaker.getState(model)).isEqualTo(State.CLOSED);

        for (int i = 0; i < 3; i++) {
            Permission p = breaker.tryAcquire(model);
            assertThat(p).isEqualTo(Permission.ALLOWED);
            breaker.recordTransientFailure(model, p);
        }

        // Now OPEN and rejects calls during cooldown
        assertThat(breaker.getState(model)).isEqualTo(State.OPEN);
        assertThat(breaker.tryAcquire(model)).isEqualTo(Permission.REJECTED_OPEN);

        // Advance clock past cooldown -> HALF_OPEN allows 1 recovery probe
        clock.advanceSeconds(31);
        assertThat(breaker.getState(model)).isEqualTo(State.HALF_OPEN);

        Permission probe = breaker.tryAcquire(model);
        assertThat(probe).isEqualTo(Permission.HALF_OPEN_PROBE);
        assertThat(breaker.tryAcquire(model)).isEqualTo(Permission.REJECTED_HALF_OPEN_BUSY);

        // Probe succeeds -> CLOSED again
        breaker.recordSuccess(model, probe);
        assertThat(breaker.getState(model)).isEqualTo(State.CLOSED);
        assertThat(breaker.tryAcquire(model)).isEqualTo(Permission.ALLOWED);
    }

    @Test
    void failedHalfOpenProbeReopensCircuitForFreshCooldown() {
        String model = "gemini-primary";
        for (int i = 0; i < 3; i++) {
            breaker.recordTransientFailure(model, breaker.tryAcquire(model));
        }
        clock.advanceSeconds(31);

        Permission probe = breaker.tryAcquire(model);
        assertThat(probe).isEqualTo(Permission.HALF_OPEN_PROBE);
        breaker.recordTransientFailure(model, probe);

        assertThat(breaker.getState(model)).isEqualTo(State.OPEN);
        assertThat(breaker.tryAcquire(model)).isEqualTo(Permission.REJECTED_OPEN);

        // Still OPEN at +20s, HALF_OPEN again at +31s
        clock.advanceSeconds(20);
        assertThat(breaker.tryAcquire(model)).isEqualTo(Permission.REJECTED_OPEN);
        clock.advanceSeconds(11);
        assertThat(breaker.tryAcquire(model)).isEqualTo(Permission.HALF_OPEN_PROBE);
    }

    @Test
    void concurrentRequestsCannotCauseUncontrolledHalfOpenProbes() throws Exception {
        String model = "gemini-primary";
        for (int i = 0; i < 3; i++) {
            breaker.recordTransientFailure(model, breaker.tryAcquire(model));
        }
        clock.advanceSeconds(31);

        int threads = 8;
        CyclicBarrier gate = new CyclicBarrier(threads);
        AtomicInteger grantedProbes = new AtomicInteger();
        AtomicInteger rejectedBusy = new AtomicInteger();

        try (ExecutorService pool = Executors.newFixedThreadPool(threads)) {
            List<Callable<Void>> tasks = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                tasks.add(() -> {
                    gate.await();
                    Permission p = breaker.tryAcquire(model);
                    if (p == Permission.HALF_OPEN_PROBE) {
                        grantedProbes.incrementAndGet();
                    } else if (p == Permission.REJECTED_HALF_OPEN_BUSY) {
                        rejectedBusy.incrementAndGet();
                    } else {
                        throw new AssertionError("Unexpected permission in HALF_OPEN race: " + p);
                    }
                    return null;
                });
            }
            for (Future<Void> f : pool.invokeAll(tasks)) {
                f.get();
            }
        }

        assertThat(grantedProbes.get()).isEqualTo(1);
        assertThat(rejectedBusy.get()).isEqualTo(threads - 1);
    }

    @Test
    void ignoresStalePermissionsAcrossStateTransitionsAndReleasesProbesCleanly() {
        String model = "gemini-primary";

        // 1. Acquire a pre-outage ALLOWED permission before the breaker opens
        Permission staleAllowed = breaker.tryAcquire(model);
        assertThat(staleAllowed).isEqualTo(Permission.ALLOWED);

        for (int i = 0; i < 3; i++) {
            breaker.recordTransientFailure(model, breaker.tryAcquire(model));
        }
        assertThat(breaker.getState(model)).isEqualTo(State.OPEN);

        // Stale ALLOWED success must NOT force-close an OPEN breaker
        breaker.recordSuccess(model, staleAllowed);
        assertThat(breaker.getState(model)).isEqualTo(State.OPEN);

        // Advance to HALF_OPEN and acquire the 1 allowed recovery probe
        clock.advanceSeconds(31);
        Permission activeProbe = breaker.tryAcquire(model);
        assertThat(activeProbe).isEqualTo(Permission.HALF_OPEN_PROBE);
        assertThat(breaker.activeHalfOpenProbeCount(model)).isEqualTo(1);

        // Stale ALLOWED failure arriving during HALF_OPEN must NOT corrupt activeHalfOpenProbes or reopen
        breaker.recordTransientFailure(model, staleAllowed);
        assertThat(breaker.getState(model)).isEqualTo(State.HALF_OPEN);
        assertThat(breaker.activeHalfOpenProbeCount(model)).isEqualTo(1);

        // Non-circuit releaseProbe frees slot cleanly so another probe can run
        breaker.releaseProbe(model, activeProbe);
        assertThat(breaker.activeHalfOpenProbeCount(model)).isZero();

        // Allow 2 probes -> first succeeds and closes circuit; second stale probe fails and must NOT re-open CLOSED
        properties.getCircuitBreaker().setHalfOpenMaxProbes(2);
        Permission probeA = breaker.tryAcquire(model);
        Permission probeB = breaker.tryAcquire(model);
        breaker.recordSuccess(model, probeA);
        assertThat(breaker.getState(model)).isEqualTo(State.CLOSED);

        breaker.recordTransientFailure(model, probeB);
        assertThat(breaker.getState(model)).isEqualTo(State.CLOSED);
    }

    static final class MutableClock extends Clock {
        private final AtomicReference<Instant> current;

        MutableClock(Instant initial) {
            this.current = new AtomicReference<>(initial);
        }

        void advanceSeconds(long seconds) {
            current.updateAndGet(now -> now.plusSeconds(seconds));
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return current.get();
        }
    }
}
