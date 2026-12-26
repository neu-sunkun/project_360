package com.uobkh.workflowplatform.executionhistory;

import com.uobkh.workflowplatform.executionhistory.api.ExecutionTimelineEventResponse;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** Equal timestamps are ordered as each source's query orders them, so a page is always a slice of one order. */
class TimelineOrderTest {
    private static final Instant AT = Instant.parse("2026-11-12T08:00:00Z");

    private static ExecutionTimelineEventResponse event(String id, String kind, Instant at) {
        return new ExecutionTimelineEventResponse(id, kind, kind + "_EVENT", "p1", "wf", 1, null, null, null, null,
                at, null, null, null, id, Map.of());
    }

    private static List<String> sorted(ExecutionTimelineEventResponse... events) {
        List<ExecutionTimelineEventResponse> list = new ArrayList<>(List.of(events));
        list.sort(ExecutionHistoryQueryService.TIMELINE_ORDER);
        return list.stream().map(ExecutionTimelineEventResponse::id).toList();
    }

    @Test
    void auditAndIncidentTiesFollowTheNumericRowIdLikeTheirSql() {
        assertThat(sorted(event("audit-99", "AUDIT", AT), event("audit-100", "AUDIT", AT), event("audit-9", "AUDIT", AT)))
                .containsExactly("audit-100", "audit-99", "audit-9");
        assertThat(sorted(event("incident-event-9", "INCIDENT", AT), event("incident-event-10", "INCIDENT", AT)))
                .containsExactly("incident-event-10", "incident-event-9");
    }

    @Test
    void newestFirstThenSourceThenIdForActivities() {
        assertThat(sorted(
                event("activity-a1", "ACTIVITY", AT),
                event("activity-b2", "ACTIVITY", AT),
                event("audit-1", "AUDIT", AT),
                event("incident-event-1", "INCIDENT", AT),
                event("audit-2", "AUDIT", AT.plusMillis(1)),
                event("activity-z9", "ACTIVITY", null)))
                .containsExactly("audit-2", "incident-event-1", "audit-1", "activity-b2", "activity-a1", "activity-z9");
    }
}
