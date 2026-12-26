package com.uobkh.workflowplatform.executionhistory;

import com.uobkh.workflowplatform.workflowdefinition.domain.WorkflowVersionStatus;
import com.uobkh.workflowplatform.workflowdefinition.infrastructure.WorkflowVersionRepository;
import org.flowable.bpmn.model.BoundaryEvent;
import org.flowable.bpmn.model.BpmnModel;
import org.flowable.bpmn.model.BusinessRuleTask;
import org.flowable.bpmn.model.CallActivity;
import org.flowable.bpmn.model.EndEvent;
import org.flowable.bpmn.model.ErrorEventDefinition;
import org.flowable.bpmn.model.Event;
import org.flowable.bpmn.model.FlowElement;
import org.flowable.bpmn.model.Gateway;
import org.flowable.bpmn.model.MessageEventDefinition;
import org.flowable.bpmn.model.ServiceTask;
import org.flowable.bpmn.model.StartEvent;
import org.flowable.bpmn.model.TimerEventDefinition;
import org.flowable.bpmn.model.UserTask;
import org.flowable.engine.HistoryService;
import org.flowable.engine.RepositoryService;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Read-only labels from the owning root execution and the exact published BPMN version. */
@Component
public class IncidentDisplayResolver {
    private final HistoryService history;
    private final RepositoryService repository;
    private final WorkflowVersionRepository versions;

    public IncidentDisplayResolver(HistoryService history, RepositoryService repository,
                                  WorkflowVersionRepository versions) {
        this.history = history;
        this.repository = repository;
        this.versions = versions;
    }

    public Scope scope() { return new Scope(); }

    /** Caches only within one paged read; no process variables or case database access. */
    public class Scope {
        private final Map<String, String> caseNumbers = new HashMap<>();
        private final Map<String, BpmnModel> models = new HashMap<>();

        public String caseNumber(String rootId, String processId, String origin, String businessKey) {
            String id = text(rootId) ? rootId : processId;
            if (!text(id)) return "CASE".equals(origin) ? businessKey : null;
            if (!caseNumbers.containsKey(id)) {
                String number = null;
                try {
                    var root = history.createHistoricProcessInstanceQuery().processInstanceId(id).singleResult();
                    if (root != null && "CASE".equals(root.getReferenceType())) number = root.getBusinessKey();
                } catch (RuntimeException unavailable) {
                    // Missing historical context must not hide the recorded incident.
                }
                caseNumbers.put(id, number);
            }
            return caseNumbers.get(id) != null ? caseNumbers.get(id) : "CASE".equals(origin) ? businessKey : null;
        }

        public Activity activity(UUID definitionId, Integer version, String activityId) {
            if (definitionId == null || version == null || !text(activityId)) return new Activity(null, null);
            String key = definitionId + ":" + version;
            if (!models.containsKey(key)) {
                BpmnModel model = null;
                try {
                    var published = versions.findByWorkflowDefinitionIdAndVersion(definitionId, version)
                            .filter(value -> value.getStatus() == WorkflowVersionStatus.PUBLISHED);
                    if (published.isPresent()) model = repository.getBpmnModel(published.get().getFlowableProcessDefinitionId());
                } catch (RuntimeException unavailable) {
                    // Never substitute the latest model when this pinned version is unavailable.
                }
                models.put(key, model);
            }
            BpmnModel model = models.get(key);
            FlowElement element = model == null ? null : model.getFlowElement(activityId);
            if (element == null) return new Activity(null, null);
            String type = type(element);
            String name = text(element.getName()) && !activityId.equals(element.getName()) ? element.getName() : type;
            if (element instanceof BoundaryEvent boundary) {
                FlowElement attached = boundary.getAttachedToRef();
                if (attached == null && text(boundary.getAttachedToRefId())) attached = model.getFlowElement(boundary.getAttachedToRefId());
                if (attached != null && text(attached.getName()) && !attached.getId().equals(attached.getName())) {
                    name += " — " + attached.getName();
                }
            }
            return new Activity(name, type);
        }
    }

    private static String type(FlowElement element) {
        if (element instanceof Event event) {
            if ("SEND_REMINDER".equals(element.getAttributeValue("https://uobkh.example/workflow-platform/bpmn", "action"))) return "Reminder notification";
            if (event.getEventDefinitions().stream().anyMatch(TimerEventDefinition.class::isInstance)) return "Timer event";
            if (event.getEventDefinitions().stream().anyMatch(MessageEventDefinition.class::isInstance)) return "Message event";
            if (event.getEventDefinitions().stream().anyMatch(ErrorEventDefinition.class::isInstance)) return "Error event";
            if (element instanceof StartEvent) return "Start event";
            if (element instanceof EndEvent) return "End event";
            return "Workflow event";
        }
        if (element instanceof UserTask) return "User task";
        if (element instanceof BusinessRuleTask) return "Business rule task";
        if (element instanceof ServiceTask) return "Service task";
        if (element instanceof CallActivity) return "Reusable workflow";
        if (element instanceof Gateway) return "Routing decision";
        return "Workflow step";
    }

    private static boolean text(String value) { return value != null && !value.isBlank(); }
    public record Activity(String name, String type) { }
}
