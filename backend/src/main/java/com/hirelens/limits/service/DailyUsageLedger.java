package com.hirelens.limits.service;

import com.hirelens.limits.model.DailyUsageCounter;
import java.time.Instant;
import java.time.LocalDate;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

/**
 * Durable per-user, per-UTC-day usage ledger backed by MongoDB atomic upserts when MongoDB is
 * configured (and an in-memory fallback for non-DB unit/MockMvc test runs). Counters are never
 * decremented or removed by resume/analysis/fixer deletion.
 */
@Service
public class DailyUsageLedger {

    private final MongoTemplate mongoTemplate;
    private final boolean mongoBacked;
    private final ConcurrentHashMap<String, AtomicLong> inMemoryAnalysisCounts = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, AtomicLong> inMemoryFixerCounts = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, AtomicLong> inMemoryApplyAiDraftCounts = new ConcurrentHashMap<>();

    @Autowired
    public DailyUsageLedger(
            MongoTemplate mongoTemplate,
            @Value("${hirelens.mongo.uri-configured:}") String mongoUri) {
        this(mongoTemplate, StringUtils.hasText(mongoUri));
    }

    public DailyUsageLedger(MongoTemplate mongoTemplate, boolean mongoBacked) {
        this.mongoTemplate = mongoTemplate;
        this.mongoBacked = mongoBacked && mongoTemplate != null;
    }

    public static DailyUsageLedger inMemoryOnly() {
        return new DailyUsageLedger(null, false);
    }

    public long getAnalysisCount(String ownerId, LocalDate utcDate) {
        String key = counterKey(ownerId, utcDate);
        if (!mongoBacked) {
            AtomicLong count = inMemoryAnalysisCounts.get(key);
            return count != null ? count.get() : 0L;
        }
        DailyUsageCounter counter = mongoTemplate.findById(key, DailyUsageCounter.class);
        return counter != null ? Math.max(0L, counter.getAnalysisCount()) : 0L;
    }

    public void incrementAnalysisCount(String ownerId, LocalDate utcDate, Instant now) {
        String key = counterKey(ownerId, utcDate);
        if (!mongoBacked) {
            inMemoryAnalysisCounts.computeIfAbsent(key, k -> new AtomicLong()).incrementAndGet();
            return;
        }
        Query query = Query.query(Criteria.where("_id").is(key));
        Update update = new Update()
                .setOnInsert("ownerId", ownerId)
                .setOnInsert("utcDate", utcDate.toString())
                .inc("analysisCount", 1L)
                .set("updatedAt", now != null ? now : Instant.now());
        mongoTemplate.upsert(query, update, DailyUsageCounter.class);
    }

    public long getFixerSessionCount(String ownerId, LocalDate utcDate) {
        String key = counterKey(ownerId, utcDate);
        if (!mongoBacked) {
            AtomicLong count = inMemoryFixerCounts.get(key);
            return count != null ? count.get() : 0L;
        }
        DailyUsageCounter counter = mongoTemplate.findById(key, DailyUsageCounter.class);
        return counter != null ? Math.max(0L, counter.getFixerSessionCount()) : 0L;
    }

    public void incrementFixerSessionCount(String ownerId, LocalDate utcDate, Instant now) {
        String key = counterKey(ownerId, utcDate);
        if (!mongoBacked) {
            inMemoryFixerCounts.computeIfAbsent(key, k -> new AtomicLong()).incrementAndGet();
            return;
        }
        Query query = Query.query(Criteria.where("_id").is(key));
        Update update = new Update()
                .setOnInsert("ownerId", ownerId)
                .setOnInsert("utcDate", utcDate.toString())
                .inc("fixerSessionCount", 1L)
                .set("updatedAt", now != null ? now : Instant.now());
        mongoTemplate.upsert(query, update, DailyUsageCounter.class);
    }

    public long getApplyAiDraftCount(String ownerId, LocalDate utcDate) {
        String key = counterKey(ownerId, utcDate);
        if (!mongoBacked) {
            AtomicLong count = inMemoryApplyAiDraftCounts.get(key);
            return count != null ? count.get() : 0L;
        }
        DailyUsageCounter counter = mongoTemplate.findById(key, DailyUsageCounter.class);
        return counter != null ? Math.max(0L, counter.getApplyAiDraftCount()) : 0L;
    }

    public void incrementApplyAiDraftCount(String ownerId, LocalDate utcDate, Instant now) {
        String key = counterKey(ownerId, utcDate);
        if (!mongoBacked) {
            inMemoryApplyAiDraftCounts.computeIfAbsent(key, k -> new AtomicLong()).incrementAndGet();
            return;
        }
        Query query = Query.query(Criteria.where("_id").is(key));
        Update update = new Update()
                .setOnInsert("ownerId", ownerId)
                .setOnInsert("utcDate", utcDate.toString())
                .inc("applyAiDraftCount", 1L)
                .set("updatedAt", now != null ? now : Instant.now());
        mongoTemplate.upsert(query, update, DailyUsageCounter.class);
    }

    public void clearInMemory() {
        inMemoryAnalysisCounts.clear();
        inMemoryFixerCounts.clear();
        inMemoryApplyAiDraftCounts.clear();
    }

    public static String counterKey(String ownerId, LocalDate utcDate) {
        return ownerId + ":" + utcDate;
    }
}
