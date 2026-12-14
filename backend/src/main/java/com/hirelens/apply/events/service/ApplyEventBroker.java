package com.hirelens.apply.events.service;

import com.hirelens.apply.events.model.ApplyStreamEvent;
import com.hirelens.apply.events.model.ApplyStreamEventType;
import com.hirelens.apply.events.repository.ApplyStreamEventRepository;
import com.hirelens.common.exception.ErrorCode;
import com.hirelens.common.exception.HireLensException;
import com.hirelens.limits.config.LimitsProperties;
import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * Authenticated per-user SSE broker for HireLens Apply events with persisted 24h MongoDB replay
 * ({@code Last-Event-ID}), per-emitter sequence deduplication, and bounded concurrent streams per
 * user following the security and reliability pattern of {@code AnalysisProgressBroker}.
 */
@Component
public class ApplyEventBroker {

    private static final Logger log = LoggerFactory.getLogger(ApplyEventBroker.class);
    private static final long SSE_TIMEOUT_MS = 5L * 60 * 1000;
    private static final Duration EVENT_TTL = Duration.ofHours(24);

    private final ApplyStreamEventRepository eventRepository;
    private final LimitsProperties limitsProperties;
    private final Map<String, CopyOnWriteArrayList<SubscriberEntry>> subscribersByOwner =
            new ConcurrentHashMap<>();
    private final Map<String, AtomicInteger> activeSubscribersByOwner = new ConcurrentHashMap<>();
    private final AtomicLong sequenceGenerator =
            new AtomicLong(Instant.now().toEpochMilli() * 1000L);
    private final Object registrationLock = new Object();

    @Autowired
    public ApplyEventBroker(
            ApplyStreamEventRepository eventRepository,
            LimitsProperties limitsProperties) {
        this.eventRepository = eventRepository;
        this.limitsProperties = limitsProperties != null ? limitsProperties : new LimitsProperties();
    }

    public record ApplyStreamEventDto(
            String eventId,
            long sequence,
            String eventType,
            String summary,
            Map<String, Object> payload,
            Instant createdAt) {

        public static ApplyStreamEventDto from(ApplyStreamEvent event) {
            return new ApplyStreamEventDto(
                    event.getEventId(),
                    event.getSequence(),
                    event.getEventType() != null ? event.getEventType().name() : "UNKNOWN",
                    event.getSummary(),
                    event.getPayload() == null ? Map.of() : Map.copyOf(event.getPayload()),
                    event.getCreatedAt());
        }
    }

    public ApplyStreamEvent publish(
            String ownerId,
            ApplyStreamEventType eventType,
            String summary,
            Map<String, Object> payload) {
        if (!StringUtils.hasText(ownerId) || eventType == null) {
            return null;
        }
        Instant now = Instant.now();
        long seq = nextSequence(now);
        String eventId = ownerId + ":" + seq;

        ApplyStreamEvent entity = new ApplyStreamEvent();
        entity.setEventId(eventId);
        entity.setOwnerId(ownerId);
        entity.setSequence(seq);
        entity.setEventType(eventType);
        entity.setSummary(summary == null ? "" : summary);
        entity.setPayload(payload == null ? Map.of() : payload);
        entity.setCreatedAt(now);
        entity.setExpiresAt(now.plus(EVENT_TTL));

        ApplyStreamEvent persisted = eventRepository != null ? eventRepository.save(entity) : entity;
        ApplyStreamEventDto dto = ApplyStreamEventDto.from(persisted);

        List<SubscriberEntry> targets;
        synchronized (registrationLock) {
            CopyOnWriteArrayList<SubscriberEntry> list = subscribersByOwner.get(ownerId);
            if (list == null || list.isEmpty()) {
                return persisted;
            }
            targets = List.copyOf(list);
        }

        for (SubscriberEntry entry : targets) {
            sendSafely(entry, dto);
        }
        return persisted;
    }

    public SseEmitter subscribe(String ownerId, String lastEventId) {
        String normalizedOwner = StringUtils.hasText(ownerId) ? ownerId.trim() : "unknown";
        SseEmitter emitter = new SseEmitter(SSE_TIMEOUT_MS);

        long lastSeenSequence = resolveLastSequence(normalizedOwner, lastEventId);

        // Register subscriber BEFORE reading persisted events to close the subscribe/publish race window
        SubscriberEntry entry = registerSubscriber(normalizedOwner, emitter, lastSeenSequence);
        Runnable cleanup = () -> removeSubscriber(entry);
        emitter.onCompletion(cleanup);
        emitter.onTimeout(cleanup);
        emitter.onError(ex -> cleanup.run());

        // Hydrate missed persisted events immediately
        if (eventRepository != null) {
            List<ApplyStreamEvent> missed;
            if (lastSeenSequence > 0L) {
                missed = eventRepository.findTop100ByOwnerIdAndSequenceGreaterThanOrderBySequenceAsc(
                        normalizedOwner, lastSeenSequence);
            } else {
                List<ApplyStreamEvent> recentDesc =
                        eventRepository.findTop20ByOwnerIdOrderBySequenceDesc(normalizedOwner);
                missed = new ArrayList<>(recentDesc);
                Collections.reverse(missed);
            }
            for (ApplyStreamEvent ev : missed) {
                if (!sendSafely(entry, ApplyStreamEventDto.from(ev))) {
                    return emitter;
                }
            }
        }

        // Always emit a lightweight connected heartbeat comment so HTTP response headers flush promptly
        synchronized (entry.sendLock) {
            try {
                emitter.send(SseEmitter.event().comment("connected"));
            } catch (IOException | IllegalStateException ex) {
                removeSubscriber(entry);
            }
        }
        return emitter;
    }

