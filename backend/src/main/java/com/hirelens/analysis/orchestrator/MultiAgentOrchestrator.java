package com.hirelens.analysis.orchestrator;

import com.hirelens.agent.core.AgentType;
import com.hirelens.agent.reviewer.AtsGatekeeperAgent;
import com.hirelens.agent.reviewer.AtsGatekeeperInput;
import com.hirelens.agent.reviewer.AtsGatekeeperReport;
import com.hirelens.agent.reviewer.CeoAgent;
import com.hirelens.agent.reviewer.CeoInput;
import com.hirelens.agent.reviewer.CeoReport;
import com.hirelens.agent.reviewer.CompetitiveBenchmarkAgent;
import com.hirelens.agent.reviewer.CompetitiveBenchmarkInput;
import com.hirelens.agent.reviewer.CompetitiveBenchmarkReport;
import com.hirelens.agent.reviewer.HiringManagerAgent;
import com.hirelens.agent.reviewer.HiringManagerInput;
import com.hirelens.agent.reviewer.HiringManagerReport;
import com.hirelens.agent.reviewer.HrAgent;
import com.hirelens.agent.reviewer.HrInput;
import com.hirelens.agent.reviewer.HrReport;
import com.hirelens.agent.reviewer.RecruiterAgent;
import com.hirelens.agent.reviewer.RecruiterInput;
import com.hirelens.agent.reviewer.RecruiterReport;
import com.hirelens.agent.reviewer.TechnicalLeadAgent;
import com.hirelens.agent.reviewer.TechnicalLeadInput;
import com.hirelens.agent.reviewer.TechnicalLeadReport;
import com.hirelens.ai.AiException;
import com.hirelens.ai.AiExecutionMetadata;
import com.hirelens.ai.AiResponse;
import com.hirelens.analysis.event.AnalysisProgressBroker;
import com.hirelens.analysis.model.AgentExecutionRecord;
import com.hirelens.analysis.model.AgentExecutionStatus;
import com.hirelens.analysis.model.AnalysisProgressEvent;
import com.hirelens.analysis.model.AnalysisStatus;
import com.hirelens.analysis.model.FinalHiringReport;
import com.hirelens.analysis.scoring.AnalysisAggregationService;
import com.hirelens.analysis.scoring.AtsOutcomeNormalizer;
import com.hirelens.analysis.scoring.NormalizedAgentOutcome;
import com.hirelens.common.filter.CorrelationIdFilter;
import com.hirelens.config.OrchestrationProperties;
import com.hirelens.limits.service.UsageQuotaService;
import com.hirelens.resume.model.StructuralAtsReport;
import org.springframework.beans.factory.annotation.Autowired;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;

/**
 * Executes all seven independent reviewer agents concurrently on Java 21 Virtual Threads,
 * bounded by a concurrency semaphore and per-agent execution timeout.
 * Agents receive only immutable original inputs and never access another agent's conclusions.
 */
@Service
public class MultiAgentOrchestrator {

    private static final Logger log = LoggerFactory.getLogger(MultiAgentOrchestrator.class);

    private final AtsGatekeeperAgent atsGatekeeperAgent;
    private final RecruiterAgent recruiterAgent;
    private final HiringManagerAgent hiringManagerAgent;
    private final TechnicalLeadAgent technicalLeadAgent;
    private final CompetitiveBenchmarkAgent competitiveBenchmarkAgent;
    private final CeoAgent ceoAgent;
    private final HrAgent hrAgent;
    private final AtsOutcomeNormalizer atsNormalizer;
    private final AnalysisAggregationService aggregationService;
    private final AnalysisProgressStore progressStore;
    private final AnalysisProgressBroker progressBroker;
    private final OrchestrationProperties properties;
    private final ExecutorService virtualThreadExecutor;
    private final Semaphore concurrencyBulkhead;
    private final UsageQuotaService usageQuotaService;

