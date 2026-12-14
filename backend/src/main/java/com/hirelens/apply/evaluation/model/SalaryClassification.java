package com.hirelens.apply.evaluation.model;

/**
 * Mandatory 5-state compensation classification for HireLens Apply.
 * Undisclosed compensation is never inferred as meeting the minimum and never auto-disqualified.
 */
public enum SalaryClassification {
    VERIFIED_AT_OR_ABOVE_MINIMUM,
    RANGE_OVERLAPS_MINIMUM,
    UNDISCLOSED,
    BELOW_MINIMUM,
    CONFLICTING_OR_UNVERIFIED
}
