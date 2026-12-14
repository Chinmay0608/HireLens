package com.hirelens.apply.events.model;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.index.CompoundIndexes;
import org.springframework.data.mongodb.core.mapping.Document;

/**
 * Bounded persisted per-user Apply SSE stream event supporting lossless {@code Last-Event-ID}
 * reconnection replay with 24-hour MongoDB TTL expiration.
 */
@Document(collection = "apply_stream_events")
@CompoundIndexes({
    @CompoundIndex(
            name = "idx_apply_stream_events_event_id_unique",
            def = "{'eventId': 1}",
            unique = true),
    @CompoundIndex(
            name = "idx_apply_stream_events_owner_seq",
            def = "{'ownerId': 1, 'sequence': 1}")
})
public class ApplyStreamEvent {

    @Id
    private String id;

    private String eventId;
    private String ownerId;
    private long sequence;
    private ApplyStreamEventType eventType;
    private String summary;
    private Map<String, Object> payload = new LinkedHashMap<>();
    private Instant createdAt;
    private Instant expiresAt;

    public ApplyStreamEvent() {
    }

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public String getEventId() {
        return eventId;
    }

    public void setEventId(String eventId) {
        this.eventId = eventId;
    }

    public String getOwnerId() {
        return ownerId;
    }

    public void setOwnerId(String ownerId) {
        this.ownerId = ownerId;
    }

    public long getSequence() {
        return sequence;
    }

    public void setSequence(long sequence) {
        this.sequence = sequence;
    }

    public ApplyStreamEventType getEventType() {
        return eventType;
    }

    public void setEventType(ApplyStreamEventType eventType) {
        this.eventType = eventType;
    }

    public String getSummary() {
        return summary;
    }

    public void setSummary(String summary) {
        this.summary = summary;
    }

    public Map<String, Object> getPayload() {
        return payload;
    }

    public void setPayload(Map<String, Object> payload) {
        this.payload = payload == null ? new LinkedHashMap<>() : new LinkedHashMap<>(payload);
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(Instant createdAt) {
        this.createdAt = createdAt;
    }

    public Instant getExpiresAt() {
        return expiresAt;
    }

    public void setExpiresAt(Instant expiresAt) {
        this.expiresAt = expiresAt;
    }
}
