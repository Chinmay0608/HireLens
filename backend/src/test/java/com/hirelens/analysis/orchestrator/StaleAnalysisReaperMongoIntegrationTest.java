package com.hirelens.analysis.orchestrator;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.hirelens.analysis.event.AnalysisProgressBroker;
import com.hirelens.analysis.model.Analysis;
import com.hirelens.analysis.model.AnalysisProgressEvent;
import com.hirelens.analysis.model.AnalysisStatus;
import com.hirelens.analysis.repository.AnalysisRepository;
import com.hirelens.common.exception.ErrorCode;
import com.hirelens.common.exception.HireLensException;
import com.hirelens.config.OrchestrationProperties;
import com.hirelens.limits.config.LimitsProperties;
import com.hirelens.limits.service.UsageQuotaService;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;

@SpringBootTest
@ActiveProfiles("local")
@TestPropertySource(properties = {
    "hirelens.orchestration.stale-reaper.scheduling-enabled=false",
    "hirelens.orchestration.stale-reaper.stale-timeout-minutes=10"
})
@EnabledIfEnvironmentVariable(named = "MONGODB_URI", matches = ".+")
class StaleAnalysisReaperMongoIntegrationTest {

    @Autowired
    private MongoTemplate mongoTemplate;

    @Autowired
    private AnalysisRepository analysisRepository;

    @Autowired
    private AnalysisProgressBroker progressBroker;

    @Autowired
    private AnalysisProgressStore progressStore;

