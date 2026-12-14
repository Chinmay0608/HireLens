package com.hirelens.analysis.orchestrator;

import com.hirelens.agent.reviewer.AtsGatekeeperReport;
import com.hirelens.analysis.model.AgentExecutionRecord;
import com.hirelens.analysis.model.Analysis;
import com.hirelens.analysis.model.AnalysisProgressEvent;
import com.hirelens.analysis.model.AnalysisStatus;
import com.hirelens.analysis.model.FinalHiringReport;
import com.mongodb.client.result.UpdateResult;
import java.time.Instant;
import java.util.List;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Component;

/**
 * Performs atomic, status-guarded per-field MongoDB updates on Analysis documents so seven
 * concurrent Virtual Threads never clobber one another, never regress monotonic progress
 * timestamps/sequences, and never resurrect an analysis already finalized or reaped as FAILED.
 */
@Component
public class AnalysisProgressStore {

    private static final List<AnalysisStatus> IN_FLIGHT_STATUSES =
            List.of(AnalysisStatus.PENDING, AnalysisStatus.PROCESSING);

    private final MongoTemplate mongoTemplate;

    public AnalysisProgressStore(MongoTemplate mongoTemplate) {
        this.mongoTemplate = mongoTemplate;
    }

    public boolean markProcessing(String analysisId, AnalysisProgressEvent event) {
        Update update = new Update()
                .set("analysisStatus", AnalysisStatus.PROCESSING)
                .max("lastEventSequence", event.sequence())
                .max("lastProgressAt", eventTimestamp(event))
                .push("progressEvents", event);
        return wasModified(mongoTemplate.updateFirst(inFlightById(analysisId), update, Analysis.class));
    }

    public boolean recordAgentRunning(
            String analysisId, AgentExecutionRecord record, AnalysisProgressEvent event) {
        Update update = new Update()
                .set("agentExecutions." + record.agentType().name(), record)
                .max("lastEventSequence", event.sequence())
                .max("lastProgressAt", eventTimestamp(event))
                .push("progressEvents", event);
        return wasModified(mongoTemplate.updateFirst(inFlightById(analysisId), update, Analysis.class));
    }

    public boolean recordAgentCompleted(
            String analysisId,
            AgentExecutionRecord record,
            Object typedReport,
            AtsGatekeeperReport atsReportIfApplicable,
            AnalysisProgressEvent event) {
        Update update = new Update()
                .set("agentExecutions." + record.agentType().name(), record)
                .set("agentReports." + record.agentType().name(), typedReport)
                .max("lastEventSequence", event.sequence())
                .max("lastProgressAt", eventTimestamp(event))
                .push("progressEvents", event);
        if (atsReportIfApplicable != null) {
            update.set("atsGatekeeperReport", atsReportIfApplicable);
            if (record.modelMetadata() != null) {
                update.set("modelMetadata", record.modelMetadata());
            }
        }
        return wasModified(mongoTemplate.updateFirst(inFlightById(analysisId), update, Analysis.class));
    }

    public boolean recordAgentFailed(
            String analysisId, AgentExecutionRecord record, AnalysisProgressEvent event) {
        Update update = new Update()
                .set("agentExecutions." + record.agentType().name(), record)
                .max("lastEventSequence", event.sequence())
                .max("lastProgressAt", eventTimestamp(event))
                .push("progressEvents", event);
        return wasModified(mongoTemplate.updateFirst(inFlightById(analysisId), update, Analysis.class));
    }

    public boolean finalizeAnalysis(
            String analysisId,
            AnalysisStatus terminalStatus,
            FinalHiringReport finalReport,
            Instant completedAt,
            String failureReason,
            AnalysisProgressEvent event) {
        Instant terminalTimestamp = completedAt != null ? completedAt : eventTimestamp(event);
        Update update = new Update()
                .set("analysisStatus", terminalStatus)
                .set("finalHiringReport", finalReport)
                .set("completedAt", terminalTimestamp)
                .max("lastProgressAt", terminalTimestamp)
                .set("failureReason", failureReason)
                .max("lastEventSequence", event.sequence())
                .push("progressEvents", event);
        return wasModified(mongoTemplate.updateFirst(inFlightById(analysisId), update, Analysis.class));
    }

    private Instant eventTimestamp(AnalysisProgressEvent event) {
        return event != null && event.timestamp() != null ? event.timestamp() : Instant.now();
    }

    private Query inFlightById(String analysisId) {
        return Query.query(Criteria.where("_id").is(analysisId)
                .and("analysisStatus").in(IN_FLIGHT_STATUSES));
    }

    private boolean wasModified(UpdateResult result) {
        return result != null && result.getModifiedCount() > 0;
    }
}
