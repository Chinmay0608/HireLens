package com.hirelens.apply.submission.model;

/**
 * Candidate-controlled post-submission outcome lifecycle for a confirmed application.
 */
public enum ApplicationOutcomeStatus {
    SUBMITTED_AWAITING_RESPONSE,
    ASSESSMENT_OA,
    INTERVIEWING,
    OFFER_RECEIVED,
    REJECTED,
    WITHDRAWN
}