    public MultiAgentOrchestrator(
            AtsGatekeeperAgent atsGatekeeperAgent,
            RecruiterAgent recruiterAgent,
            HiringManagerAgent hiringManagerAgent,
            TechnicalLeadAgent technicalLeadAgent,
            CompetitiveBenchmarkAgent competitiveBenchmarkAgent,
            CeoAgent ceoAgent,
            HrAgent hrAgent,
            AtsOutcomeNormalizer atsNormalizer,
            AnalysisAggregationService aggregationService,
            AnalysisProgressStore progressStore,
            AnalysisProgressBroker progressBroker,
            OrchestrationProperties properties,
            @Qualifier("virtualThreadExecutor") ExecutorService virtualThreadExecutor) {
        this(
                atsGatekeeperAgent,
                recruiterAgent,
                hiringManagerAgent,
                technicalLeadAgent,
                competitiveBenchmarkAgent,
                ceoAgent,
                hrAgent,
                atsNormalizer,
                aggregationService,
                progressStore,
                progressBroker,
                properties,
                virtualThreadExecutor,
                UsageQuotaService.unlimited());
    }

    @Autowired
    public MultiAgentOrchestrator(
            AtsGatekeeperAgent atsGatekeeperAgent,
            RecruiterAgent recruiterAgent,
            HiringManagerAgent hiringManagerAgent,
            TechnicalLeadAgent technicalLeadAgent,
            CompetitiveBenchmarkAgent competitiveBenchmarkAgent,
            CeoAgent ceoAgent,
            HrAgent hrAgent,
            AtsOutcomeNormalizer atsNormalizer,
            AnalysisAggregationService aggregationService,
            AnalysisProgressStore progressStore,
            AnalysisProgressBroker progressBroker,
            OrchestrationProperties properties,
            @Qualifier("virtualThreadExecutor") ExecutorService virtualThreadExecutor,
            UsageQuotaService usageQuotaService) {
        this.atsGatekeeperAgent = atsGatekeeperAgent;
        this.recruiterAgent = recruiterAgent;
        this.hiringManagerAgent = hiringManagerAgent;
        this.technicalLeadAgent = technicalLeadAgent;
        this.competitiveBenchmarkAgent = competitiveBenchmarkAgent;
        this.ceoAgent = ceoAgent;
        this.hrAgent = hrAgent;
        this.atsNormalizer = atsNormalizer;
        this.aggregationService = aggregationService;
        this.progressStore = progressStore;
        this.progressBroker = progressBroker;
        this.properties = properties;
        this.virtualThreadExecutor = virtualThreadExecutor;
        this.concurrencyBulkhead = new Semaphore(Math.max(1, properties.getMaxConcurrentAgents()));
        this.usageQuotaService = usageQuotaService != null ? usageQuotaService : UsageQuotaService.unlimited();
    }

    public void launchAsync(OrchestrationContext context) {
        virtualThreadExecutor.submit(() -> {
            try {
                executeBlocking(context);
            } catch (Throwable ex) {
                withCorrelationMdc(context.correlationId(), () -> log.error(
                        "Unexpected top-level failure during multi-agent orchestration analysisId={}",
                        context.analysisId(),
                        ex));
            }
        });
    }

    public FinalHiringReport executeBlocking(OrchestrationContext context) {
        AtomicInteger sequence = new AtomicInteger(context.initialSequence());
        Map<AgentType, NormalizedAgentOutcome> succeededOutcomes = new ConcurrentHashMap<>();

        try {
            withCorrelationMdc(context.correlationId(), () -> {
                AnalysisProgressEvent startedEvent = AnalysisProgressEvent.of(
                        context.analysisId(),
                        sequence.incrementAndGet(),
                        "ANALYSIS_STARTED",
                        AnalysisStatus.PROCESSING,
                        null,
                        null,
                        null,
                        "Started parallel execution of 7 independent reviewing agents.");
                if (progressStore.markProcessing(context.analysisId(), startedEvent)) {
                    progressBroker.publish(startedEvent);
                }

                log.info(
                        "Multi-agent analysis started analysisId={} agents=7 maxConcurrent={}",
                        context.analysisId(),
                        properties.getMaxConcurrentAgents());
            });

            List<CompletableFuture<Void>> futures = new ArrayList<>();
            for (AgentType agentType : AgentType.values()) {
                CompletableFuture<Void> future = CompletableFuture.runAsync(
                        () -> runSingleAgentSafely(context, agentType, sequence, succeededOutcomes),
                        virtualThreadExecutor);
                futures.add(future);
            }

            CompletableFuture.allOf(futures.toArray(CompletableFuture[]::new)).join();

            return finalizeRun(context, sequence, succeededOutcomes);
        } finally {
            usageQuotaService.releaseActiveMultiAgentExecution(context.ownerId(), context.analysisId());
        }
    }

