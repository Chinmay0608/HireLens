package com.hirelens.auth.model;

import java.time.Instant;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.index.CompoundIndexes;
import org.springframework.data.mongodb.core.mapping.Document;

/**
 * Persisted metadata for a short-lived, revocable HireLens Apply browser extension JWT session.
 * Never stores the raw signed JWT token string.
 */
@Document(collection = "extension_sessions")
@CompoundIndexes({
    @CompoundIndex(name = "idx_extension_sessions_owner_issued", def = "{'ownerId': 1, 'issuedAt': -1}"),
    @CompoundIndex(name = "idx_extension_sessions_expires_at", def = "{'expiresAt': 1}")
})
public class ExtensionSession {

    @Id
    private String jti;

    private String ownerId;
    private String label;
    private Instant issuedAt;
    private Instant expiresAt;
    private boolean revoked;
    private Instant revokedAt;

    public ExtensionSession() {
    }

    public ExtensionSession(
            String jti, String ownerId, String label, Instant issuedAt, Instant expiresAt) {
        this.jti = jti;
        this.ownerId = ownerId;
        this.label = label;
        this.issuedAt = issuedAt;
        this.expiresAt = expiresAt;
        this.revoked = false;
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

    public String getLabel() {
        return label;
    }

    public void setLabel(String label) {
        this.label = label;
    }

    public Instant getIssuedAt() {
        return issuedAt;
    }

    public void setIssuedAt(Instant issuedAt) {
        this.issuedAt = issuedAt;
    }

    public Instant getExpiresAt() {
        return expiresAt;
    }

    public void setExpiresAt(Instant expiresAt) {
        this.expiresAt = expiresAt;
    }

    public boolean isRevoked() {
        return revoked;
    }

    public void setRevoked(boolean revoked) {
        this.revoked = revoked;
    }

    public Instant getRevokedAt() {
        return revokedAt;
    }

    public void setRevokedAt(Instant revokedAt) {
        this.revokedAt = revokedAt;
    }
}
