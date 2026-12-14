package com.hirelens.apply.autopilot.model;

public enum AutopilotJobItemStatus {
    QUEUED,
    OPENING_BROWSER,
    AUTOFILLING,
    NEEDS_USER_INPUT,
    READY_FOR_USER_SUBMIT,
    SUBMITTED,
    SKIPPED_CAPTCHA_OR_AUTH,
    FAILED
}
