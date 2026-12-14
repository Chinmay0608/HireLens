package com.hirelens.apply.profile.model;

/**
 * Controls per-application human confirmation requirements for reusable answer bank entries.
 * {@link #SENSITIVE} and {@link #LEGAL} answers always require explicit candidate confirmation
 * on each application draft and can never be auto-submitted without review.
 */
public enum SensitivityLevel {
    STANDARD(false),
    SENSITIVE(true),
    LEGAL(true);

    private final boolean mandatoryPerApplicationConfirmation;

    SensitivityLevel(boolean mandatoryPerApplicationConfirmation) {
        this.mandatoryPerApplicationConfirmation = mandatoryPerApplicationConfirmation;
    }

    public boolean isMandatoryPerApplicationConfirmation() {
        return mandatoryPerApplicationConfirmation;
    }
}
