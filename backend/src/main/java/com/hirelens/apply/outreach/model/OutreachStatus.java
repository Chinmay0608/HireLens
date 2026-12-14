package com.hirelens.apply.outreach.model;

/**
 * Candidate-reviewed outreach workflow status. HireLens prepares drafts in "Apply with me" mode
 * and never auto-sends emails without candidate confirmation.
 */
public enum OutreachStatus {
    DRAFT,
    OPENED_IN_GMAIL,
    SENT,
    REPLIED,
    ARCHIVED
}