    @Test
    void recoversStalePendingAndProcessingAnalysesProtectsActivelyProgressingOnesAndFreesQuotaSlot() {
        String testOwner = "reaper-test-" + UUID.randomUUID().toString().substring(0, 8);
        Instant now = Instant.parse("2026-12-03T16:00:00Z");
        List<String> createdIds = new ArrayList<>();

        try {
            // 1. Stale PENDING analysis (lastProgressAt 15m ago) -> SHOULD BE RECOVERED
            Analysis stalePending = buildAnalysis(
                    testOwner, AnalysisStatus.PENDING, now.minusSeconds(900), now.minusSeconds(900), 1);
            createdIds.add(analysisRepository.save(stalePending).getId());

            // 2. Stale PROCESSING analysis (legacy document with null lastProgressAt, createdAt 20m ago) -> SHOULD BE RECOVERED
            Analysis staleLegacyProcessing = buildAnalysis(
                    testOwner, AnalysisStatus.PROCESSING, now.minusSeconds(1200), null, 3);
            createdIds.add(analysisRepository.save(staleLegacyProcessing).getId());

            // 3. Long-running HEALTHY PROCESSING analysis (createdAt 15m ago, but lastProgressAt 2m ago!) -> MUST STAY UNTOUCHED
            Analysis activelyProgressing = buildAnalysis(
                    testOwner, AnalysisStatus.PROCESSING, now.minusSeconds(900), now.minusSeconds(120), 6);
            createdIds.add(analysisRepository.save(activelyProgressing).getId());

            // 4. Fresh PENDING analysis (createdAt 1m ago) -> MUST STAY UNTOUCHED
            Analysis freshPending = buildAnalysis(
                    testOwner, AnalysisStatus.PENDING, now.minusSeconds(60), now.minusSeconds(60), 1);
            createdIds.add(analysisRepository.save(freshPending).getId());

            // 5. Already COMPLETED and already FAILED analyses (old) -> MUST STAY UNTOUCHED
            Analysis completedOld = buildAnalysis(
                    testOwner, AnalysisStatus.COMPLETED, now.minusSeconds(3600), now.minusSeconds(3500), 16);
            completedOld.setCompletedAt(now.minusSeconds(3500));
            createdIds.add(analysisRepository.save(completedOld).getId());

            Analysis failedOld = buildAnalysis(
                    testOwner, AnalysisStatus.FAILED, now.minusSeconds(3600), now.minusSeconds(3500), 5);
            failedOld.setCompletedAt(now.minusSeconds(3500));
            failedOld.setFailureReason("Original error");
            createdIds.add(analysisRepository.save(failedOld).getId());

            // Quota test: with maxConcurrentAnalysesPerUser = 4, currently 4 in-flight blocks new analysis
            LimitsProperties limits = new LimitsProperties();
            limits.setEnabled(true);
            limits.getQuota().setMaxConcurrentAnalysesPerUser(4);
            limits.getQuota().setMaxAnalysesPerDay(100);
            UsageQuotaService quotaService = new UsageQuotaService(
                    limits, null, analysisRepository, null, Clock.fixed(now, ZoneOffset.UTC));

            assertThatThrownBy(() -> quotaService.executeMultiAgentAnalysisCreation(
                            testOwner, new ObjectId().toHexString(), "new-jd-hash", () -> "ok"))
                    .isInstanceOf(HireLensException.class)
                    .satisfies(ex -> assertThat(((HireLensException) ex).getErrorCode())
                            .isEqualTo(ErrorCode.CONCURRENT_LIMIT_EXCEEDED));

            // Execute reaper with deterministic clock
            OrchestrationProperties orchProps = new OrchestrationProperties();
            orchProps.getStaleReaper().setEnabled(true);
            orchProps.getStaleReaper().setStaleTimeoutMinutes(10);
            StaleAnalysisReaper reaper = new StaleAnalysisReaper(
                    mongoTemplate, progressBroker, orchProps, true, Clock.fixed(now, ZoneOffset.UTC));

            int recovered = reaper.reapStaleAnalyses();
            assertThat(recovered).isEqualTo(2);

            // Verify stale PENDING recovered with terminal event & incremented sequence
            Analysis afterPending = analysisRepository.findById(stalePending.getId()).orElseThrow();
            assertThat(afterPending.getAnalysisStatus()).isEqualTo(AnalysisStatus.FAILED);
            assertThat(afterPending.getCompletedAt()).isEqualTo(now);
            assertThat(afterPending.getFailureReason()).isEqualTo(StaleAnalysisReaper.STALE_FAILURE_REASON);
            assertThat(afterPending.getLastEventSequence()).isEqualTo(2);
            assertThat(afterPending.getProgressEvents())
                    .last()
                    .satisfies(ev -> {
                        assertThat(ev.eventType()).isEqualTo("ANALYSIS_FAILED");
                        assertThat(ev.analysisStatus()).isEqualTo(AnalysisStatus.FAILED);
                        assertThat(ev.sequence()).isEqualTo(2);
                    });

            // Verify legacy stale PROCESSING recovered
            Analysis afterLegacy = analysisRepository.findById(staleLegacyProcessing.getId()).orElseThrow();
            assertThat(afterLegacy.getAnalysisStatus()).isEqualTo(AnalysisStatus.FAILED);
            assertThat(afterLegacy.getLastEventSequence()).isEqualTo(4);
            assertThat(afterLegacy.getCompletedAt()).isEqualTo(now);

            // Verify actively progressing long-running analysis & fresh analysis are untouched
            assertThat(analysisRepository.findById(activelyProgressing.getId()).orElseThrow().getAnalysisStatus())
                    .isEqualTo(AnalysisStatus.PROCESSING);
            assertThat(analysisRepository.findById(freshPending.getId()).orElseThrow().getAnalysisStatus())
                    .isEqualTo(AnalysisStatus.PENDING);

            // Verify COMPLETED and FAILED analyses remain untouched
            Analysis afterCompleted = analysisRepository.findById(completedOld.getId()).orElseThrow();
            assertThat(afterCompleted.getAnalysisStatus()).isEqualTo(AnalysisStatus.COMPLETED);
            assertThat(afterCompleted.getLastEventSequence()).isEqualTo(16);

            Analysis afterFailed = analysisRepository.findById(failedOld.getId()).orElseThrow();
            assertThat(afterFailed.getFailureReason()).isEqualTo("Original error");
            assertThat(afterFailed.getLastEventSequence()).isEqualTo(5);

            // Verify concurrent quota slot is now freed (only 2 in-flight < limit 4)
            assertThat(quotaService.executeMultiAgentAnalysisCreation(
                            testOwner, new ObjectId().toHexString(), "new-jd-hash", () -> "allowed"))
                    .isEqualTo("allowed");

            // Repeated reaper invocation is idempotent (recovers 0 and does not duplicate terminal events)
            assertThat(reaper.reapStaleAnalyses()).isEqualTo(0);
            assertThat(analysisRepository.findById(stalePending.getId()).orElseThrow().getLastEventSequence())
                    .isEqualTo(2);

            // H-4: Late orchestrator / agent progress writes MUST NOT resurrect a reaped FAILED analysis
            AnalysisProgressEvent lateAgentEvent = AnalysisProgressEvent.of(
                    staleLegacyProcessing.getId(), 5, "AGENT_COMPLETED", AnalysisStatus.PROCESSING,
                    com.hirelens.agent.core.AgentType.RECRUITER,
                    com.hirelens.analysis.model.AgentExecutionStatus.COMPLETED, 85, "Late recruiter");
            boolean agentWriteApplied = progressStore.recordAgentCompleted(
                    staleLegacyProcessing.getId(),
                    com.hirelens.analysis.model.AgentExecutionRecord.completed(
                            com.hirelens.agent.core.AgentType.RECRUITER,
                            false,
                            now.minusSeconds(10),
                            now,
                            100L,
                            85,
                            com.hirelens.agent.core.FitVerdict.STRONG_MATCH,
                            90,
                            null),
                    java.util.Map.of("score", 85),
                    null,
                    lateAgentEvent);
            assertThat(agentWriteApplied).isFalse();

            AnalysisProgressEvent lateFinalizeEvent = AnalysisProgressEvent.of(
                    staleLegacyProcessing.getId(), 6, "ANALYSIS_COMPLETED", AnalysisStatus.COMPLETED,
                    null, null, 85, "Late finalize");
            boolean finalizeApplied = progressStore.finalizeAnalysis(
                    staleLegacyProcessing.getId(),
                    AnalysisStatus.COMPLETED,
                    null,
                    now.plusSeconds(5),
                    null,
                    lateFinalizeEvent);
            assertThat(finalizeApplied).isFalse();

            Analysis stillFailed = analysisRepository.findById(staleLegacyProcessing.getId()).orElseThrow();
            assertThat(stillFailed.getAnalysisStatus()).isEqualTo(AnalysisStatus.FAILED);
            assertThat(stillFailed.getFailureReason()).isEqualTo(StaleAnalysisReaper.STALE_FAILURE_REASON);
            assertThat(stillFailed.getLastEventSequence()).isEqualTo(4);

            // H-4: Monotonic sequence & timestamp updates on an active analysis never regress
            AnalysisProgressEvent seq10 = new AnalysisProgressEvent(
                    activelyProgressing.getId() + ":10", 10, "AGENT_RUNNING", activelyProgressing.getId(),
                    AnalysisStatus.PROCESSING,
                    com.hirelens.agent.core.AgentType.CEO,
                    com.hirelens.analysis.model.AgentExecutionStatus.RUNNING, null, "Seq 10", now.plusSeconds(20));
            AnalysisProgressEvent seq7OutOfOrder = new AnalysisProgressEvent(
                    activelyProgressing.getId() + ":7", 7, "AGENT_RUNNING", activelyProgressing.getId(),
                    AnalysisStatus.PROCESSING,
                    com.hirelens.agent.core.AgentType.HR,
                    com.hirelens.analysis.model.AgentExecutionStatus.RUNNING, null, "Seq 7", now.plusSeconds(5));
            assertThat(progressStore.recordAgentRunning(
                    activelyProgressing.getId(),
                    com.hirelens.analysis.model.AgentExecutionRecord.running(com.hirelens.agent.core.AgentType.CEO, false, now),
                    seq10)).isTrue();
            assertThat(progressStore.recordAgentRunning(
                    activelyProgressing.getId(),
                    com.hirelens.analysis.model.AgentExecutionRecord.running(com.hirelens.agent.core.AgentType.HR, false, now),
                    seq7OutOfOrder)).isTrue();

            Analysis afterMonotonic = analysisRepository.findById(activelyProgressing.getId()).orElseThrow();
            assertThat(afterMonotonic.getLastEventSequence()).isEqualTo(10);
            assertThat(afterMonotonic.getLastProgressAt()).isEqualTo(now.plusSeconds(20));
        } finally {
            createdIds.forEach(analysisRepository::deleteById);
        }
    }

    private Analysis buildAnalysis(
            String ownerId,
            AnalysisStatus status,
            Instant createdAt,
            Instant lastProgressAt,
            int lastSeq) {
        Analysis a = new Analysis();
        a.setId(new ObjectId().toHexString());
        a.setOwnerId(ownerId);
        a.setResumeId(new ObjectId().toHexString());
        a.setJobTitle("Backend Engineer");
        a.setJobDescription("Test job description for stale reaper verification.");
        a.setJobDescriptionHash("hash-" + UUID.randomUUID());
        a.setAnalysisStatus(status);
        a.setCreatedAt(createdAt);
        a.setLastProgressAt(lastProgressAt);
        a.setLastEventSequence(lastSeq);
        a.setProgressEvents(new ArrayList<>(List.of(AnalysisProgressEvent.of(
                a.getId(), lastSeq, "ANALYSIS_STARTED", status, null, null, null, "Initial event"))));
        return a;
    }
}