    private void runSingleAgentSafely(
            OrchestrationContext context,
            AgentType agentType,
            AtomicInteger sequence,
            Map<AgentType, NormalizedAgentOutcome> succeededOutcomes) {
        boolean critical = properties.isCritical(agentType);
        Instant startedAt = Instant.now();
        boolean permitTransferredToWorker = false;
        boolean acquired = false;

        try {
            concurrencyBulkhead.acquire();
            acquired = true;
            startedAt = Instant.now();
            final Instant actualStartedAt = startedAt;

            withCorrelationMdc(context.correlationId(), () -> {
                AgentExecutionRecord runningRecord = AgentExecutionRecord.running(agentType, critical, actualStartedAt);
                AnalysisProgressEvent runningEvent = AnalysisProgressEvent.of(
                        context.analysisId(),
                        sequence.incrementAndGet(),
                        "AGENT_STARTED",
                        AnalysisStatus.PROCESSING,
                        agentType,
                        AgentExecutionStatus.RUNNING,
                        null,
                        agentType.name() + " started evaluation.");
                if (progressStore.recordAgentRunning(context.analysisId(), runningRecord, runningEvent)) {
                    progressBroker.publish(runningEvent);
                }
            });

            // Release the semaphore permit ONLY inside the worker's finally block so a timed-out
            // virtual thread never frees its bulkhead permit while still consuming resources.
            java.util.concurrent.Future<AgentInvocationOutput> workerFuture = virtualThreadExecutor.submit(() -> {
                String prevResumeMdc = MDC.get("resumeId");
                if (context.resumeId() != null) {
                    MDC.put("resumeId", context.resumeId());
                }
                try {
                    return invokeIsolatedAgent(context, agentType);
                } finally {
                    if (prevResumeMdc != null) {
                        MDC.put("resumeId", prevResumeMdc);
                    } else {
                        MDC.remove("resumeId");
                    }
                    concurrencyBulkhead.release();
                }
            });
            permitTransferredToWorker = true;

            AgentInvocationOutput output;
            try {
                output = workerFuture.get(properties.getAgentTimeoutSeconds(), TimeUnit.SECONDS);
            } catch (TimeoutException timeoutEx) {
                workerFuture.cancel(true);
                throw timeoutEx;
            } catch (InterruptedException interruptedEx) {
                workerFuture.cancel(true);
                throw interruptedEx;
            }

            Instant completedAt = Instant.now();
            long durationMs = Math.max(0L, completedAt.toEpochMilli() - startedAt.toEpochMilli());
            NormalizedAgentOutcome normalized = output.normalized();

            succeededOutcomes.put(agentType, normalized);

            AgentExecutionRecord completedRecord = AgentExecutionRecord.completed(
                    agentType,
                    critical,
                    startedAt,
                    completedAt,
                    durationMs,
                    normalized.score(),
                    normalized.verdict(),
                    normalized.confidenceScore(),
                    output.metadata());

            withCorrelationMdc(context.correlationId(), () -> {
                AnalysisProgressEvent completedEvent = AnalysisProgressEvent.of(
                        context.analysisId(),
                        sequence.incrementAndGet(),
                        "AGENT_COMPLETED",
                        AnalysisStatus.PROCESSING,
                        agentType,
                        AgentExecutionStatus.COMPLETED,
                        normalized.score(),
                        agentType.name() + " completed with score " + normalized.score() + "/100.");
                boolean recorded = progressStore.recordAgentCompleted(
                        context.analysisId(),
                        completedRecord,
                        output.typedReport(),
                        output.atsReportIfApplicable(),
                        completedEvent);
                if (recorded) {
                    progressBroker.publish(completedEvent);
                }

                log.info(
                        "Agent completed analysisId={} agent={} score={} durationMs={}",
                        context.analysisId(),
                        agentType,
                        normalized.score(),
                        durationMs);
            });
        } catch (Throwable ex) {
            Throwable unwrapped = unwrapCompletionException(ex);
            Instant completedAt = Instant.now();
            long durationMs = Math.max(0L, completedAt.toEpochMilli() - startedAt.toEpochMilli());

            String errorCode = resolveErrorCode(unwrapped);
            String safeMessage = resolveSafeErrorMessage(unwrapped, agentType);

            AgentExecutionRecord failedRecord = AgentExecutionRecord.failed(
                    agentType,
                    critical,
                    startedAt,
                    completedAt,
                    durationMs,
                    errorCode,
                    safeMessage);

            withCorrelationMdc(context.correlationId(), () -> {
                AnalysisProgressEvent failedEvent = AnalysisProgressEvent.of(
                        context.analysisId(),
                        sequence.incrementAndGet(),
                        "AGENT_FAILED",
                        AnalysisStatus.PROCESSING,
                        agentType,
                        AgentExecutionStatus.FAILED,
                        null,
                        agentType.name() + " failed (" + errorCode + ").");
                if (progressStore.recordAgentFailed(context.analysisId(), failedRecord, failedEvent)) {
                    progressBroker.publish(failedEvent);
                }

                log.warn(
                        "Agent failed analysisId={} agent={} critical={} errorCode={} durationMs={}",
                        context.analysisId(),
                        agentType,
                        critical,
                        errorCode,
                        durationMs);
            });
        } finally {
            if (acquired && !permitTransferredToWorker) {
                concurrencyBulkhead.release();
            }
        }
    }

