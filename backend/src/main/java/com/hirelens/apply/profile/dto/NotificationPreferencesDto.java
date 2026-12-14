package com.hirelens.apply.profile.dto;

import com.hirelens.apply.profile.model.NotificationPreferences;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

public record NotificationPreferencesDto(
        Boolean inAppDigestEnabled,

        @Min(value = 0, message = "minFitScoreForDigest must be >= 0")
        @Max(value = 100, message = "minFitScoreForDigest must be <= 100")
        Integer minFitScoreForDigest,

        Boolean includeUndisclosedInDigest) {

    public static NotificationPreferencesDto from(NotificationPreferences prefs) {
        NotificationPreferences effective = prefs == null ? new NotificationPreferences() : prefs;
        return new NotificationPreferencesDto(
                effective.isInAppDigestEnabled(),
                effective.getMinFitScoreForDigest(),
                effective.isIncludeUndisclosedInDigest());
    }
}
