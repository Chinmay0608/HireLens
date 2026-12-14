package com.hirelens.auth.dto;

import com.hirelens.auth.model.ExtensionSession;
import java.time.Instant;
import java.util.List;

public final class ExtensionTokenDtos {

    private ExtensionTokenDtos() {
    }

    public record MintExtensionTokenRequest(String label) {
    }

    public record MintExtensionTokenResponse(
            String token,
            String jti,
            String label,
            String audience,
            String scope,
            Instant issuedAt,
            Instant expiresAt,
            long expiresInSeconds) {
    }

    public record ExtensionSessionDto(
            String jti,
            String label,
            Instant issuedAt,
            Instant expiresAt,
            boolean revoked,
            Instant revokedAt,
            boolean active) {

        public static ExtensionSessionDto from(ExtensionSession session, Instant now) {
            boolean active = !session.isRevoked()
                    && session.getExpiresAt() != null
                    && session.getExpiresAt().isAfter(now);
            return new ExtensionSessionDto(
                    session.getJti(),
                    session.getLabel(),
                    session.getIssuedAt(),
                    session.getExpiresAt(),
                    session.isRevoked(),
                    session.getRevokedAt(),
                    active);
        }
    }

    public record ExtensionSessionListResponse(List<ExtensionSessionDto> items) {
    }
}
