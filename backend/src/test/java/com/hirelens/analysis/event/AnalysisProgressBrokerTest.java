package com.hirelens.analysis.event;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

import com.hirelens.agent.core.AgentType;
import com.hirelens.analysis.model.AgentExecutionStatus;
import com.hirelens.analysis.model.Analysis;
import com.hirelens.analysis.model.AnalysisProgressEvent;
import com.hirelens.analysis.model.AnalysisStatus;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

class AnalysisProgressBrokerTest {

    private final AnalysisProgressBroker broker = new AnalysisProgressBroker();

    @Test
    void parsesMonotonicLastEventIdSafely() {
        assertThat(broker.parseLastSequence(null)).isZero();
        assertThat(broker.parseLastSequence("")).isZero();
        assertThat(broker.parseLastSequence("abc123:5")).isEqualTo(5);
        assertThat(broker.parseLastSequence("12")).isEqualTo(12);
        assertThat(broker.parseLastSequence("malformed:xyz")).isZero();
    }

    @Test
    void registersActiveSubscriberAndCompletesOnTerminalEvent() {
        Analysis processing = new Analysis();
        processing.setId("an-1");
        processing.setAnalysisStatus(AnalysisStatus.PROCESSING);
        processing.setProgressEvents(List.of(
                AnalysisProgressEvent.of("an-1", 1, "ANALYSIS_CREATED", AnalysisStatus.PENDING, null, null, null, "Queued"),
                AnalysisProgressEvent.of("an-1", 2, "ANALYSIS_STARTED", AnalysisStatus.PROCESSING, null, null, null, "Started")));

        SseEmitter emitter = broker.subscribe(processing, "an-1:1");
        assertThat(emitter).isNotNull();
        assertThat(broker.activeSubscriberCount("an-1")).isEqualTo(1);

        // Publish live intermediate and terminal events cleanly
        assertThatCode(() -> {
            broker.publish(AnalysisProgressEvent.of(
                    "an-1", 3, "AGENT_COMPLETED", AnalysisStatus.PROCESSING,
                    AgentType.RECRUITER, AgentExecutionStatus.COMPLETED, 84, "Recruiter done"));
            broker.publish(AnalysisProgressEvent.of(
                    "an-1", 4, "ANALYSIS_COMPLETED", AnalysisStatus.COMPLETED,
                    null, null, 85, "All done"));
        }).doesNotThrowAnyException();

        assertThat(broker.activeSubscriberCount("an-1")).isZero();
    }

    @Test
    void alreadyTerminalAnalysisReplaysAndDoesNotLeakSubscriber() {
        Analysis completed = new Analysis();
        completed.setId("an-terminal");
        completed.setAnalysisStatus(AnalysisStatus.COMPLETED);
        completed.setProgressEvents(List.of(
                AnalysisProgressEvent.of("an-terminal", 1, "ANALYSIS_COMPLETED", AnalysisStatus.COMPLETED, null, null, 88, "Done")));

        SseEmitter emitter = broker.subscribe(completed, null);
        assertThat(emitter).isNotNull();
        assertThat(broker.activeSubscriberCount("an-terminal")).isZero();
    }

    @Test
    void rechecksTerminalStateAfterSubscriberRegistrationToCloseSubscribePublishRace() {
        Analysis staleProcessing = new Analysis();
        staleProcessing.setId("an-race");
        staleProcessing.setOwnerId("owner-race");
        staleProcessing.setAnalysisStatus(AnalysisStatus.PROCESSING);
        staleProcessing.setProgressEvents(List.of(
                AnalysisProgressEvent.of("an-race", 1, "ANALYSIS_STARTED", AnalysisStatus.PROCESSING, null, null, null, "Started")));

        Analysis completedJustBeforeRecheck = new Analysis();
        completedJustBeforeRecheck.setId("an-race");
        completedJustBeforeRecheck.setOwnerId("owner-race");
        completedJustBeforeRecheck.setAnalysisStatus(AnalysisStatus.COMPLETED);
        completedJustBeforeRecheck.setProgressEvents(List.of(
                AnalysisProgressEvent.of("an-race", 1, "ANALYSIS_STARTED", AnalysisStatus.PROCESSING, null, null, null, "Started"),
                AnalysisProgressEvent.of("an-race", 2, "ANALYSIS_COMPLETED", AnalysisStatus.COMPLETED, null, null, 87, "Finished")));

        SseEmitter emitter = broker.subscribe(staleProcessing, "an-race:1", () -> completedJustBeforeRecheck);

        assertThat(emitter).isNotNull();
        assertThat(broker.activeSubscriberCount("an-race")).isZero();
        assertThat(broker.activeSubscriberCountForOwner("owner-race")).isZero();
    }
}
