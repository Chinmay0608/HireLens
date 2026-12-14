package com.hirelens.analysis.event;

import com.hirelens.analysis.model.Analysis;
import com.hirelens.analysis.model.AnalysisProgressEvent;
import com.hirelens.analysis.model.AnalysisStatus;
import com.hirelens.common.exception.ErrorCode;
import com.hirelens.common.exception.HireLensException;
import com.hirelens.limits.config.LimitsProperties;
import java.io.IOException;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * In-process SSE broker with lossless replay/reconnection hydration from persisted MongoDB events,
 * post-registration terminal recheck (closing the subscribe/publish race window), per-emitter
 * sequence deduplication, and bounded concurrent subscriber caps per analysis and per user.
 */
@Component
public class AnalysisProgressBroker {

    private static final Logger log = LoggerFactory.getLogger(AnalysisProgressBroker.class);
    private static final long SSE_TIMEOUT_MS = 5L * 60 * 1000;

    private final LimitsProperties limitsProperties;
    private final Map<String, CopyOnWriteArrayList<SubscriberEntry>> subscribers = new ConcurrentHashMap<>();
    private final Map<String, AtomicInteger> activeSubscribersByOwner = new ConcurrentHashMap<>();
    private final Object registrationLock = new Object();

    public AnalysisProgressBroker() {
        this(new LimitsProperties());
    }

    @Autowired
    public AnalysisProgressBroker(LimitsProperties limitsProperties) {
        this.limitsProperties = limitsProperties != null ? limitsProperties : new LimitsProperties();
    }

    public SseEmitter subscribe(Analysis persistedAnalysis, String lastEventId) {
        return subscribe(persistedAnalysis, lastEventId, () -> persistedAnalysis);
    }

    /**
     * Registers an SSE subscriber, immediately rechecks the latest persisted analysis state via
     * {@code latestSnapshotSupplier} after registration (preventing missed terminal events in the
     * subscribe/publish window), replays unseen events in sequence order, and immediately completes
     * and unregisters if the analysis became terminal during registration.
     */
    public SseEmitter subscribe(
            Analysis persistedAnalysis,
            String lastEventId,
            Supplier<Analysis> latestSnapshotSupplier) {
        String analysisId = persistedAnalysis.getId();
        String ownerId = StringUtils.hasText(persistedAnalysis.getOwnerId())
                ? persistedAnalysis.getOwnerId()
                : "unknown";
        SseEmitter emitter = new SseEmitter(SSE_TIMEOUT_MS);

        int lastSeenSequence = parseLastSequence(lastEventId);
        boolean alreadyTerminal = isTerminal(persistedAnalysis);

        SubscriberEntry entry = null;
        if (!alreadyTerminal) {
            entry = registerSubscriber(analysisId, ownerId, emitter, lastSeenSequence);
            final SubscriberEntry registeredEntry = entry;
            Runnable cleanup = () -> removeSubscriber(registeredEntry);
            emitter.onCompletion(cleanup);
            emitter.onTimeout(cleanup);
            emitter.onError(ex -> cleanup.run());
        }

        // Recheck latest persisted snapshot AFTER subscriber registration to close the subscribe/publish race window
        Analysis effectiveSnapshot = persistedAnalysis;
        if (!alreadyTerminal && latestSnapshotSupplier != null) {
            Analysis refreshed = latestSnapshotSupplier.get();
            if (refreshed == null) {
                // Analysis was deleted between authorization check and subscriber registration
                completeSafely(emitter);
                removeSubscriber(entry);
                return emitter;
            }
            effectiveSnapshot = refreshed;
            alreadyTerminal = isTerminal(effectiveSnapshot);
        }

        // Hydrate missed persisted events immediately (covers early start & Last-Event-ID reconnects)
        List<AnalysisProgressEvent> persistedEvents = effectiveSnapshot.getProgressEvents();
        if (persistedEvents != null && !persistedEvents.isEmpty()) {
            List<AnalysisProgressEvent> missed = persistedEvents.stream()
                    .filter(e -> e.sequence() > lastSeenSequence)
                    .sorted(Comparator.comparingInt(AnalysisProgressEvent::sequence))
                    .toList();
            for (AnalysisProgressEvent event : missed) {
                if (!sendSafely(analysisId, emitter, entry, event)) {
                    return emitter;
                }
            }
        } else if (lastSeenSequence == 0) {
            AnalysisStatus status = effectiveSnapshot.getAnalysisStatus() != null
                    ? effectiveSnapshot.getAnalysisStatus()
                    : AnalysisStatus.PENDING;
            AnalysisProgressEvent snapshot = AnalysisProgressEvent.of(
                    analysisId,
                    Math.max(1, effectiveSnapshot.getLastEventSequence()),
                    status.isTerminal() ? "ANALYSIS_" + status.name() : "ANALYSIS_SNAPSHOT",
                    status,
                    null,
                    null,
                    null,
                    "Current analysis status: " + status.name());
            if (!sendSafely(analysisId, emitter, entry, snapshot)) {
                return emitter;
            }
        }

        if (alreadyTerminal) {
            completeSafely(emitter);
            if (entry != null) {
                removeSubscriber(entry);
            }
        }
        return emitter;
    }

