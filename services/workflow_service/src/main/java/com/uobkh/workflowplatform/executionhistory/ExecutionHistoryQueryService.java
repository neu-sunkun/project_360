package com.uobkh.workflowplatform.executionhistory;

import com.uobkh.workflowplatform.executionhistory.api.ExecutionIncidentPageResponse;
import com.uobkh.workflowplatform.executionhistory.api.ExecutionTimelineEventResponse;
import com.uobkh.workflowplatform.executionhistory.api.ExecutionTimelinePageResponse;
import org.flowable.engine.HistoryService;
import org.flowable.engine.history.HistoricActivityInstance;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Date;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
public class ExecutionHistoryQueryService {

    /**
     * Newest first. Equal times are ordered by source, then the way each source's own query breaks ties: audit and
     * incident events by their numeric row id (SQL {@code id DESC}), activities by their Flowable id
     * ({@code ID_ DESC}). Comparing "audit-99" with "audit-100" as text would disagree with the SQL order.
     */
    static final Comparator<ExecutionTimelineEventResponse> TIMELINE_ORDER = Comparator
            .comparing(ExecutionTimelineEventResponse::occurredAt, Comparator.nullsLast(Comparator.reverseOrder()))
            .thenComparing(ExecutionTimelineEventResponse::kind, Comparator.nullsLast(Comparator.reverseOrder()))
            .thenComparing(ExecutionHistoryQueryService::rowNumber, Comparator.nullsLast(Comparator.reverseOrder()))
            .thenComparing(ExecutionTimelineEventResponse::id, Comparator.nullsLast(Comparator.reverseOrder()));

    /** The numeric row id of an audit ("audit-31") or incident ("incident-event-7") event; null for activities. */
    private static Long rowNumber(ExecutionTimelineEventResponse event) {
        if ("ACTIVITY".equals(event.kind()) || event.id() == null) return null;
        String id = event.id();
        try {
            return Long.valueOf(id.substring(id.lastIndexOf('-') + 1));
        } catch (NumberFormatException notNumeric) {
            return null;
        }
    }

    private final HistoryService historyService;
    private final ExecutionContextResolver contextResolver;
    private final ExecutionAuditService auditService;
    private final ExecutionIncidentService incidentService;

    public ExecutionHistoryQueryService(HistoryService historyService,
                                        ExecutionContextResolver contextResolver,
                                        ExecutionAuditService auditService,
                                        ExecutionIncidentService incidentService) {
        this.historyService = historyService;
        this.contextResolver = contextResolver;
        this.auditService = auditService;
        this.incidentService = incidentService;
    }

