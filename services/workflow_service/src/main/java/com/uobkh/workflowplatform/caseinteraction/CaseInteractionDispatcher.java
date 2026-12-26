package com.uobkh.workflowplatform.caseinteraction;

import com.uobkh.workflowplatform.common.api.ApiException;
import org.flowable.engine.*;
import org.flowable.engine.history.HistoricProcessInstance;
import org.flowable.identitylink.api.IdentityLinkType;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import java.util.*;

@Component
@ConditionalOnProperty(name="case-notifications.enabled", havingValue="true")
public class CaseInteractionDispatcher {
    private final TaskService tasks;
    private final HistoryService history;
    private final RepositoryService definitions;
    private final CaseInteractionOutbox outbox;
    private final CaseNotificationRecipients recipients;
    private final CaseNotificationPublisher publisher;
    private int scanOffset;
    public CaseInteractionDispatcher(TaskService tasks, HistoryService history, RepositoryService definitions,
            CaseInteractionOutbox outbox, CaseNotificationRecipients recipients, CaseNotificationPublisher publisher) {
        this.tasks=tasks; this.history=history; this.definitions=definitions;
        this.outbox=outbox; this.recipients=recipients; this.publisher=publisher;
    }

    public synchronized void dispatchPending(){
        if(publisher.configured())for(var message:outbox.claim(10))dispatch(message);
    }
    @Scheduled(fixedDelayString="${case-notifications.delay-ms:60000}")
    public synchronized void tick() {
        if (!publisher.configured()) return;
        try {
            // Live intents take priority over backfill; designer/load-test tasks never enter backfill.
            dispatchPending();
            var page = tasks.createTaskQuery().active().orderByTaskCreateTime().asc().listPage(scanOffset, 100);
            Map<String,Boolean> caseProcesses = new HashMap<>();
            for (var task : page) if (!outbox.hasTask(task.getId()) &&
                    caseProcesses.computeIfAbsent(task.getProcessInstanceId(), id -> isCase(root(id)))) outbox.capture(task.getId());
            scanOffset = page.size() < 100 ? 0 : scanOffset + 100;
        } catch (RuntimeException error) {
            org.slf4j.LoggerFactory.getLogger(getClass()).warn("Case notification reconciliation unavailable ({})", error.getClass().getSimpleName());
        }
    }

    public void dispatch(CaseInteractionOutbox.Message message) {
        try {
            if (outbox.superseded(message)) { outbox.settle(message,false); return; }
            var task = tasks.createTaskQuery().taskId(message.taskId()).active().singleResult();
            if (task == null) { outbox.settle(message,false); return; }
            var root = root(task.getProcessInstanceId());
            if (!isCase(root)) { outbox.settle(message,false); return; }
            var groups = tasks.getIdentityLinksForTask(task.getId()).stream()
                    .filter(link -> IdentityLinkType.CANDIDATE.equals(link.getType()) && link.getGroupId()!=null)
                    .map(link -> link.getGroupId()).toList();
            var selected = recipients.resolve(task.getAssignee(),groups);
            if (selected.isEmpty()) { outbox.settle(message,false); return; }
            var element = definitions.getBpmnModel(task.getProcessDefinitionId()).getFlowElement(task.getTaskDefinitionKey());
            String action = element.getAttributeValue("https://uobkh.example/workflow-platform/bpmn","userTaskAction");
            // Re-check after potentially slow directory expansion; never publish a known stale assignment.
            var current = tasks.createTaskQuery().taskId(task.getId()).active().singleResult();
            if (current == null || !Objects.equals(current.getAssignee(),task.getAssignee()) || outbox.superseded(message)) {
                outbox.settle(message,false); return;
            }
            publisher.publish(new CaseNotificationPublisher.Publication(message.id().toString(),root.getReferenceId(),
                    root.getBusinessKey(),task.getName(),action==null||action.isBlank()?"APPROVAL":action,selected));
            outbox.settle(message,true);
        } catch (Exception error) {
            if (error instanceof InterruptedException) Thread.currentThread().interrupt();
            String code = error instanceof ApiException api ? api.getCode()
                    : error instanceof IllegalArgumentException ? "CASE_NOTIFICATION_RECIPIENT_UNMAPPED" : "CASE_NOTIFICATION_DELIVERY_UNAVAILABLE";
            outbox.retry(message, code.substring(0,Math.min(100,code.length())));
        }
    }

    private boolean isCase(HistoricProcessInstance process) {
        return process != null && "CASE".equals(process.getReferenceType()) && process.getReferenceId()!=null
                && process.getReferenceId().matches("[1-9][0-9]{0,18}");
    }

    private HistoricProcessInstance root(String id) {
        Set<String> visited = new HashSet<>();
        for (int depth=0; depth<100 && id!=null && visited.add(id); depth++) {
            var process=history.createHistoricProcessInstanceQuery().processInstanceId(id).singleResult();
            if (process==null) return null;
            if (process.getSuperProcessInstanceId()==null) return process;
            id=process.getSuperProcessInstanceId();
        }
        return null;
    }
}
