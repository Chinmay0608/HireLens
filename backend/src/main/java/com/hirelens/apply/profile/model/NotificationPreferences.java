package com.hirelens.apply.profile.model;

/**
 * Per-user in-app notification & digest preferences stored on {@link CandidateProfile}.
 */
public class NotificationPreferences {

    private boolean inAppDigestEnabled = true;
    private int minFitScoreForDigest = 70;
    private boolean includeUndisclosedInDigest = true;

    public NotificationPreferences() {
    }

    public NotificationPreferences(
            boolean inAppDigestEnabled,
            int minFitScoreForDigest,
            boolean includeUndisclosedInDigest) {
        this.inAppDigestEnabled = inAppDigestEnabled;
        this.minFitScoreForDigest = minFitScoreForDigest;
        this.includeUndisclosedInDigest = includeUndisclosedInDigest;
    }

    public boolean isInAppDigestEnabled() {
        return inAppDigestEnabled;
    }

    public void setInAppDigestEnabled(boolean inAppDigestEnabled) {
        this.inAppDigestEnabled = inAppDigestEnabled;
    }

    public int getMinFitScoreForDigest() {
        return minFitScoreForDigest;
    }

    public void setMinFitScoreForDigest(int minFitScoreForDigest) {
        this.minFitScoreForDigest = minFitScoreForDigest;
    }

    public boolean isIncludeUndisclosedInDigest() {
        return includeUndisclosedInDigest;
    }

    public void setIncludeUndisclosedInDigest(boolean includeUndisclosedInDigest) {
        this.includeUndisclosedInDigest = includeUndisclosedInDigest;
    }
}