    @Transactional(readOnly = true)
    public ExecutionTimelinePageResponse timeline(String processInstanceId, boolean includeChildren,
                                                   int page, int size) {
        contextResolver.resolve(processInstanceId);
        List<String> processIds = processIds(processInstanceId, includeChildren);
        Set<String> processIdSet = new HashSet<>(processIds);
        long activityCount = historyService.createHistoricActivityInstanceQuery()
                .processInstanceIds(processIdSet).count();
        long auditCount = auditService.count(processIds);
        long incidentCount = incidentService.timelineEventCount(processIds);
        long total = Math.addExact(Math.addExact(activityCount, auditCount), incidentCount);
        int needed = Math.toIntExact(Math.min(total, Math.multiplyExact((long) page + 1, size)));

        Map<String, ExecutionContext> contexts = new java.util.HashMap<>();
        Map<String, Object> overrides = new java.util.HashMap<>();
        processIds.forEach(id -> {
            var stored = historyService.createHistoricVariableInstanceQuery().processInstanceId(id)
                    .variableName(com.uobkh.workflowplatform.workflowdefinition.application.ReusableOverrides.VARIABLE).singleResult();
            if (stored != null) overrides.put(id, stored.getValue());
        });
        processIds.forEach(id -> contexts.put(id, contextResolver.resolve(id)));
        List<ExecutionTimelineEventResponse> merged = new ArrayList<>();
        if (needed > 0) {
            // Each source contributes its first `needed` events in exactly the order TIMELINE_ORDER sorts them, so the
            // merged first `needed` are always among those fetched and every page is a slice of one stable order.
            // A finished activity is placed by its end time and a running one by its start time, which a single
            // Flowable query cannot sort on; ties are broken by id, as in memory.
            List<HistoricActivityInstance> activities = new ArrayList<>(historyService.createHistoricActivityInstanceQuery()
                    .processInstanceIds(processIdSet).finished()
                    .orderByHistoricActivityInstanceEndTime().desc()
                    .orderByHistoricActivityInstanceId().desc().listPage(0, needed));
            activities.addAll(historyService.createHistoricActivityInstanceQuery()
                    .processInstanceIds(processIdSet).unfinished()
                    .orderByHistoricActivityInstanceStartTime().desc()
                    .orderByHistoricActivityInstanceId().desc().listPage(0, needed));
            activities.stream()
                    .map(activity -> activityEvent(activity, contexts.get(activity.getProcessInstanceId()), overrides.get(activity.getProcessInstanceId())))
                    .forEach(merged::add);
            merged.addAll(auditService.timeline(processIds, needed));
            merged.addAll(incidentService.timelineEvents(processIds, needed));
        }
        merged.sort(TIMELINE_ORDER);
        int from = Math.min(Math.multiplyExact(page, size), merged.size());
        int to = Math.min(from + size, merged.size());
        List<ExecutionTimelineEventResponse> items = List.copyOf(merged.subList(from, to));
        int totalPages = total == 0 ? 0 : Math.toIntExact(((total - 1) / size) + 1);
        return new ExecutionTimelinePageResponse(items, page, size, total, totalPages,
                page == 0, totalPages == 0 || page >= totalPages - 1);
    }

    @Transactional(readOnly = true)
    public ExecutionIncidentPageResponse incidents(String processInstanceId, boolean includeChildren,
                                                    int page, int size) {
        contextResolver.resolve(processInstanceId);
        return incidentService.forProcesses(processIds(processInstanceId, includeChildren), page, size);
    }

    private List<String> processIds(String processInstanceId, boolean includeChildren) {
        LinkedHashSet<String> result = new LinkedHashSet<>();
        result.add(processInstanceId);
        if (!includeChildren) return List.copyOf(result);
        ArrayList<String> pending = new ArrayList<>();
        pending.add(processInstanceId);
        for (int index = 0; index < pending.size(); index++) {
            String parent = pending.get(index);
            historyService.createHistoricActivityInstanceQuery().processInstanceId(parent).list().stream()
                    .map(HistoricActivityInstance::getCalledProcessInstanceId)
                    .filter(java.util.Objects::nonNull)
                    .filter(result::add)
                    .forEach(pending::add);
        }
        return List.copyOf(result);
    }

    private ExecutionTimelineEventResponse activityEvent(HistoricActivityInstance activity,
                                                         ExecutionContext context, Object overrides) {
        String name = com.uobkh.workflowplatform.workflowdefinition.application.ReusableOverrides.value(overrides,
                activity.getActivityId(), "name", activity.getActivityName());
        boolean completed = activity.getEndTime() != null;
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("activityType", activity.getActivityType());
        if (name != null) details.put("activityName", name);
        if (activity.getCalledProcessInstanceId() != null) {
            details.put("calledProcessInstanceId", activity.getCalledProcessInstanceId());
        }
        Instant occurredAt = instant(completed ? activity.getEndTime() : activity.getStartTime());
        String label = name == null ? activity.getActivityId() : name;
        return new ExecutionTimelineEventResponse("activity-" + activity.getId(), "ACTIVITY",
                completed ? "ACTIVITY_COMPLETED" : "ACTIVITY_STARTED", activity.getProcessInstanceId(),
                context.workflowKey(), context.workflowVersion(), activity.getActivityId(), activity.getTaskId(),
                activity.getAssignee(), completed ? "COMPLETED" : "ACTIVE", occurredAt,
                null, instant(activity.getEndTime()), activity.getDurationInMillis(),
                label + (completed ? " completed" : " started"), Map.copyOf(details));
    }

    private static Instant instant(Date date) { return date == null ? null : date.toInstant(); }
}