    private AgentInvocationOutput invokeIsolatedAgent(OrchestrationContext ctx, AgentType agentType) {
        return switch (agentType) {
            case ATS_GATEKEEPER -> {
                AiResponse<AtsGatekeeperReport> res = atsGatekeeperAgent.evaluate(new AtsGatekeeperInput(
                        ctx.extractedResumeText(),
                        ctx.structuralAtsReport(),
                        ctx.jobTitle(),
                        ctx.jobDescription()));
                NormalizedAgentOutcome normalized =
                        atsNormalizer.normalize(res.data(), ctx.structuralAtsReport());
                yield new AgentInvocationOutput(normalized, res.data(), res.data(), res.metadata());
            }
            case RECRUITER -> {
                AiResponse<RecruiterReport> res = recruiterAgent.evaluate(new RecruiterInput(
                        ctx.extractedResumeText(),
                        ctx.structuralAtsReport(),
                        ctx.jobTitle(),
                        ctx.jobDescription(),
                        ctx.seniorityLevel()));
                RecruiterReport r = res.data();
                yield new AgentInvocationOutput(
                        NormalizedAgentOutcome.standard(
                                AgentType.RECRUITER, r.overallFitScore(), r.verdict(), r.confidenceScore(),
                                r.keyStrengths(), r.keyConcernsAndGaps(), r.actionableRecommendations(),
                                r.evaluationExplanation()),
                        r, null, res.metadata());
            }
            case HIRING_MANAGER -> {
                AiResponse<HiringManagerReport> res = hiringManagerAgent.evaluate(new HiringManagerInput(
                        ctx.extractedResumeText(),
                        ctx.structuralAtsReport(),
                        ctx.jobTitle(),
                        ctx.jobDescription(),
                        ctx.seniorityLevel()));
                HiringManagerReport r = res.data();
                yield new AgentInvocationOutput(
                        NormalizedAgentOutcome.standard(
                                AgentType.HIRING_MANAGER, r.overallFitScore(), r.verdict(), r.confidenceScore(),
                                r.keyStrengths(), r.keyConcernsAndGaps(), r.actionableRecommendations(),
                                r.evaluationExplanation()),
                        r, null, res.metadata());
            }
            case TECHNICAL_LEAD -> {
                AiResponse<TechnicalLeadReport> res = technicalLeadAgent.evaluate(new TechnicalLeadInput(
                        ctx.extractedResumeText(),
                        ctx.structuralAtsReport(),
                        ctx.jobTitle(),
                        ctx.jobDescription(),
                        ctx.seniorityLevel()));
                TechnicalLeadReport r = res.data();
                yield new AgentInvocationOutput(
                        NormalizedAgentOutcome.standard(
                                AgentType.TECHNICAL_LEAD, r.overallFitScore(), r.verdict(), r.confidenceScore(),
                                r.keyStrengths(), r.keyConcernsAndGaps(), r.actionableRecommendations(),
                                r.evaluationExplanation()),
                        r, null, res.metadata());
            }
            case COMPETITIVE_BENCHMARK -> {
                AiResponse<CompetitiveBenchmarkReport> res = competitiveBenchmarkAgent.evaluate(
                        new CompetitiveBenchmarkInput(
                                ctx.extractedResumeText(),
                                ctx.structuralAtsReport(),
                                ctx.jobTitle(),
                                ctx.jobDescription(),
                                ctx.seniorityLevel()));
                CompetitiveBenchmarkReport r = res.data();
                yield new AgentInvocationOutput(
                        NormalizedAgentOutcome.standard(
                                AgentType.COMPETITIVE_BENCHMARK, r.overallFitScore(), r.verdict(), r.confidenceScore(),
                                r.keyStrengths(), r.keyConcernsAndGaps(), r.actionableRecommendations(),
                                r.evaluationExplanation()),
                        r, null, res.metadata());
            }
            case CEO -> {
                AiResponse<CeoReport> res = ceoAgent.evaluate(new CeoInput(
                        ctx.extractedResumeText(),
                        ctx.structuralAtsReport(),
                        ctx.jobTitle(),
                        ctx.jobDescription(),
                        ctx.seniorityLevel()));
                CeoReport r = res.data();
                yield new AgentInvocationOutput(
                        NormalizedAgentOutcome.standard(
                                AgentType.CEO, r.overallFitScore(), r.verdict(), r.confidenceScore(),
                                r.keyStrengths(), r.keyConcernsAndGaps(), r.actionableRecommendations(),
                                r.evaluationExplanation()),
                        r, null, res.metadata());
            }
            case HR -> {
                AiResponse<HrReport> res = hrAgent.evaluate(new HrInput(
                        ctx.extractedResumeText(),
                        ctx.structuralAtsReport(),
                        ctx.jobTitle(),
                        ctx.jobDescription(),
                        ctx.seniorityLevel()));
                HrReport r = res.data();
                yield new AgentInvocationOutput(
                        NormalizedAgentOutcome.standard(
                                AgentType.HR, r.overallFitScore(), r.verdict(), r.confidenceScore(),
                                r.keyStrengths(), r.keyConcernsAndGaps(), r.actionableRecommendations(),
                                r.evaluationExplanation()),
                        r, null, res.metadata());
            }
        };
    }

