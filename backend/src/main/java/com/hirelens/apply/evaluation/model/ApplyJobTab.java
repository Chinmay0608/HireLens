package com.hirelens.apply.evaluation.model;

/**
 * Dashboard review bucket tabs for browsing evaluated opportunities in HireLens Apply.
 */
public enum ApplyJobTab {
    /** Active, non-dismissed, non-ineligible jobs with compensation verified >= target minimum. */
    QUALIFIED_10LPA_PLUS,
    /** Active, non-dismissed, non-ineligible jobs whose compensation range overlaps target minimum. */
    RANGE_OVERLAPS_10LPA,
    /** Active, non-dismissed, non-ineligible jobs with undisclosed compensation (manual review only). */
    UNDISCLOSED_REVIEW,
    /** Jobs explicitly shortlisted by the candidate. */
    SHORTLISTED,
    /** Dismissed, ineligible, below-minimum, or conflicting/unverified compensation jobs. */
    DISMISSED_OR_FILTERED,
    /** All evaluations owned by the current candidate. */
    ALL
}