    public void publish(AnalysisProgressEvent event) {
        if (event == null || event.analysisId() == null) {
            return;
        }
        String analysisId = event.analysisId();
        boolean terminal = event.analysisStatus() != null && event.analysisStatus().isTerminal();

        List<SubscriberEntry> targets;
        synchronized (registrationLock) {
            CopyOnWriteArrayList<SubscriberEntry> list = subscribers.get(analysisId);
            if (list == null || list.isEmpty()) {
                return;
            }
            targets = List.copyOf(list);
        }

        for (SubscriberEntry entry : targets) {
            boolean sent = sendSafely(analysisId, entry.emitter, entry, event);
            if (sent && terminal) {
                completeSafely(entry.emitter);
                removeSubscriber(entry);
            }
        }
        if (terminal) {
            synchronized (registrationLock) {
                CopyOnWriteArrayList<SubscriberEntry> remaining = subscribers.remove(analysisId);
                if (remaining != null) {
                    for (SubscriberEntry entry : remaining) {
                        completeSafely(entry.emitter);
                        decrementOwnerCountOnce(entry);
                    }
                }
            }
        }
    }

    public int parseLastSequence(String lastEventId) {
        if (!StringUtils.hasText(lastEventId)) {
            return 0;
        }
        String trimmed = lastEventId.trim();
        int colon = trimmed.lastIndexOf(':');
        String candidate = colon >= 0 ? trimmed.substring(colon + 1) : trimmed;
        try {
            return Math.max(0, Integer.parseInt(candidate));
        } catch (NumberFormatException ex) {
            return 0;
        }
    }

    public int activeSubscriberCount(String analysisId) {
        CopyOnWriteArrayList<SubscriberEntry> list = subscribers.get(analysisId);
        return list != null ? list.size() : 0;
    }

    public int activeSubscriberCountForOwner(String ownerId) {
        AtomicInteger counter = activeSubscribersByOwner.get(ownerId);
        return counter != null ? Math.max(0, counter.get()) : 0;
    }

    private boolean isTerminal(Analysis analysis) {
        return analysis != null
                && analysis.getAnalysisStatus() != null
                && analysis.getAnalysisStatus().isTerminal();
    }

    private SubscriberEntry registerSubscriber(
            String analysisId, String ownerId, SseEmitter emitter, int initialSequence) {
        synchronized (registrationLock) {
            if (limitsProperties.isEnabled()) {
                int maxPerAnalysis = limitsProperties.getSse().getMaxConcurrentPerAnalysis();
                int currentForAnalysis = activeSubscriberCount(analysisId);
                if (maxPerAnalysis > 0 && currentForAnalysis >= maxPerAnalysis) {
                    throw new HireLensException(
                            ErrorCode.CONCURRENT_LIMIT_EXCEEDED,
                            "Maximum concurrent live progress streams for this analysis reached ("
                                    + maxPerAnalysis + "). Close another tab or use status polling.");
                }
                int maxPerUser = limitsProperties.getSse().getMaxConcurrentPerUser();
                int currentForOwner = activeSubscriberCountForOwner(ownerId);
                if (maxPerUser > 0 && currentForOwner >= maxPerUser) {
                    throw new HireLensException(
                            ErrorCode.CONCURRENT_LIMIT_EXCEEDED,
                            "Maximum concurrent live progress streams per user reached ("
                                    + maxPerUser + "). Close an existing tab or wait for an active stream to finish.");
                }
            }
            SubscriberEntry entry = new SubscriberEntry(analysisId, ownerId, emitter, initialSequence);
            subscribers.computeIfAbsent(analysisId, k -> new CopyOnWriteArrayList<>()).add(entry);
            activeSubscribersByOwner.computeIfAbsent(ownerId, k -> new AtomicInteger()).incrementAndGet();
            return entry;
        }
    }

    private boolean sendSafely(
            String analysisId,
            SseEmitter emitter,
            SubscriberEntry entry,
            AnalysisProgressEvent event) {
        Object lock = entry != null ? entry.sendLock : emitter;
        synchronized (lock) {
            if (entry != null && event.sequence() <= entry.lastSentSequence) {
                return true;
            }
            try {
                emitter.send(SseEmitter.event()
                        .id(event.eventId())
                        .name(event.eventType())
                        .data(event, MediaType.APPLICATION_JSON));
                if (entry != null) {
                    entry.lastSentSequence = Math.max(entry.lastSentSequence, event.sequence());
                }
                return true;
            } catch (IOException | IllegalStateException ex) {
                log.debug("SSE client disconnected for analysisId={}: {}", analysisId, ex.getMessage());
                if (entry != null) {
                    removeSubscriber(entry);
                }
                return false;
            }
        }
    }

    private void completeSafely(SseEmitter emitter) {
        try {
            emitter.complete();
        } catch (IllegalStateException ignored) {
            // Already completed or timed out
        }
    }

    private void removeSubscriber(SubscriberEntry entry) {
        if (entry == null) {
            return;
        }
        synchronized (registrationLock) {
            CopyOnWriteArrayList<SubscriberEntry> list = subscribers.get(entry.analysisId);
            if (list != null) {
                list.remove(entry);
                if (list.isEmpty()) {
                    subscribers.remove(entry.analysisId, list);
                }
            }
            decrementOwnerCountOnce(entry);
        }
    }

    private void decrementOwnerCountOnce(SubscriberEntry entry) {
        if (entry.cleanedUp.compareAndSet(false, true)) {
            activeSubscribersByOwner.computeIfPresent(
                    entry.ownerId,
                    (k, counter) -> counter.decrementAndGet() <= 0 ? null : counter);
        }
    }

    private static final class SubscriberEntry {
        final String analysisId;
        final String ownerId;
        final SseEmitter emitter;
        final Object sendLock = new Object();
        final AtomicBoolean cleanedUp = new AtomicBoolean(false);
        int lastSentSequence;

        SubscriberEntry(String analysisId, String ownerId, SseEmitter emitter, int initialSequence) {
            this.analysisId = analysisId;
            this.ownerId = ownerId;
            this.emitter = emitter;
            this.lastSentSequence = initialSequence;
        }
    }
}
