package com.hirelens.auth.model;

import java.time.Instant;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

/**
 * MongoDB TTL-backed revocation record keyed by JWT {@code jti}.
 * MongoDB automatically purges documents once {@code expiresAt} has elapsed.
 */
@Document(collection = "revoked_tokens")
public class RevokedToken {

    @Id
    private String jti;
    private String ownerId;
    private Instant revokedAt;
    private Instant expiresAt;

    public RevokedToken() {
    }

    public RevokedToken(String jti, String ownerId, Instant revokedAt, Instant expiresAt) {
        this.jti = jti;
        this.ownerId = ownerId;
        this.revokedAt = revokedAt;
        this.expiresAt = expiresAt;
    }

    public String getJti() {
        return jti;
    }

    public void setJti(String jti) {
        this.jti = jti;
    }

    public String getOwnerId() {
        return ownerId;
    }

    public void setOwnerId(String ownerId) {
        this.ownerId = ownerId;
    }

    public Instant getRevokedAt() {
        return revokedAt;
    }

    public void setRevokedAt(Instant revokedAt) {
        this.revokedAt = revokedAt;
    }

    public Instant getExpiresAt() {
        return expiresAt;
    }

    public void setExpiresAt(Instant expiresAt) {
        this.expiresAt = expiresAt;
    }
}
