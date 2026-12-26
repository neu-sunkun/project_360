package com.uobkh.workflowplatform.workflowdefinition.application;

import com.uobkh.workflowplatform.common.api.ApiException;
import com.uobkh.workflowplatform.groupvoting.ApprovalGroups;
import com.uobkh.workflowplatform.workflowdefinition.domain.WorkflowDefinitionEntity;
import com.uobkh.workflowplatform.workflowdefinition.domain.WorkflowVersionEntity;
import org.flowable.bpmn.converter.BpmnXMLConverter;
import org.flowable.bpmn.model.Activity;
import org.flowable.bpmn.model.BpmnModel;
import org.flowable.bpmn.model.BoundaryEvent;
import org.flowable.bpmn.model.CallActivity;
import org.flowable.bpmn.model.EndEvent;
import org.flowable.bpmn.model.FlowElement;
import org.flowable.bpmn.model.FlowNode;
import org.flowable.bpmn.model.IntermediateCatchEvent;
import org.flowable.bpmn.model.MessageEventDefinition;
import org.flowable.bpmn.model.Process;
import org.flowable.bpmn.model.SequenceFlow;
import org.flowable.bpmn.model.StartEvent;
import org.flowable.bpmn.model.TimerEventDefinition;
import org.flowable.validation.ValidationError;
import org.springframework.stereotype.Service;

import javax.xml.stream.XMLInputFactory;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

@Service
public class WorkflowValidationService {

    private static final Set<Class<?>> SUPPORTED = Set.of(
            StartEvent.class,
            EndEvent.class,
            org.flowable.bpmn.model.UserTask.class,
            org.flowable.bpmn.model.ServiceTask.class,
            org.flowable.bpmn.model.ReceiveTask.class,
            CallActivity.class,
            org.flowable.bpmn.model.ExclusiveGateway.class,
            org.flowable.bpmn.model.ParallelGateway.class,
            IntermediateCatchEvent.class,
            BoundaryEvent.class,
            SequenceFlow.class
    );

    private final WorkflowBpmnService bpmnService;
    private final ReusableDependencyValidator dependencyValidator;
    private final FlowableWorkflowAdapter flowableAdapter;
    private final ApprovalGroups approvalGroups;

    public WorkflowValidationService(WorkflowBpmnService bpmnService,
                                     ReusableDependencyValidator dependencyValidator,
                                     FlowableWorkflowAdapter flowableAdapter,
                                     ApprovalGroups approvalGroups) {
        this.bpmnService = bpmnService;
        this.dependencyValidator = dependencyValidator;
        this.flowableAdapter = flowableAdapter;
        this.approvalGroups = approvalGroups;
    }

    public ValidationResult validate(WorkflowDefinitionEntity definition, WorkflowVersionEntity draft) {
        List<ValidationIssue> issues = new ArrayList<>();
        PreparedBpmn prepared;
        BpmnModel model;
        try {
            prepared = bpmnService.prepareForDeployment(draft.getBpmnXml());
            dependencyValidator.validate(definition.getId(), prepared.reusableReferences());
            model = parse(prepared.executableXml());
        } catch (ApiException exception) {
            issues.add(new ValidationIssue(exception.getCode(), exception.getMessage(), null));
            return new ValidationResult(null, List.copyOf(issues));
        } catch (Exception exception) {
            issues.add(new ValidationIssue("BPMN_PARSE_ERROR", exception.getMessage(), null));
            return new ValidationResult(null, List.copyOf(issues));
        }

        if (model.getProcesses().size() != 1) {
            issues.add(new ValidationIssue("PROCESS_COUNT_INVALID", "BPMN must contain exactly one process", null));
        } else {
            validateProcess(definition, model.getMainProcess(), issues);
        }

        if (issues.isEmpty()) {
            for (ValidationError error : flowableAdapter.validate(prepared.executableXml())) {
                issues.add(new ValidationIssue("FLOWABLE_VALIDATION_ERROR", error.getProblem(), error.getActivityId()));
            }
        }
        return new ValidationResult(prepared, List.copyOf(issues));
    }

