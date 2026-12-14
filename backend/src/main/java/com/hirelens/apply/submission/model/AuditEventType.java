package com.hirelens.apply.submission.model;

/**
 * Append-only audit trail event types across an {@code ApplicationDraft}'s lifecycle.
 */
public enum AuditEventType {
    DRAFT_CREATED,
    RESUME_CHANGED,
    QUESTIONS_ANALYZED,
    AI_ANSWERS_DRAFTED,
    ANSWERS_UPDATED,
    APPROVAL_GRANTED,
    APPROVAL_INVALIDATED,
    APPROVAL_REVOKED,
    SUBMISSION_STARTED,
    SUBMISSION_CONFIRMED,
    SUBMISSION_FAILED,
    MANUAL_ACTION_REQUIRED,
    OUTCOME_UPDATED
}