    private FinalHiringReport finalizeRun(
            OrchestrationContext context,
            AtomicInteger sequence,
            Map<AgentType, NormalizedAgentOutcome> succeededOutcomes) {
        Map<AgentType, NormalizedAgentOutcome> ordered = new EnumMap<>(AgentType.class);
        ordered.putAll(succeededOutcomes);

        FinalHiringReport finalReport = aggregationService.aggregate(ordered);
        AnalysisStatus terminalStatus;
        String failureReason = null;

        if (!finalReport.quorumMet()) {
            terminalStatus = AnalysisStatus.FAILED;
            failureReason = finalReport.executiveSummary();
        } else if (finalReport.provisional()) {
            terminalStatus = AnalysisStatus.PROVISIONAL;
        } else {
            terminalStatus = AnalysisStatus.COMPLETED;
        }

        Instant completedAt = Instant.now();
        String terminalEventType = switch (terminalStatus) {
            case COMPLETED -> "ANALYSIS_COMPLETED";
            case PROVISIONAL -> "ANALYSIS_PROVISIONAL";
            default -> "ANALYSIS_FAILED";
        };

        AnalysisProgressEvent terminalEvent = AnalysisProgressEvent.of(
                context.analysisId(),
                sequence.incrementAndGet(),
                terminalEventType,
                terminalStatus,
                null,
                null,
                finalReport.weightedScore(),
                finalReport.executiveSummary());

        boolean transitioned = progressStore.finalizeAnalysis(
                context.analysisId(),
                terminalStatus,
                finalReport,
                completedAt,
                failureReason,
                terminalEvent);
        if (transitioned) {
            progressBroker.publish(terminalEvent);
            withCorrelationMdc(context.correlationId(), () -> log.info(
                    "Multi-agent analysis finalized analysisId={} status={} succeeded={}/7 weightedScore={} provisional={}",
                    context.analysisId(),
                    terminalStatus,
                    finalReport.succeededAgentCount(),
                    finalReport.weightedScore(),
                    finalReport.provisional()));
        } else {
            withCorrelationMdc(context.correlationId(), () -> log.warn(
                    "Skipped publishing terminal analysis event because analysis is no longer in-flight analysisId={} attemptedStatus={}",
                    context.analysisId(),
                    terminalStatus));
        }

        return finalReport;
    }

