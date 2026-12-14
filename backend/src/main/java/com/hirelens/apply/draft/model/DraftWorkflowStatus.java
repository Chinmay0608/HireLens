package com.hirelens.apply.draft.model;

/**
 * Lifecycle workflow states for an {@link ApplicationDraft} across preparation, review,
 * explicit approval, and submission tracking.
 */
public enum DraftWorkflowStatus {
    PREPARING,
    NEEDS_CANDIDATE_INPUT,
    READY_FOR_REVIEW,
    APPROVED,
    SUBMISSION_IN_PROGRESS,
    SUBMITTED_CONFIRMED,
    SUBMISSION_FAILED,
    MANUAL_ACTION_REQUIRED
}
