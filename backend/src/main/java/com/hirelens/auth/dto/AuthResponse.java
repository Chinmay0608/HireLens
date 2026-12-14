package com.hirelens.auth.dto;

import com.hirelens.auth.model.User;
import java.time.Instant;

public record AuthResponse(
        String accessToken,
        String tokenType,
        long expiresInSeconds,
        Instant expiresAt,
        UserProfileResponse user) {

    public record UserProfileResponse(
            String id,
            String email,
            String displayName,
            Instant createdAt) {

        public static UserProfileResponse from(User user) {
            return new UserProfileResponse(
                    user.getId(),
                    user.getEmail(),
                    user.getDisplayName(),
                    user.getCreatedAt());
        }
    }
}
