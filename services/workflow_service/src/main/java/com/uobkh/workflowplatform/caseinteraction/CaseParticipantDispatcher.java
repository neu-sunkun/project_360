package com.uobkh.workflowplatform.caseinteraction;

import com.uobkh.workflowplatform.internalactivity.CaseStatusClient;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClientResponseException;
import java.util.Set;

@Component
public class CaseParticipantDispatcher {
    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger(CaseParticipantDispatcher.class);
    private static final int MAX_PERMANENT_ATTEMPTS = 8;
    private final CaseInteractionOutbox outbox;
    private final CaseParticipantProjection projection;
    private final CaseStatusClient cases;
    private final Counter skipped;
    private final Counter endedWithoutHistory;

    public CaseParticipantDispatcher(CaseInteractionOutbox outbox, CaseParticipantProjection projection, CaseStatusClient cases,
                                     MeterRegistry metrics) {
        this.outbox = outbox;
        this.projection = projection;
        this.cases = cases;
        this.skipped = metrics.counter("case.participant.intents.skipped");
        this.endedWithoutHistory = metrics.counter("case.participant.ended.without.history");
    }

    @Scheduled(fixedDelayString="${case-participants.delay-ms:5000}")
    public synchronized void dispatchPending() {
        if (!cases.supportsParticipants()) return;
        boolean protocolReady = true;
        boolean rechecked = false;
        for (var message : outbox.claimParticipants(32)) {
            if (!protocolReady) {
                outbox.deferForProtocol(message);
                continue;
            }
            try {
                var snapshot = projection.read(message.caseId(),message.rootProcessId(),message.taskId());
                cases.updateParticipants(message.caseId(),snapshot);
                if (outbox.settle(message,"DELIVERED",null) && snapshot.ended() && !snapshot.terminalHistory()) {
                    endedWithoutHistory.increment();
                }
            } catch (RestClientResponseException failure) {
                int status=failure.getStatusCode().value();
                // The old peer cannot serve the v4 route. A separate probe can reach a different replica.
                boolean routeMissing = status == 404 && !failure.getResponseBodyAsString().contains("\"CASE_NOT_FOUND\"");
                if (!rechecked && (status == 400 || status == 409 || routeMissing)) {
                    rechecked = true;
                    protocolReady = cases.recheckParticipantProtocol();
                }
                if (!protocolReady || routeMissing) {
                    outbox.deferForProtocol(message);
                } else if (Set.of(400,404,409).contains(status) && message.attempts()+1>=MAX_PERMANENT_ATTEMPTS) {
                    if (outbox.settle(message,"SKIPPED","HTTP_"+status)) {
                        skipped.increment();
                        LOG.warn("Skipping participant delivery case={} task={} generation={} status={}",
                                message.caseId(),message.taskId(),message.generation(),status);
                    }
                } else {
                    outbox.settle(message,"PENDING","HTTP_"+status);
                }
            } catch (RuntimeException failure) {
                outbox.settle(message,"PENDING","CASE_PARTICIPANT_DELIVERY_UNAVAILABLE");
            }
        }
    }
}