    private void validateProcess(WorkflowDefinitionEntity definition, Process process, List<ValidationIssue> issues) {
        if (!definition.getKey().equals(process.getId())) {
            issues.add(new ValidationIssue("PROCESS_KEY_MISMATCH",
                    "BPMN process id must match workflow key " + definition.getKey(), process.getId()));
        }
        long starts = process.getFlowElements().stream().filter(StartEvent.class::isInstance).count();
        long ends = process.getFlowElements().stream().filter(EndEvent.class::isInstance).count();
        if (starts < 1) {
            issues.add(new ValidationIssue("MISSING_START_EVENT", "Workflow requires a Start Event", null));
        }
        if (ends < 1) {
            issues.add(new ValidationIssue("MISSING_END_EVENT", "Workflow requires an End Event", null));
        }

        var groupSizes = new java.util.HashMap<String, Integer>();
        for (FlowElement element : process.getFlowElements()) {
            if (!SUPPORTED.contains(element.getClass())) {
                issues.add(new ValidationIssue("UNSUPPORTED_BPMN_ELEMENT",
                        "Unsupported BPMN element: " + element.getClass().getSimpleName(), element.getId()));
                continue;
            }
            if (element instanceof Activity activity && (activity.getName() == null || activity.getName().isBlank())) {
                issues.add(new ValidationIssue("MISSING_ACTIVITY_NAME", "Activity requires a name", element.getId()));
            }
            if (element instanceof org.flowable.bpmn.model.UserTask task
                    && "GROUP_VOTING".equals(task.getAttributeValue(WorkflowBpmnService.APP_NS, "approvalMode"))) {
                String groupId = task.getAttributeValue(WorkflowBpmnService.APP_NS, "approvalGroupId");
                try {
                    int members = groupSizes.computeIfAbsent(groupId,
                            id -> new java.util.HashSet<>(approvalGroups.require(id).members()).size());
                    for (String field : List.of("approvalsRequired", "rejectionsRequired")) {
                        int threshold = Integer.parseInt(task.getAttributeValue(WorkflowBpmnService.APP_NS, field));
                        if (threshold > members) issues.add(new ValidationIssue("GROUP_VOTING_THRESHOLD_MEMBERS",
                                (field.equals("approvalsRequired") ? "Approvals" : "Rejections")
                                        + " required cannot exceed the selected group's " + members
                                        + (members == 1 ? " member" : " members"), task.getId()));
                    }
                } catch (ApiException unavailable) {
                    issues.add(new ValidationIssue(unavailable.getCode(), unavailable.getMessage(), task.getId()));
                    break; // Fail closed without repeating failing remote lookups for every task.
                }
            }
            if (element instanceof FlowNode node) {
                boolean disconnectedIncoming = !(node instanceof StartEvent) && !(node instanceof BoundaryEvent)
                        && node.getIncomingFlows().isEmpty();
                boolean disconnectedOutgoing = !(node instanceof EndEvent) && node.getOutgoingFlows().isEmpty();
                if (disconnectedIncoming || disconnectedOutgoing) {
                    issues.add(new ValidationIssue("DISCONNECTED_ACTIVITY",
                            "Element must be connected to the workflow", element.getId()));
                }
            }
            if (element instanceof IntermediateCatchEvent catchEvent) {
                boolean supported = catchEvent.getEventDefinitions().stream()
                        .allMatch(event -> event instanceof TimerEventDefinition || event instanceof MessageEventDefinition);
                if (catchEvent.getEventDefinitions().isEmpty() || !supported) {
                    issues.add(new ValidationIssue("UNSUPPORTED_CATCH_EVENT",
                            "Intermediate catch event must be Timer or Message", element.getId()));
                }
            }
            if (element instanceof BoundaryEvent boundaryEvent) {
                boolean reminder = "SEND_REMINDER".equals(boundaryEvent.getAttributeValue(
                        WorkflowBpmnService.APP_NS, "action"));
                boolean oneTimer = boundaryEvent.getEventDefinitions().size() == 1
                        && boundaryEvent.getEventDefinitions().getFirst() instanceof TimerEventDefinition;
                // The only other boundary event: an interrupting timer that stops waiting for an external task.
                boolean externalTaskTimeout = oneTimer && boundaryEvent.isCancelActivity()
                        && boundaryEvent.getAttachedToRef() instanceof org.flowable.bpmn.model.ServiceTask attached
                        && WorkflowBpmnService.EXTERNAL_TASK.equals(attached.getAttributeValue(WorkflowBpmnService.APP_NS, "action"));
                if (externalTaskTimeout) continue;
                if (!reminder || !oneTimer || (boundaryEvent.isCancelActivity() && !"REJECT".equals(boundaryEvent.getAttributeValue(WorkflowBpmnService.APP_NS, "reminderPhase")))
                        || !(boundaryEvent.getAttachedToRef() instanceof org.flowable.bpmn.model.UserTask)) {
                    issues.add(new ValidationIssue("UNSUPPORTED_BOUNDARY_EVENT",
                            "Boundary events must be non-interrupting reminder timers attached to a User Task",
                            element.getId()));
                }
            }
        }
    }

    public static BpmnModel parse(String xml) throws Exception {
        XMLInputFactory factory = XMLInputFactory.newFactory();
        factory.setProperty(XMLInputFactory.SUPPORT_DTD, false);
        factory.setProperty("javax.xml.stream.isSupportingExternalEntities", false);
        return new BpmnXMLConverter().convertToBpmnModel(factory.createXMLStreamReader(new StringReader(xml)));
    }

    public record ValidationResult(PreparedBpmn preparedBpmn, List<ValidationIssue> issues) {
        public boolean valid() {
            return issues.isEmpty();
        }
    }
}

