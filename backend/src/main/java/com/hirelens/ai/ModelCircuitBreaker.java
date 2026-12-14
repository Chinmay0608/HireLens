package com.hirelens.ai;

import java.time.Clock;
import java.time.Instant;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Thread-safe per-model circuit breaker with CLOSED, OPEN, and HALF_OPEN states.
 *
 * <p>Strictly tracks permission provenance ({@link Permission#ALLOWED} vs.
 * {@link Permission#HALF_OPEN_PROBE}) so slow in-flight requests from an earlier state cannot
 * corrupt {@code activeHalfOpenProbes} or prematurely transition a recovering or closed breaker.
 *
 * <p>Single-instance limitation: state is held in local JVM memory (matching Bucket4j limits).
 */
@Component
public class ModelCircuitBreaker {

    private static final Logger log = LoggerFactory.getLogger(ModelCircuitBreaker.class);

    public enum State {
        CLOSED,
        OPEN,
        HALF_OPEN
    }

    public enum Permission {
        ALLOWED,
        HALF_OPEN_PROBE,
        REJECTED_OPEN,
        REJECTED_HALF_OPEN_BUSY;

        public boolean isPermitted() {
            return this == ALLOWED || this == HALF_OPEN_PROBE;
        }
    }

    private final AiProperties properties;
    private final Clock clock;
    private final ConcurrentHashMap<String, ModelSlot> slots = new ConcurrentHashMap<>();

    @Autowired
    public ModelCircuitBreaker(AiProperties properties) {
        this(properties, Clock.systemUTC());
    }

    public ModelCircuitBreaker(AiProperties properties, Clock clock) {
        this.properties = properties;
        this.clock = clock != null ? clock : Clock.systemUTC();
    }

    public Permission tryAcquire(String model) {
        if (!isEnabled()) {
            return Permission.ALLOWED;
        }
        ModelSlot slot = slotFor(model);
        Instant now = clock.instant();
        synchronized (slot) {
            if (slot.state == State.CLOSED) {
                return Permission.ALLOWED;
            }
            if (slot.state == State.OPEN) {
                if (slot.openUntil != null && now.isBefore(slot.openUntil)) {
                    return Permission.REJECTED_OPEN;
                }
                slot.state = State.HALF_OPEN;
                slot.activeHalfOpenProbes = 1;
                log.info("AI model circuit breaker transitioned OPEN -> HALF_OPEN model={}", model);
                return Permission.HALF_OPEN_PROBE;
            }
            int maxProbes = Math.max(1, properties.getCircuitBreaker().getHalfOpenMaxProbes());
            if (slot.activeHalfOpenProbes < maxProbes) {
                slot.activeHalfOpenProbes++;
                return Permission.HALF_OPEN_PROBE;
            }
            return Permission.REJECTED_HALF_OPEN_BUSY;
        }
    }

    public void recordSuccess(String model, Permission permission) {
        if (!isEnabled() || permission == null || !permission.isPermitted()) {
            return;
        }
        ModelSlot slot = slotFor(model);
        synchronized (slot) {
            if (permission == Permission.HALF_OPEN_PROBE) {
                if (slot.state == State.HALF_OPEN) {
                    slot.consecutiveFailures = 0;
                    slot.openUntil = null;
                    slot.activeHalfOpenProbes = 0;
                    slot.state = State.CLOSED;
                    log.info("AI model circuit breaker transitioned HALF_OPEN -> CLOSED model={}", model);
                }
                return;
            }
            // Stale ALLOWED requests that succeeded after an outage already opened the circuit
            // must not force-close an OPEN or HALF_OPEN breaker.
            if (slot.state == State.CLOSED) {
                slot.consecutiveFailures = 0;
            }
        }
    }

    public void recordTransientFailure(String model, Permission permission) {
        if (!isEnabled() || permission == null || !permission.isPermitted()) {
            return;
        }
        ModelSlot slot = slotFor(model);
        Instant now = clock.instant();
        int threshold = Math.max(1, properties.getCircuitBreaker().getFailureThreshold());
        long openSeconds = Math.max(1L, properties.getCircuitBreaker().getOpenSeconds());

        synchronized (slot) {
            if (permission == Permission.HALF_OPEN_PROBE) {
                // Only transition HALF_OPEN -> OPEN if the breaker is still in HALF_OPEN;
                // a stale probe finishing after another probe already closed the breaker is ignored.
                if (slot.state == State.HALF_OPEN) {
                    slot.activeHalfOpenProbes = 0;
                    slot.state = State.OPEN;
                    slot.openUntil = now.plusSeconds(openSeconds);
                    log.warn(
                            "AI model circuit breaker transitioned HALF_OPEN -> OPEN model={} openSeconds={}",
                            model,
                            openSeconds);
                }
                return;
            }

            // ALLOWED permission: only count failures while CLOSED so stale pre-open requests
            // cannot corrupt activeHalfOpenProbes or re-open a recovering HALF_OPEN breaker.
            if (slot.state == State.CLOSED) {
                slot.consecutiveFailures++;
                if (slot.consecutiveFailures >= threshold) {
                    slot.state = State.OPEN;
                    slot.openUntil = now.plusSeconds(openSeconds);
                    log.warn(
                            "AI model circuit breaker transitioned CLOSED -> OPEN model={} failures={} openSeconds={}",
                            model,
                            slot.consecutiveFailures,
                            openSeconds);
                }
            }
        }
    }

    /**
     * Releases a HALF_OPEN probe permit when an attempt exits via a non-circuit error
     * (e.g., permanent schema/config error, interruption, or unchecked {@link Error}) so the
     * breaker never stalls in HALF_OPEN.
     */
    public void releaseProbe(String model, Permission permission) {
        if (!isEnabled() || permission != Permission.HALF_OPEN_PROBE) {
            return;
        }
        ModelSlot slot = slotFor(model);
        synchronized (slot) {
            if (slot.state == State.HALF_OPEN) {
                slot.activeHalfOpenProbes = Math.max(0, slot.activeHalfOpenProbes - 1);
            }
        }
    }

    public int activeHalfOpenProbeCount(String model) {
        ModelSlot slot = slots.get(normalize(model));
        if (slot == null) {
            return 0;
        }
        synchronized (slot) {
            return slot.activeHalfOpenProbes;
        }
    }

    public State getState(String model) {
        if (!isEnabled()) {
            return State.CLOSED;
        }
        ModelSlot slot = slots.get(normalize(model));
        if (slot == null) {
            return State.CLOSED;
        }
        synchronized (slot) {
            if (slot.state == State.OPEN
                    && slot.openUntil != null
                    && !clock.instant().isBefore(slot.openUntil)) {
                return State.HALF_OPEN;
            }
            return slot.state;
        }
    }

    public void resetAll() {
        slots.clear();
    }

    private boolean isEnabled() {
        return properties != null
                && properties.getCircuitBreaker() != null
                && properties.getCircuitBreaker().isEnabled();
    }

    private ModelSlot slotFor(String model) {
        return slots.computeIfAbsent(normalize(model), k -> new ModelSlot());
    }

    private String normalize(String model) {
        return model == null ? "default" : model.trim();
    }

    private static final class ModelSlot {
        State state = State.CLOSED;
        int consecutiveFailures = 0;
        int activeHalfOpenProbes = 0;
        Instant openUntil = null;
    }
}