    private Throwable unwrapCompletionException(Throwable ex) {
        Throwable current = ex;
        while ((current instanceof CompletionException
                || current instanceof java.util.concurrent.ExecutionException)
                && current.getCause() != null) {
            current = current.getCause();
        }
        return current;
    }

    private String resolveErrorCode(Throwable ex) {
        if (ex instanceof TimeoutException) {
            return "AI_TIMEOUT";
        }
        if (ex instanceof AiException aiEx) {
            return aiEx.getFailureReason().name();
        }
        if (ex instanceof InterruptedException) {
            Thread.currentThread().interrupt();
            return "INTERRUPTED";
        }
        return "AGENT_EXECUTION_ERROR";
    }

    private String resolveSafeErrorMessage(Throwable ex, AgentType agentType) {
        if (ex instanceof TimeoutException) {
            return agentType.name() + " exceeded the " + properties.getAgentTimeoutSeconds()
                    + "s execution timeout.";
        }
        if (ex instanceof AiException aiEx) {
            return aiEx.getMessage();
        }
        return agentType.name() + " failed unexpectedly during evaluation.";
    }

    private void withCorrelationMdc(String correlationId, Runnable action) {
        String previous = MDC.get(CorrelationIdFilter.CORRELATION_ID_MDC_KEY);
        if (correlationId != null) {
            MDC.put(CorrelationIdFilter.CORRELATION_ID_MDC_KEY, correlationId);
        }
        try {
            action.run();
        } finally {
            if (previous != null) {
                MDC.put(CorrelationIdFilter.CORRELATION_ID_MDC_KEY, previous);
            } else {
                MDC.remove(CorrelationIdFilter.CORRELATION_ID_MDC_KEY);
            }
        }
    }

    public record OrchestrationContext(
            String analysisId,
            String ownerId,
            String resumeId,
            String correlationId,
            String extractedResumeText,
            StructuralAtsReport structuralAtsReport,
            String jobTitle,
            String jobDescription,
            String seniorityLevel,
            int initialSequence) {

        public OrchestrationContext(
                String analysisId,
                String ownerId,
                String correlationId,
                String extractedResumeText,
                StructuralAtsReport structuralAtsReport,
                String jobTitle,
                String jobDescription,
                String seniorityLevel,
                int initialSequence) {
            this(
                    analysisId,
                    ownerId,
                    null,
                    correlationId,
                    extractedResumeText,
                    structuralAtsReport,
                    jobTitle,
                    jobDescription,
                    seniorityLevel,
                    initialSequence);
        }
    }

    private record AgentInvocationOutput(
            NormalizedAgentOutcome normalized,
            Object typedReport,
            AtsGatekeeperReport atsReportIfApplicable,
            AiExecutionMetadata metadata) {
    }
}
