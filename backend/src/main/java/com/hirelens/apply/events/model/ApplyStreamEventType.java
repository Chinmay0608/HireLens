package com.hirelens.apply.events.model;

/**
 * Real-time HireLens Apply SSE event types persisted for {@code Last-Event-ID} replay.
 */
public enum ApplyStreamEventType {
    DISCOVERY_BATCH_INGESTED,
    EVALUATIONS_UPDATED,
    DRAFT_STATUS_CHANGED,
    DIGEST_READY,
    AUTOPILOT_UPDATED,
    AUTOPILOT_INPUT_REQUIRED,
    OUTREACH_UPDATED
}
