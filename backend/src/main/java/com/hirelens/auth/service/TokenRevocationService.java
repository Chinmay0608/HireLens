package com.hirelens.auth.service;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.hirelens.auth.model.RevokedToken;
import java.time.Duration;
import java.time.Instant;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

/**
 * Server-side JWT revocation registry keyed by {@code jti}. Persists revoked tokens to the
 * MongoDB TTL-indexed {@code revoked_tokens} collection when MongoDB is configured, paired with
 * a bounded Caffeine cache for fast-path rejection and non-DB test support.
 */
@Service
public class TokenRevocationService {

    private static final long MAX_CACHED_REVOCATIONS = 20_000L;
    private static final Duration DEFAULT_TTL = Duration.ofHours(2);

    private final MongoTemplate mongoTemplate;
    private final boolean mongoBacked;
    private final Cache<String, Instant> revokedCache = Caffeine.newBuilder()
            .maximumSize(MAX_CACHED_REVOCATIONS)
            .expireAfterWrite(DEFAULT_TTL)
            .build();

    @Autowired
    public TokenRevocationService(
            MongoTemplate mongoTemplate,
            @Value("${hirelens.mongo.uri-configured:}") String mongoUri) {
        this(mongoTemplate, StringUtils.hasText(mongoUri));
    }

    public TokenRevocationService(MongoTemplate mongoTemplate, boolean mongoBacked) {
        this.mongoTemplate = mongoTemplate;
        this.mongoBacked = mongoBacked && mongoTemplate != null;
    }

    public static TokenRevocationService inMemoryOnly() {
        return new TokenRevocationService(null, false);
    }

    public void revoke(String jti, String ownerId, Instant expiresAt) {
        if (!StringUtils.hasText(jti)) {
            return;
        }
        String normalizedJti = jti.trim();
        Instant now = Instant.now();
        Instant effectiveExpiry = (expiresAt != null && expiresAt.isAfter(now))
                ? expiresAt
                : now.plus(DEFAULT_TTL);

        revokedCache.put(normalizedJti, effectiveExpiry);

        if (mongoBacked) {
            Query query = Query.query(Criteria.where("_id").is(normalizedJti));
            Update update = new Update()
                    .setOnInsert("ownerId", ownerId)
                    .setOnInsert("revokedAt", now)
                    .set("expiresAt", effectiveExpiry);
            mongoTemplate.upsert(query, update, RevokedToken.class);
        }
    }

    public boolean isRevoked(String jti) {
        if (!StringUtils.hasText(jti)) {
            return true;
        }
        String normalizedJti = jti.trim();
        Instant cachedExpiry = revokedCache.getIfPresent(normalizedJti);
        if (cachedExpiry != null) {
            if (cachedExpiry.isAfter(Instant.now())) {
                return true;
            }
            revokedCache.invalidate(normalizedJti);
        }

        if (!mongoBacked) {
            return false;
        }

        RevokedToken persisted = mongoTemplate.findById(normalizedJti, RevokedToken.class);
        if (persisted == null) {
            return false;
        }
        Instant expiry = persisted.getExpiresAt() != null
                ? persisted.getExpiresAt()
                : Instant.now().plus(DEFAULT_TTL);
        if (expiry.isAfter(Instant.now())) {
            revokedCache.put(normalizedJti, expiry);
            return true;
        }
        return false;
    }

    public void clearInMemory() {
        revokedCache.invalidateAll();
    }
}
