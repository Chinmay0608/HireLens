package com.hirelens.analysis.orchestrator;

import com.hirelens.analysis.event.AnalysisProgressBroker;
import com.hirelens.analysis.model.Analysis;
import com.hirelens.analysis.model.AnalysisProgressEvent;
import com.hirelens.analysis.model.AnalysisStatus;
import com.hirelens.config.OrchestrationProperties;
import com.hirelens.limits.service.UsageQuotaService;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * Recovers abandoned PENDING and PROCESSING analyses after inactivity exceeds the configured
 * stale timeout (using {@code lastProgressAt} when present and falling back to {@code createdAt}
 * for legacy documents). Atomically transitions stale analyses to FAILED, persists a terminal
 * progress event, notifies SSE subscribers, and frees the user's concurrent analysis quota slot.
 */
@Component
public class StaleAnalysisReaper {

    private static final Logger log = LoggerFactory.getLogger(StaleAnalysisReaper.class);
    private static final int BATCH_LIMIT = 100;
    public static final String STALE_FAILURE_REASON =
            "Analysis stalled or was interrupted by a server restart after exceeding the inactivity timeout. Please start a new analysis.";

    private final MongoTemplate mongoTemplate;
    private final AnalysisProgressBroker progressBroker;
    private final OrchestrationProperties properties;
    private final UsageQuotaService usageQuotaService;
    private final boolean mongoUriConfigured;
    private final Clock clock;

    @Autowired
    public StaleAnalysisReaper(
            MongoTemplate mongoTemplate,
            AnalysisProgressBroker progressBroker,
            OrchestrationProperties properties,
            UsageQuotaService usageQuotaService,
            @Value("${hirelens.mongo.uri-configured:}") String mongoUri) {
        this(
                mongoTemplate,
                progressBroker,
                properties,
                usageQuotaService,
                StringUtils.hasText(mongoUri),
                Clock.systemUTC());
    }

    public StaleAnalysisReaper(
            MongoTemplate mongoTemplate,
            AnalysisProgressBroker progressBroker,
            OrchestrationProperties properties,
            boolean mongoUriConfigured,
            Clock clock) {
        this(
                mongoTemplate,
                progressBroker,
                properties,
                null,
                mongoUriConfigured,
                clock);
    }

    public StaleAnalysisReaper(
            MongoTemplate mongoTemplate,
            AnalysisProgressBroker progressBroker,
            OrchestrationProperties properties,
            UsageQuotaService usageQuotaService,
            boolean mongoUriConfigured,
            Clock clock) {
        this.mongoTemplate = mongoTemplate;
        this.progressBroker = progressBroker;
        this.properties = properties;
        this.usageQuotaService = usageQuotaService;
        this.mongoUriConfigured = mongoUriConfigured;
        this.clock = clock != null ? clock : Clock.systemUTC();
    }

    @EventListener(ApplicationReadyEvent.class)
    public void reapOnStartup() {
        if (!shouldRunBackgroundSweep()) {
            return;
        }
        try {
            int recovered = reapStaleAnalyses();
            if (recovered > 0) {
                log.warn("Recovered {} stale in-flight analysis(es) on startup.", recovered);
            }
        } catch (Exception ex) {
            log.warn("Startup stale-analysis recovery skipped due to database error: {}", ex.getMessage());
        }
    }

    @Scheduled(fixedDelayString = "${hirelens.orchestration.stale-reaper.interval-ms:60000}")
    public void reapScheduled() {
        if (!shouldRunBackgroundSweep()) {
            return;
        }
        try {
            int recovered = reapStaleAnalyses();
            if (recovered > 0) {
                log.warn("Recovered {} stale in-flight analysis(es) during scheduled sweep.", recovered);
            }
        } catch (Exception ex) {
            log.warn("Scheduled stale-analysis recovery failed: {}", ex.getMessage());
        }
    }

    public int reapStaleAnalyses() {
        if (!properties.getStaleReaper().isEnabled()) {
            return 0;
        }

        Instant now = clock.instant();
        int timeoutMinutes = Math.max(1, properties.getStaleReaper().getStaleTimeoutMinutes());
        Instant cutoff = now.minus(Duration.ofMinutes(timeoutMinutes));

        Query candidateQuery = Query.query(buildStaleCriteria(cutoff)).limit(BATCH_LIMIT);
        candidateQuery.fields()
                .include("_id")
                .include("lastEventSequence")
                .include("analysisStatus");

        List<Analysis> candidates = mongoTemplate.find(candidateQuery, Analysis.class);
        if (candidates.isEmpty()) {
            return 0;
        }

        int recoveredCount = 0;
        for (Analysis candidate : candidates) {
            int expectedSequence = candidate.getLastEventSequence();
            int nextSequence = expectedSequence + 1;

            AnalysisProgressEvent terminalEvent = new AnalysisProgressEvent(
                    candidate.getId() + ":" + nextSequence,
                    nextSequence,
                    "ANALYSIS_FAILED",
                    candidate.getId(),
                    AnalysisStatus.FAILED,
                    null,
                    null,
                    null,
                    STALE_FAILURE_REASON,
                    now);

            // Re-assert stale condition + lastEventSequence atomically so actively progressing
            // or already finalized analyses are never overwritten.
            Criteria atomicGuard = new Criteria().andOperator(
                    Criteria.where("_id").is(candidate.getId()),
                    Criteria.where("lastEventSequence").is(expectedSequence),
                    buildStaleCriteria(cutoff));

            Update update = new Update()
                    .set("analysisStatus", AnalysisStatus.FAILED)
                    .set("completedAt", now)
                    .set("lastProgressAt", now)
                    .set("failureReason", STALE_FAILURE_REASON)
                    .set("lastEventSequence", nextSequence)
                    .push("progressEvents", terminalEvent);

            Analysis updated = mongoTemplate.findAndModify(
                    Query.query(atomicGuard),
                    update,
                    FindAndModifyOptions.options().returnNew(true),
                    Analysis.class);

            if (updated != null) {
                recoveredCount++;
                if (usageQuotaService != null) {
                    usageQuotaService.releaseActiveMultiAgentExecution(updated.getOwnerId(), updated.getId());
                }
                if (progressBroker != null) {
                    progressBroker.publish(terminalEvent);
                }
                log.warn(
                        "Marked stale analysis FAILED analysisId={} previousStatus={} timeoutMinutes={}",
                        candidate.getId(),
                        candidate.getAnalysisStatus(),
                        timeoutMinutes);
            }
        }
        return recoveredCount;
    }

    private boolean shouldRunBackgroundSweep() {
        return mongoUriConfigured && properties.getStaleReaper().isEnabled();
    }

    private Criteria buildStaleCriteria(Instant cutoff) {
        Criteria inFlight = Criteria.where("analysisStatus").in(AnalysisStatus.PENDING, AnalysisStatus.PROCESSING);
        Criteria staleByProgress = Criteria.where("lastProgressAt").lt(cutoff);
        Criteria legacyNoProgressField = new Criteria().andOperator(
                new Criteria().orOperator(
                        Criteria.where("lastProgressAt").exists(false),
                        Criteria.where("lastProgressAt").is(null)),
                Criteria.where("createdAt").lt(cutoff));

        return new Criteria().andOperator(
                inFlight,
                new Criteria().orOperator(staleByProgress, legacyNoProgressField));
    }
}
