package com.hirelens.analysis.orchestrator;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.hirelens.agent.core.AgentType;
import com.hirelens.agent.core.FitVerdict;
import com.hirelens.agent.core.ResumeEvidenceItem;
import com.hirelens.agent.reviewer.AtsGatekeeperAgent;
import com.hirelens.agent.reviewer.AtsGatekeeperReport;
import com.hirelens.agent.reviewer.AtsGatekeeperReport.AlignmentLevel;
import com.hirelens.agent.reviewer.AtsGatekeeperReport.ConfidenceLevel;
import com.hirelens.agent.reviewer.AtsGatekeeperReport.EducationAlignment;
import com.hirelens.agent.reviewer.AtsGatekeeperReport.ExperienceAlignment;
import com.hirelens.agent.reviewer.AtsGatekeeperReport.KeywordAnalysis;
import com.hirelens.agent.reviewer.AtsGatekeeperReport.MatchStatus;
import com.hirelens.agent.reviewer.AtsGatekeeperReport.OverallAssessment;
import com.hirelens.agent.reviewer.AtsGatekeeperReport.RequirementType;
import com.hirelens.agent.reviewer.AtsGatekeeperReport.ScreeningRisk;
import com.hirelens.agent.reviewer.AtsGatekeeperReport.SkillFinding;
import com.hirelens.agent.reviewer.CeoAgent;
import com.hirelens.agent.reviewer.CeoReport;
import com.hirelens.agent.reviewer.CompetitiveBenchmarkAgent;
import com.hirelens.agent.reviewer.CompetitiveBenchmarkReport;
import com.hirelens.agent.reviewer.HiringManagerAgent;
import com.hirelens.agent.reviewer.HiringManagerReport;
import com.hirelens.agent.reviewer.HrAgent;
import com.hirelens.agent.reviewer.HrReport;
import com.hirelens.agent.reviewer.RecruiterAgent;
import com.hirelens.agent.reviewer.RecruiterReport;
import com.hirelens.agent.reviewer.RecruiterReport.ScreeningSuitability;
import com.hirelens.agent.reviewer.TechnicalLeadAgent;
import com.hirelens.agent.reviewer.TechnicalLeadReport;
import com.hirelens.ai.AiException;
import com.hirelens.ai.AiException.AiFailureReason;
import com.hirelens.ai.AiExecutionMetadata;
import com.hirelens.ai.AiResponse;
import com.hirelens.analysis.event.AnalysisProgressBroker;
import com.hirelens.analysis.model.AgentExecutionRecord;
import com.hirelens.analysis.model.AgentExecutionStatus;
import com.hirelens.analysis.model.AnalysisStatus;
import com.hirelens.analysis.model.FinalHiringReport;
import com.hirelens.analysis.orchestrator.MultiAgentOrchestrator.OrchestrationContext;
import com.hirelens.analysis.scoring.AnalysisAggregationService;
import com.hirelens.analysis.scoring.AtsOutcomeNormalizer;
import com.hirelens.config.OrchestrationProperties;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class MultiAgentOrchestratorTest {

    private AtsGatekeeperAgent atsAgent;
    private RecruiterAgent recruiterAgent;
    private HiringManagerAgent hmAgent;
    private TechnicalLeadAgent tlAgent;
    private CompetitiveBenchmarkAgent cbAgent;
    private CeoAgent ceoAgent;
    private HrAgent hrAgent;
    private AnalysisProgressStore progressStore;
    private AnalysisProgressBroker progressBroker;
    private OrchestrationProperties properties;
    private ExecutorService executor;
    private MultiAgentOrchestrator orchestrator;

    @BeforeEach
    void setUp() {
        atsAgent = mock(AtsGatekeeperAgent.class);
        recruiterAgent = mock(RecruiterAgent.class);
        hmAgent = mock(HiringManagerAgent.class);
        tlAgent = mock(TechnicalLeadAgent.class);
        cbAgent = mock(CompetitiveBenchmarkAgent.class);
        ceoAgent = mock(CeoAgent.class);
        hrAgent = mock(HrAgent.class);
        progressStore = mock(AnalysisProgressStore.class);
        when(progressStore.markProcessing(any(), any())).thenReturn(true);
        when(progressStore.recordAgentRunning(any(), any(), any())).thenReturn(true);
        when(progressStore.recordAgentCompleted(any(), any(), any(), any(), any())).thenReturn(true);
        when(progressStore.recordAgentFailed(any(), any(), any())).thenReturn(true);
        when(progressStore.finalizeAnalysis(any(), any(), any(), any(), any(), any())).thenReturn(true);
        progressBroker = new AnalysisProgressBroker();
        properties = new OrchestrationProperties();
        properties.setMaxConcurrentAgents(4);
        properties.setAgentTimeoutSeconds(5);
        executor = Executors.newVirtualThreadPerTaskExecutor();

        orchestrator = new MultiAgentOrchestrator(
                atsAgent, recruiterAgent, hmAgent, tlAgent, cbAgent, ceoAgent, hrAgent,
                new AtsOutcomeNormalizer(properties),
                new AnalysisAggregationService(properties),
                progressStore,
                progressBroker,
                properties,
                executor);

        stubAllAgentsSuccess();
    }

    @AfterEach
    void tearDown() {
        executor.close();
    }

    @Test
    void executesAllSevenAgentsInParallelWithAtsGatekeeperExactlyOnce() {
        FinalHiringReport report = orchestrator.executeBlocking(sampleContext("analysis-1"));

        assertThat(report.quorumMet()).isTrue();
        assertThat(report.provisional()).isFalse();
        assertThat(report.succeededAgentCount()).isEqualTo(7);
        assertThat(report.weightedScore()).isBetween(75, 95);

        verify(atsAgent, times(1)).evaluate(any());
        verify(recruiterAgent, times(1)).evaluate(any());
        verify(hmAgent, times(1)).evaluate(any());
        verify(tlAgent, times(1)).evaluate(any());
        verify(cbAgent, times(1)).evaluate(any());
        verify(ceoAgent, times(1)).evaluate(any());
        verify(hrAgent, times(1)).evaluate(any());

        verify(progressStore).finalizeAnalysis(
                eq("analysis-1"), eq(AnalysisStatus.COMPLETED), any(), any(), any(), any());
    }

    @Test
    void marksProvisionalWhenCriticalAgentTimesOut() {
        properties.setAgentTimeoutSeconds(1);
        when(tlAgent.evaluate(any())).thenAnswer(inv -> {
            Thread.sleep(2500);
            return new AiResponse<>(sampleTlReport(), sampleMeta());
        });

        FinalHiringReport report = orchestrator.executeBlocking(sampleContext("analysis-timeout"));

        assertThat(report.quorumMet()).isTrue();
        assertThat(report.provisional()).isTrue();
        assertThat(report.missingCriticalAgents()).containsExactly(AgentType.TECHNICAL_LEAD);

        ArgumentCaptor<AgentExecutionRecord> failedCaptor = ArgumentCaptor.forClass(AgentExecutionRecord.class);
        verify(progressStore).recordAgentFailed(eq("analysis-timeout"), failedCaptor.capture(), any());
        assertThat(failedCaptor.getValue().agentType()).isEqualTo(AgentType.TECHNICAL_LEAD);
        assertThat(failedCaptor.getValue().status()).isEqualTo(AgentExecutionStatus.FAILED);
        assertThat(failedCaptor.getValue().errorCode()).isEqualTo("AI_TIMEOUT");
        assertThat(failedCaptor.getValue().score()).isNull();

        verify(progressStore).finalizeAnalysis(
                eq("analysis-timeout"), eq(AnalysisStatus.PROVISIONAL), any(), any(), any(), any());
    }

    @Test
    void completesNonProvisionalWhenOneNonCriticalAgentReturnsMalformedOutput() {
        when(ceoAgent.evaluate(any()))
                .thenThrow(new AiException(AiFailureReason.MALFORMED_OUTPUT, "Invalid CEO JSON", false));

        FinalHiringReport report = orchestrator.executeBlocking(sampleContext("analysis-partial"));

        assertThat(report.quorumMet()).isTrue();
        assertThat(report.provisional()).isFalse();
        assertThat(report.succeededAgentCount()).isEqualTo(6);
        assertThat(report.missingAgents()).containsExactly(AgentType.CEO);

        verify(progressStore).finalizeAnalysis(
                eq("analysis-partial"), eq(AnalysisStatus.COMPLETED), any(), any(), any(), any());
    }

    @Test
    void marksAnalysisFailedWhenQuorumNotMet() {
        when(ceoAgent.evaluate(any())).thenThrow(new AiException(AiFailureReason.RATE_LIMITED, "429", true));
        when(hrAgent.evaluate(any())).thenThrow(new AiException(AiFailureReason.PROVIDER_ERROR, "503", true));
        when(cbAgent.evaluate(any())).thenThrow(new AiException(AiFailureReason.MALFORMED_OUTPUT, "bad", false));

        FinalHiringReport report = orchestrator.executeBlocking(sampleContext("analysis-failed-quorum"));

        assertThat(report.quorumMet()).isFalse();
        assertThat(report.weightedScore()).isNull();
        assertThat(report.succeededAgentCount()).isEqualTo(4);

        verify(progressStore).finalizeAnalysis(
                eq("analysis-failed-quorum"), eq(AnalysisStatus.FAILED), any(), any(), any(), any());
    }

    private OrchestrationContext sampleContext(String id) {
        return new OrchestrationContext(
                id, "local-default-user", "corr-1",
                "Alex Mercer\nDesigned REST APIs using Java 21, Spring Boot, and MongoDB.",
                null, "Java Backend Engineer",
                "Build scalable Java 21 Spring Boot services with MongoDB and strong testing.",
                "SENIOR", 1);
    }

    @Test
    void doesNotPublishTerminalSseEventWhenFinalizeTransitionIsRejectedByStatusGuard() {
        AnalysisProgressBroker spyBroker = mock(AnalysisProgressBroker.class);
        when(progressStore.finalizeAnalysis(any(), any(), any(), any(), any(), any())).thenReturn(false);

        MultiAgentOrchestrator guardedOrchestrator = new MultiAgentOrchestrator(
                atsAgent, recruiterAgent, hmAgent, tlAgent, cbAgent, ceoAgent, hrAgent,
                new AtsOutcomeNormalizer(properties),
                new AnalysisAggregationService(properties),
                progressStore,
                spyBroker,
                properties,
                executor);

        guardedOrchestrator.executeBlocking(sampleContext("analysis-reaped"));

        ArgumentCaptor<com.hirelens.analysis.model.AnalysisProgressEvent> eventCaptor =
                ArgumentCaptor.forClass(com.hirelens.analysis.model.AnalysisProgressEvent.class);
        verify(spyBroker, org.mockito.Mockito.atLeastOnce()).publish(eventCaptor.capture());
        assertThat(eventCaptor.getAllValues())
                .noneMatch(e -> e.analysisStatus() != null && e.analysisStatus().isTerminal());
    }

    @Test
    void cancelsTimedOutVirtualThreadAndEnforcesBulkheadPermitBeforeAgentStarted() throws Exception {
        OrchestrationProperties tightProps = new OrchestrationProperties();
        tightProps.setMaxConcurrentAgents(2);
        tightProps.setAgentTimeoutSeconds(1);

        java.util.concurrent.atomic.AtomicInteger concurrentActive = new java.util.concurrent.atomic.AtomicInteger(0);
        java.util.concurrent.atomic.AtomicInteger maxObservedConcurrent = new java.util.concurrent.atomic.AtomicInteger(0);
        java.util.concurrent.CountDownLatch ceoInterrupted = new java.util.concurrent.CountDownLatch(1);

        when(ceoAgent.evaluate(any())).thenAnswer(inv -> {
            int active = concurrentActive.incrementAndGet();
            maxObservedConcurrent.accumulateAndGet(active, Math::max);
            try {
                Thread.sleep(10_000);
                return null;
            } catch (InterruptedException ex) {
                ceoInterrupted.countDown();
                Thread.currentThread().interrupt();
                throw new RuntimeException(ex);
            } finally {
                concurrentActive.decrementAndGet();
            }
        });

        when(hrAgent.evaluate(any())).thenAnswer(inv -> {
            int active = concurrentActive.incrementAndGet();
            maxObservedConcurrent.accumulateAndGet(active, Math::max);
            try {
                Thread.sleep(50);
                return new AiResponse<>(new HrReport(
                        85, FitVerdict.STRONG_MATCH, "Professional", "Clear", "Consistent", "Suitable",
                        List.of(), List.of("Clear communication"), List.of(),
                        List.of(new ResumeEvidenceItem("Java 21", "Designed REST APIs using Java 21, Spring Boot, and MongoDB", "EXPERIENCE")),
                        List.of(), List.of(), 84, "Good"), sampleMeta());
            } finally {
                concurrentActive.decrementAndGet();
            }
        });

        MultiAgentOrchestrator boundedOrchestrator = new MultiAgentOrchestrator(
                atsAgent, recruiterAgent, hmAgent, tlAgent, cbAgent, ceoAgent, hrAgent,
                new AtsOutcomeNormalizer(tightProps),
                new AnalysisAggregationService(tightProps),
                progressStore,
                progressBroker,
                tightProps,
                executor);

        FinalHiringReport report = boundedOrchestrator.executeBlocking(sampleContext("analysis-timeout-cancel"));

        // Quorum still met (6/7 succeeded) while CEO timed out and was interrupted cleanly
        assertThat(report.quorumMet()).isTrue();
        assertThat(report.succeededAgentCount()).isEqualTo(6);
        assertThat(ceoInterrupted.await(3, java.util.concurrent.TimeUnit.SECONDS)).isTrue();
        assertThat(maxObservedConcurrent.get()).isLessThanOrEqualTo(2);
    }

    private void stubAllAgentsSuccess() {
        AiExecutionMetadata meta = sampleMeta();
        ResumeEvidenceItem ev = new ResumeEvidenceItem(
                "Java 21", "Designed REST APIs using Java 21, Spring Boot, and MongoDB", "EXPERIENCE");

        when(atsAgent.evaluate(any())).thenReturn(new AiResponse<>(new AtsGatekeeperReport(
                new OverallAssessment(85, AtsGatekeeperReport.FitVerdict.STRONG_FIT, ScreeningRisk.LOW, "Good ATS"),
                List.of(new SkillFinding("Java 21", RequirementType.REQUIRED, MatchStatus.MATCHED,
                        ev.resumeExcerpt(), "Found", ConfidenceLevel.HIGH)),
                List.of(), List.of(),
                new ExperienceAlignment(AlignmentLevel.STRONG, "Good", "Good", List.of(), List.of(), List.of()),
                new EducationAlignment(AlignmentLevel.STRONG, "CS", "CS", "Match", ""),
                new KeywordAnalysis(85, List.of("Java 21"), List.of(), "Good"),
                List.of("Strong Java"), List.of(), List.of("Keep metrics"), List.of()), meta));

        when(recruiterAgent.evaluate(any())).thenReturn(new AiResponse<>(new RecruiterReport(
                84, FitVerdict.STRONG_MATCH, 86, ScreeningSuitability.ADVANCE,
                "Readable", "Aligned", "Relevant", "Strong",
                List.of("Scannable"), List.of(), List.of(ev), List.of(), List.of(), 85, "Good"), meta));

        when(hmAgent.evaluate(any())).thenReturn(new AiResponse<>(new HiringManagerReport(
                86, FitVerdict.STRONG_MATCH, "Fits duties", "High ownership", "Delivered", "Impact",
                List.of("Scale"), List.of("Ownership"), List.of(), List.of(ev), List.of(), List.of(), 86, "Good"), meta));

        when(tlAgent.evaluate(any())).thenReturn(new AiResponse<>(sampleTlReport(), meta));

        when(cbAgent.evaluate(any())).thenReturn(new AiResponse<>(new CompetitiveBenchmarkReport(
                80, FitVerdict.STRONG_MATCH, List.of("Java 21"), "Strong standing",
                List.of("Java 21"), List.of(), List.of("Assumption: JD expectations"), "Disclaimer",
                List.of("Competitive"), List.of(), List.of(ev), List.of(), List.of(), 80, "Good"), meta));

        when(ceoAgent.evaluate(any())).thenReturn(new AiResponse<>(new CeoReport(
                82, FitVerdict.STRONG_MATCH, "Strategic", "Impact", "Ownership", "Aligned",
                List.of("Ownership"), List.of("Impact"), List.of(), List.of(ev), List.of(), List.of(), 81, "Good"), meta));

        when(hrAgent.evaluate(any())).thenReturn(new AiResponse<>(new HrReport(
                85, FitVerdict.STRONG_MATCH, "Professional", "Clear", "Consistent", "Suitable",
                List.of(), List.of("Clear communication"), List.of(), List.of(ev), List.of(), List.of(), 84, "Good"), meta));
    }

    private TechnicalLeadReport sampleTlReport() {
        ResumeEvidenceItem ev = new ResumeEvidenceItem(
                "Java 21", "Designed REST APIs using Java 21, Spring Boot, and MongoDB", "EXPERIENCE");
        return new TechnicalLeadReport(
                88, FitVerdict.STRONG_MATCH, 87, "Solid architecture", "Strong tests",
                List.of(), List.of(), List.of("Solid architecture"), List.of(), List.of(ev),
                List.of(), List.of(), 88, "Strong technical depth");
    }

    private AiExecutionMetadata sampleMeta() {
        return new AiExecutionMetadata("google-gemini", "gemini-3.1-flash-lite", "v1", 250L, 300, 150, 450, 1, "SUCCESS");
    }
}