    public long parseLastSequence(String lastEventId) {
        if (!StringUtils.hasText(lastEventId)) {
            return 0L;
        }
        String trimmed = lastEventId.trim();
        int colon = trimmed.lastIndexOf(':');
        String candidate = colon >= 0 ? trimmed.substring(colon + 1) : trimmed;
        try {
            return Math.max(0L, Long.parseLong(candidate));
        } catch (NumberFormatException ex) {
            return 0L;
        }
    }

    public int activeSubscriberCountForOwner(String ownerId) {
        AtomicInteger counter = activeSubscribersByOwner.get(ownerId);
        return counter != null ? Math.max(0, counter.get()) : 0;
    }

    private long resolveLastSequence(String ownerId, String lastEventId) {
        if (!StringUtils.hasText(lastEventId)) {
            return 0L;
        }
        long parsed = parseLastSequence(lastEventId);
        if (parsed > 0L) {
            return parsed;
        }
        if (eventRepository != null) {
            return eventRepository.findByOwnerIdAndEventId(ownerId, lastEventId.trim())
                    .map(ApplyStreamEvent::getSequence)
                    .orElse(0L);
        }
        return 0L;
    }

    private long nextSequence(Instant now) {
        long floor = now.toEpochMilli() * 1000L;
        return sequenceGenerator.updateAndGet(prev -> Math.max(prev + 1L, floor));
    }

    private SubscriberEntry registerSubscriber(
            String ownerId, SseEmitter emitter, long initialSequence) {
        synchronized (registrationLock) {
            if (limitsProperties.isEnabled()) {
                int maxPerUser = limitsProperties.getSse().getMaxConcurrentPerUser();
                int currentForOwner = activeSubscriberCountForOwner(ownerId);
                if (maxPerUser > 0 && currentForOwner >= maxPerUser) {
                    throw new HireLensException(
                            ErrorCode.CONCURRENT_LIMIT_EXCEEDED,
                            "Maximum concurrent live Apply event streams per user reached ("
                                    + maxPerUser + "). Close an existing tab or use polling.");
                }
            }
            SubscriberEntry entry = new SubscriberEntry(ownerId, emitter, initialSequence);
            subscribersByOwner.computeIfAbsent(ownerId, k -> new CopyOnWriteArrayList<>()).add(entry);
            activeSubscribersByOwner.computeIfAbsent(ownerId, k -> new AtomicInteger()).incrementAndGet();
            return entry;
        }
    }

    private boolean sendSafely(SubscriberEntry entry, ApplyStreamEventDto dto) {
        synchronized (entry.sendLock) {
            if (dto.sequence() <= entry.lastSentSequence) {
                return true;
            }
            try {
                entry.emitter.send(SseEmitter.event()
                        .id(dto.eventId())
                        .name(dto.eventType())
                        .data(dto, MediaType.APPLICATION_JSON));
                entry.lastSentSequence = Math.max(entry.lastSentSequence, dto.sequence());
                return true;
            } catch (IOException | IllegalStateException ex) {
                log.debug("Apply SSE client disconnected for ownerId={}: {}", entry.ownerId, ex.getMessage());
                removeSubscriber(entry);
                return false;
            }
        }
    }

    private void removeSubscriber(SubscriberEntry entry) {
        if (entry == null) {
            return;
        }
        synchronized (registrationLock) {
            CopyOnWriteArrayList<SubscriberEntry> list = subscribersByOwner.get(entry.ownerId);
            if (list != null) {
                list.remove(entry);
                if (list.isEmpty()) {
                    subscribersByOwner.remove(entry.ownerId, list);
                }
            }
            if (entry.cleanedUp.compareAndSet(false, true)) {
                activeSubscribersByOwner.computeIfPresent(
                        entry.ownerId,
                        (k, counter) -> counter.decrementAndGet() <= 0 ? null : counter);
            }
        }
    }

    private static final class SubscriberEntry {
        final String ownerId;
        final SseEmitter emitter;
        final Object sendLock = new Object();
        final AtomicBoolean cleanedUp = new AtomicBoolean(false);
        long lastSentSequence;

        SubscriberEntry(String ownerId, SseEmitter emitter, long initialSequence) {
            this.ownerId = ownerId;
            this.emitter = emitter;
            this.lastSentSequence = initialSequence;
        }
    }
}
