package com.uobkh.workflowplatform.workflowdefinition.application;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.uobkh.workflowplatform.common.PlatformBpmn;
import com.uobkh.workflowplatform.workflowdefinition.domain.WorkflowType;
import com.uobkh.workflowplatform.workflowdefinition.domain.WorkflowVersionEntity;
import com.uobkh.workflowplatform.workflowdefinition.domain.WorkflowVersionStatus;
import com.uobkh.workflowplatform.workflowdefinition.infrastructure.WorkflowDefinitionRepository;
import com.uobkh.workflowplatform.workflowdefinition.infrastructure.WorkflowVersionRepository;
import com.uobkh.workflowplatform.decisiondefinition.domain.DecisionVersionStatus;
import com.uobkh.workflowplatform.decisiondefinition.infrastructure.DecisionVersionRepository;
import org.springframework.stereotype.Service;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import org.w3c.dom.NamedNodeMap;
import org.xml.sax.InputSource;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.transform.OutputKeys;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;
import java.io.StringReader;
import java.io.StringWriter;
import java.time.LocalTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class WorkflowBpmnService {

    static final String BPMN_NS = "http://www.omg.org/spec/BPMN/20100524/MODEL";
    static final String FLOWABLE_NS = "http://flowable.org/bpmn";
    public static final String APP_NS = PlatformBpmn.APP_NS;
    public static final String EXTERNAL_TASK = "EXTERNAL_TASK";
    /** A topic is the owner's prefix and the task, dot-separated, e.g. {@code pif.send-order}. */
    public static final java.util.regex.Pattern EXTERNAL_TOPIC =
            java.util.regex.Pattern.compile("^[a-z0-9]+(\\.[a-z0-9-]+)+$");
    /** What Case API's service status route accepts from a workflow: never SUBMITTED, which only a new case has. */
    static final java.util.Set<String> WORKFLOW_CASE_STATUSES = java.util.Set.of("PENDING_APPROVAL", "APPROVED",
            "PENDING_CLIENT_RESPONSE", "PROCESSING", "IN_PROGRESS", "COMPLETED", "REJECTED", "CANCELLED", "RETURNED");
    private static final java.util.regex.Pattern VARIABLE_NAME =
            java.util.regex.Pattern.compile("^[A-Za-z_][A-Za-z0-9_]{0,63}$");

    private final WorkflowDefinitionRepository definitionRepository;
    private final WorkflowVersionRepository versionRepository;
    private final DecisionVersionRepository decisionVersionRepository;
    private final ObjectMapper objectMapper = new ObjectMapper();
    String businessRuleTask = "Business Rule Task";
    String reusableFlow = "Reusable Flow";
    @org.springframework.beans.factory.annotation.Value("${workflow.reminders.test-seconds-enabled:false}")
    private boolean testSecondsEnabled;

    public WorkflowBpmnService(WorkflowDefinitionRepository definitionRepository,
                               WorkflowVersionRepository versionRepository,
                               DecisionVersionRepository decisionVersionRepository) {
        this.definitionRepository = definitionRepository;
        this.versionRepository = versionRepository;
        this.decisionVersionRepository = decisionVersionRepository;
    }

    public PreparedBpmn prepareForDeployment(String xml) {
        try {
            Document document = parse(xml);
            List<ReusableReference> references = resolveCallActivities(document);
            configureInternalActivities(document);
            configureDecisionTasks(document);
            configureReminderBoundaryEvents(document);
            configureUserTasks(document);
            return new PreparedBpmn(write(document), List.copyOf(references));
        } catch (com.uobkh.workflowplatform.common.api.ApiException exception) {
            throw exception;
        } catch (Exception exception) {
            throw WorkflowExceptions.validation("BPMN XML could not be parsed: " + exception.getMessage());
        }
    }

    public String copyForDefinition(String xml, String newProcessKey, String newProcessName) {
        try {
            Document document = parse(xml);
            NodeList processes = document.getElementsByTagNameNS(BPMN_NS, "process");
            if (processes.getLength() != 1) {
                throw WorkflowExceptions.validation("A workflow copy requires exactly one BPMN process");
            }
            Element process = (Element) processes.item(0);
            String sourceProcessKey = required(process.getAttribute("id"), "BPMN process is missing an id");
            process.setAttribute("id", newProcessKey);
            process.setAttribute("name", newProcessName);
            replaceProcessReferences(document, sourceProcessKey, newProcessKey);
            return write(document);
        } catch (com.uobkh.workflowplatform.common.api.ApiException exception) {
            throw exception;
        } catch (Exception exception) {
            throw WorkflowExceptions.validation("BPMN XML could not be copied: " + exception.getMessage());
        }
    }

    private void replaceProcessReferences(Document document, String sourceProcessKey, String newProcessKey) {
        NodeList elements = document.getElementsByTagName("*");
        for (int index = 0; index < elements.getLength(); index++) {
            NamedNodeMap attributes = elements.item(index).getAttributes();
            for (int attributeIndex = 0; attributeIndex < attributes.getLength(); attributeIndex++) {
                Node attribute = attributes.item(attributeIndex);
                String localName = attribute.getLocalName() == null ? attribute.getNodeName() : attribute.getLocalName();
                if (("bpmnElement".equals(localName) || "processRef".equals(localName))
                        && sourceProcessKey.equals(attribute.getNodeValue())) {
                    attribute.setNodeValue(newProcessKey);
                }
            }
        }
    }

    Document parse(String xml) throws Exception {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
        factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
        factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
        factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
        return factory.newDocumentBuilder().parse(new InputSource(new StringReader(xml)));
    }

    private List<ReusableReference> resolveCallActivities(Document document) throws Exception {
        List<ReusableReference> references = new ArrayList<>();
        NodeList callActivities = document.getElementsByTagNameNS(BPMN_NS, "callActivity");        

        for (int index = 0; index < callActivities.getLength(); index++) {
            Element callActivity = (Element) callActivities.item(index);
            String elementId = required(callActivity.getAttribute("id"), "Call Activity is missing an id");            
            UUID childId = parseUuid(attribute(callActivity, "reusableWorkflowId"), elementId);
            int childVersion = parseVersion(attribute(callActivity, "reusableWorkflowVersion"), elementId);
            var child = definitionRepository.findById(childId)
                    .orElseThrow(() -> WorkflowExceptions.validation("%s %s references a workflow that does not exist".formatted(reusableFlow, elementId)));
            if (child.getWorkflowType() != WorkflowType.REUSABLE) {
                throw WorkflowExceptions.validation("%s %s must reference a REUSABLE workflow".formatted(reusableFlow, elementId));
            }
            WorkflowVersionEntity version = versionRepository
                    .findByWorkflowDefinitionIdAndVersion(childId, childVersion)
                    .orElseThrow(() -> WorkflowExceptions.validation("%s %s references a version that does not exist".formatted(reusableFlow, elementId)));
            if (version.getStatus() != WorkflowVersionStatus.PUBLISHED
                    || version.getFlowableProcessDefinitionId() == null) {
                throw WorkflowExceptions.validation("%s %s must reference a published reusable workflow version".formatted(reusableFlow, elementId));
            }

            List<VariableMapping> inputs = mappings(attribute(callActivity, "inputMappings"), reusableFlow, elementId, "input");
            List<VariableMapping> outputs = mappings(attribute(callActivity, "outputMappings"), reusableFlow, elementId, "output");
            if (inputs.isEmpty() || outputs.isEmpty()) {
                throw WorkflowExceptions.validation("%s %s requires explicit input and output mappings".formatted(reusableFlow, elementId));
            }

            callActivity.setAttribute("calledElement", version.getFlowableProcessDefinitionId());
            callActivity.setAttributeNS(FLOWABLE_NS, "flowable:calledElementType", "id");
            callActivity.setAttributeNS(FLOWABLE_NS, "flowable:inheritVariables", "false");
            callActivity.setAttributeNS(FLOWABLE_NS, "flowable:inheritBusinessKey", "true");
            Element extensionElements = extensionElements(document, callActivity);
            removeGeneratedMappings(extensionElements);
            inputs.forEach(mapping -> appendMapping(document, extensionElements, "in", mapping));
            outputs.forEach(mapping -> appendMapping(document, extensionElements, "out", mapping));
            List<ReusableOverrides.Override> overrides = ReusableOverrides.parse(attribute(callActivity, "elementOverrides"));
            Document childDocument = parse(version.getBpmnXml());
            validateOverrides(overrides, childDocument);
            if (!overrides.isEmpty()) {
                Element mapping = document.createElementNS(FLOWABLE_NS, "flowable:in");
                mapping.setAttribute("sourceExpression", PlatformBpmn.REUSABLE_FOR_CALL);
                mapping.setAttribute("target", ReusableOverrides.VARIABLE);
                extensionElements.appendChild(mapping);
                for (var item : overrides) {
                    Element target = findElement(childDocument, "userTask", item.elementId());
                    if (target == null || "name".equals(item.property())) continue;
                    String defaultValue = attribute(target, item.property());
                    if (defaultValue != null && defaultValue.matches("\\$\\{[A-Za-z_][A-Za-z0-9_.-]*}")) {
                        String variable = defaultValue.substring(2, defaultValue.length() - 1);
                        if (ReusableOverrides.VARIABLE.equals(variable)) throw WorkflowExceptions.validation("Template input expressions cannot use the reserved override snapshot");
                        Element input = document.createElementNS(FLOWABLE_NS, "flowable:in");
                        input.setAttribute("sourceExpression", PlatformBpmn.reusableInput(item.elementId(), item.property(), variable));
                        input.setAttribute("target", variable);
                        extensionElements.appendChild(input);
                    }
                }
            }
            if (inputs.stream().anyMatch(mapping -> ReusableOverrides.VARIABLE.equals(mapping.target()))
                    || outputs.stream().anyMatch(mapping -> ReusableOverrides.VARIABLE.equals(mapping.target())
                        || ReusableOverrides.VARIABLE.equals(mapping.source())))
                throw WorkflowExceptions.validation("The reusable override snapshot is reserved and cannot be mapped explicitly");
            references.add(new ReusableReference(elementId, childId, childVersion, inputs, outputs));
        }
        return references;
    }

    private void validateOverrides(List<ReusableOverrides.Override> overrides, Document child) {
        var unique = new java.util.HashSet<String>();
        for (var item : overrides) {
            if (item == null || item.elementId() == null || item.property() == null)
                throw WorkflowExceptions.validation("Reusable overrides require an element and property");
            Element target = null;
            NodeList elements = child.getElementsByTagNameNS(BPMN_NS, "*");
            for (int i = 0; i < elements.getLength(); i++) {
                Element candidate = (Element) elements.item(i);
                if (item.elementId().equals(candidate.getAttribute("id"))) target = candidate;
            }
            if (target == null || !ReusableOverrides.properties(target).contains(item.property()))
                throw WorkflowExceptions.validation("Unsupported reusable override: " + item.elementId() + " / " + item.property());
            if (!item.elementId().matches("[A-Za-z_][A-Za-z0-9_.-]*"))
                throw WorkflowExceptions.validation("Reusable override has an invalid element ID");
            if (!unique.add(item.elementId() + "/" + item.property()))
                throw WorkflowExceptions.validation("Duplicate reusable override: " + item.elementId() + " / " + item.property());
            ReusableOverrides.validateValue(item.property(), item.value());
            if ("reminderTesting".equals(item.property()) && !"false".equals(item.value()) && !testSecondsEnabled)
                throw WorkflowExceptions.validation("Reminder seconds testing is disabled on this server");
        }
    }

    /** A presentation copy only; saved/published XML and cached engine models are immutable. */
    public String withOverrides(String xml, Object overrides) {
        if (!(overrides instanceof Map<?, ?> values) || values.isEmpty()) return xml;
        try {
            Document document = parse(xml);
            NodeList elements = document.getElementsByTagNameNS(BPMN_NS, "*");
            for (int i = 0; i < elements.getLength(); i++) {
                Element element = (Element) elements.item(i);
                if (!(values.get(element.getAttribute("id")) instanceof Map<?, ?> fields)) continue;
                for (String field : ReusableOverrides.properties(element)) {
                    if (fields.get(field) instanceof String value) {
                        if ("name".equals(field)) element.setAttribute("name", value);
                        else element.setAttributeNS(APP_NS, "app:" + field, value);
                    }
                }
            }
            return write(document);
        } catch (Exception exception) {
            throw new IllegalStateException("Could not project reusable workflow configuration", exception);
        }
    }

    private void configureInternalActivities(Document document) {
        NodeList serviceTasks = document.getElementsByTagNameNS(BPMN_NS, "serviceTask");
        for (int index = 0; index < serviceTasks.getLength(); index++) {
            Element serviceTask = (Element) serviceTasks.item(index);
            if (!"INTERNAL".equals(attribute(serviceTask, "activityType"))) {
                continue;
            }
            String action = attribute(serviceTask, "action");
            if (action == null || action.isBlank()) {
                throw WorkflowExceptions.validation("Internal Activity " + serviceTask.getAttribute("id") + " requires an action");
            }
            if ("UPDATE_CASE_STATUS".equals(action)) {
                String caseStatus = attribute(serviceTask, "caseStatus");
                if (caseStatus == null || caseStatus.isBlank()) {
                    throw WorkflowExceptions.validation("Internal Activity " + serviceTask.getAttribute("id")
                            + " requires a case status");
                }
                if (!WORKFLOW_CASE_STATUSES.contains(caseStatus.strip())) {
                    throw WorkflowExceptions.validation("Internal Activity " + serviceTask.getAttribute("id")
                            + " has a case status a workflow cannot set: " + caseStatus.strip());
                }
            } else if ("SEND_NOTIFICATION".equals(action)) {
                validateNotification(serviceTask,
                        "Internal Activity " + serviceTask.getAttribute("id"));
            } else if (EXTERNAL_TASK.equals(action)) {
                // Another service does the work: the step sends workflow.task.v1 and waits, holding no thread, until
                // that service's workflow.task-result.v1 triggers it (internalactivity/ExternalTaskDelegate).
                validateExternalTask(serviceTask);
                serviceTask.setAttributeNS(FLOWABLE_NS, "flowable:delegateExpression", "${externalTaskDelegate}");
                serviceTask.setAttributeNS(FLOWABLE_NS, "flowable:async", "true");
                serviceTask.setAttributeNS(FLOWABLE_NS, "flowable:triggerable", "true");
                continue;
            } else {
                // Never fall through to the delegate, which would silently do nothing for an action it does not know.
                throw WorkflowExceptions.validation("Internal Activity " + serviceTask.getAttribute("id")
                        + " has an unsupported action " + action.strip()
                        + "; use UPDATE_CASE_STATUS, SEND_NOTIFICATION or EXTERNAL_TASK");
            }
            serviceTask.setAttributeNS(FLOWABLE_NS, "flowable:delegateExpression", "${internalActivityDelegate}");
        }
    }

    private void configureDecisionTasks(Document document) throws Exception {
        NodeList tasks = document.getElementsByTagNameNS(BPMN_NS, "businessRuleTask");
        List<Element> decisionTasks = new ArrayList<>();
        for (int index = 0; index < tasks.getLength(); index++) {
            decisionTasks.add((Element) tasks.item(index));
        }
        
        for (Element task : decisionTasks) {
            String elementId = required(task.getAttribute("id"), businessRuleTask + " is missing an id");
            UUID decisionId = parseDecisionUuid(attribute(task, "decisionDefinitionId"), elementId);
            int decisionVersion = parseDecisionVersion(attribute(task, "decisionVersion"), elementId);            
            var version = decisionVersionRepository.findByDecisionDefinitionIdAndVersion(decisionId, decisionVersion).filter(item -> item.getStatus() == DecisionVersionStatus.PUBLISHED && item.getFlowableDecisionKey() != null).orElseThrow(() -> WorkflowExceptions.validation("%s %s must reference a published decision version".formatted(businessRuleTask, elementId)));
            List<VariableMapping> inputs = mappings(attribute(task, "inputMappings"), businessRuleTask, elementId, "input");
            List<VariableMapping> outputs = mappings(attribute(task, "outputMappings"), businessRuleTask, elementId, "output");
            if (inputs.isEmpty() || outputs.isEmpty()) {
                throw WorkflowExceptions.validation("%s %s requires explicit input and output mappings".formatted(businessRuleTask, elementId));
            }

            Element executable = (Element) document.renameNode(task, BPMN_NS, "bpmn:serviceTask");
            executable.setAttributeNS(APP_NS, "app:decisionExecutableKey", version.getFlowableDecisionKey());
            executable.setAttributeNS(FLOWABLE_NS, "flowable:delegateExpression", "${decisionTaskDelegate}");
            executable.removeAttributeNS(FLOWABLE_NS, "type");
        }
    }

    private UUID parseDecisionUuid(String value, String elementId) {
        try {
            return UUID.fromString(required(value, "%s %s has no selected decision".formatted(businessRuleTask, elementId)));
        } catch (IllegalArgumentException exception) {
            throw WorkflowExceptions.validation("%s %s has an invalid decision selection".formatted(businessRuleTask, elementId));
        }
    }

    private int parseDecisionVersion(String value, String elementId) {
        try {
            int version = Integer.parseInt(required(value, "%s %s has no selected decision version".formatted(businessRuleTask, elementId)));
            if (version < 1) throw new NumberFormatException();
            return version;
        } catch (NumberFormatException exception) {
            throw WorkflowExceptions.validation("%s %s has an invalid decision version".formatted(businessRuleTask, elementId));
        }
    }

    private void configureUserTasks(Document document) {
        NodeList userTasks = document.getElementsByTagNameNS(BPMN_NS, "userTask");
        for (int index = 0; index < userTasks.getLength(); index++) {
            Element userTask = (Element) userTasks.item(index);
            String action = attribute(userTask, "userTaskAction");
            if (action != null && !action.isBlank() && !List.of("APPROVAL", "COMPLETE", "SUBMIT_INFORMATION", "REVIEW", "ACKNOWLEDGE").contains(action))
                throw WorkflowExceptions.validation("Unsupported User Task action");
            copyPlatformAttribute(userTask, "assignee", "assignee");
            copyPlatformAttribute(userTask, "candidateGroup", "candidateGroups");
            copyPlatformAttribute(userTask, "formKey", "formKey");
            copyPlatformAttribute(userTask, "dueDate", "dueDate");
            copyPlatformAttribute(userTask, "priority", "priority");
            String mode = attribute(userTask, "approvalMode");
            if (mode != null && !mode.isBlank() && !"SINGLE".equals(mode) && !"GROUP_VOTING".equals(mode))
                throw WorkflowExceptions.validation("Unsupported approval mode");
            if ("GROUP_VOTING".equals(mode)) {
                if (action != null && !action.isBlank() && !"APPROVAL".equals(action))
                    throw WorkflowExceptions.validation("Group voting is available only on Approval tasks");
                if (!required(attribute(userTask, "approvalGroupId"), "Select an approval group").matches("(?:local-[a-z0-9-]{1,80}|rbac-[a-f0-9]{8}(?:-[a-f0-9]{4}){3}-[a-f0-9]{12})"))
                    throw WorkflowExceptions.validation("Select a configured local approval group");
                positiveInt(attribute(userTask, "approvalsRequired"), 1, 100, "Approvals required must be 1 to 100");
                positiveInt(attribute(userTask, "rejectionsRequired"), 1, 100, "Rejections required must be 1 to 100");
                if (directChild(userTask, "multiInstanceLoopCharacteristics") != null)
                    throw WorkflowExceptions.validation("Configure group voting through the task properties");
                userTask.removeAttributeNS(FLOWABLE_NS, "candidateGroups");
                userTask.setAttributeNS(FLOWABLE_NS, "flowable:assignee", PlatformBpmn.VOTING_ASSIGNEE);
                Element listener = document.createElementNS(FLOWABLE_NS, "flowable:taskListener");
                listener.setAttribute("event", "create");
                listener.setAttribute("delegateExpression", "${groupVotingTaskListener}");
                extensionElements(document, userTask).appendChild(listener);
                Element loop = document.createElementNS(BPMN_NS, "bpmn:multiInstanceLoopCharacteristics");
                loop.setAttribute("isSequential", "false");
                loop.setAttributeNS(FLOWABLE_NS, "flowable:collection", PlatformBpmn.VOTING_BEGIN);
                loop.setAttributeNS(FLOWABLE_NS, "flowable:elementVariable", "__groupVotingVoter");
                Element condition = document.createElementNS(BPMN_NS, "bpmn:completionCondition");
                condition.setTextContent(PlatformBpmn.VOTING_FINISHED);
                loop.appendChild(condition);
                userTask.appendChild(loop);
            }
        }
    }    

    private void copyPlatformAttribute(Element element, String platformName, String flowableName) {
        String value = attribute(element, platformName);
        if (value != null && !value.isBlank()) {
            element.setAttributeNS(FLOWABLE_NS, "flowable:" + flowableName, value);
        } else {
            element.removeAttributeNS(FLOWABLE_NS, flowableName);
        }
    }

    private void configureReminderBoundaryEvents(Document document) {
        expandReminderSeries(document);
        NodeList boundaryEvents = document.getElementsByTagNameNS(BPMN_NS, "boundaryEvent");
        Map<String, List<String>> remindersByTask = new LinkedHashMap<>();
        for (int index = 0; index < boundaryEvents.getLength(); index++) {
            Element reminder = (Element) boundaryEvents.item(index);
            if (!"SEND_REMINDER".equals(attribute(reminder, "action"))) continue;

            String reminderId = required(reminder.getAttribute("id"), "Reminder is missing an id");
            if (!reminderId.matches("[A-Za-z_][A-Za-z0-9_.-]*")) {
                throw WorkflowExceptions.validation("Reminder " + reminderId + " has an invalid BPMN id");
            }
            String taskId = required(reminder.getAttribute("attachedToRef"),
                    "Reminder " + reminderId + " must be attached to a User Task");
            Element task = findElement(document, "userTask", taskId);
            if (task == null) {
                throw WorkflowExceptions.validation("Reminder " + reminderId + " must be attached to a User Task");
            }
            if ("GROUP_VOTING".equals(attribute(task, "approvalMode")))
                throw WorkflowExceptions.validation("Reminders are not supported on group-voting tasks in this release");
            reminder.setAttribute("cancelActivity", String.valueOf("REJECT".equals(attribute(reminder, "reminderPhase"))));
            boolean seconds = secondsMode(reminder);
            if (!seconds) {
                positiveLong(attribute(reminder, "reminderCalendarId"),
                        "Reminder " + reminderId + " requires a published Business Calendar");
                positiveInt(attribute(reminder, "reminderBusinessDays"), 1, 10_000,
                        "Reminder " + reminderId + " requires 1 to 10000 business days");
                validTime(attribute(reminder, "reminderLocalTime"),
                        "Reminder " + reminderId + " requires a valid local send time");
            }
            validateNotification(reminder, "Reminder " + reminderId);

            Element timerDefinition = directChild(reminder, "timerEventDefinition");
            if (timerDefinition == null) {
                throw WorkflowExceptions.validation("Reminder " + reminderId + " requires a Timer Event Definition");
            }
            removeTimerConfiguration(timerDefinition);
            Element timeDate = document.createElementNS(BPMN_NS, "bpmn:timeDate");
            timeDate.setTextContent(PlatformBpmn.reminderDate(reminderId));
            timerDefinition.appendChild(timeDate);

            Element reminderExtensions = extensionElements(document, reminder);
            appendExecutionListener(document, reminderExtensions, "start", "${reminderNotificationListener}");
            remindersByTask.computeIfAbsent(taskId, ignored -> new ArrayList<>()).add(reminderId);
        }

        remindersByTask.forEach((taskId, reminderIds) -> {
            Element task = findElement(document, "userTask", taskId);
            task.setAttributeNS(APP_NS, "app:reminderBoundaryIds", String.join(",", reminderIds));
            appendExecutionListener(document, extensionElements(document, task), "start", "${reminderStartListener}");
            appendExecutionListener(document, extensionElements(document, task), "end",
                    "${reminderCancellationListener}");
        });
    }

    /** Expand only executable XML; the saved authoring model remains unchanged. */
    private void expandReminderSeries(Document document) {
        NodeList nodes = document.getElementsByTagNameNS(BPMN_NS, "boundaryEvent");
        List<Element> originals = new ArrayList<>();
        for (int i = 0; i < nodes.getLength(); i++) originals.add((Element) nodes.item(i));
        for (Element reminder : originals) {
            if (!"SEND_REMINDER".equals(attribute(reminder, "action"))) continue;
            // Generated settings are server-owned, never accepted from authoring XML.
            reminder.removeAttributeNS(APP_NS, "reminderPhase");
            reminder.removeAttributeNS(APP_NS, "reminderSeriesId");
            String countText = attribute(reminder, "reminderMaxCount");
            if (countText == null || countText.isBlank()) continue;
            int count = positiveInt(countText, 1, 100, "Reminder count must be between 1 and 100");
            boolean seconds = secondsMode(reminder);
            int maximum = seconds ? 86400 : 10000;
            int first = positiveInt(attribute(reminder, seconds ? "reminderDelaySeconds" : "reminderBusinessDays"), 1, maximum, "Invalid initial reminder delay");
            int interval = positiveInt(attribute(reminder, seconds ? "reminderRepeatSeconds" : "reminderRepeatDays"), 1, maximum, "Invalid reminder repeat interval");
            String endAction = required(attribute(reminder, "reminderEndAction"), "Select an end-of-reminders action");
            if (!List.of("REJECT", "FINAL_THEN_REJECT").contains(endAction))
                throw WorkflowExceptions.validation("Unsupported end-of-reminders action");
            int last = Math.addExact(first, Math.multiplyExact(count - 1, interval));
            int deadline = Math.addExact(last, interval);
            if ("FINAL_THEN_REJECT".equals(endAction)) {
                int grace = positiveInt(attribute(reminder, seconds ? "reminderFinalSeconds" : "reminderFinalDays"), 1, maximum, "Invalid final reminder grace");
                addReminderOccurrence(document, reminder, "final", deadline, "FINAL");
                deadline = Math.addExact(deadline, grace);
            }
            if (deadline > maximum) throw WorkflowExceptions.validation("Total reminder horizon must not exceed " + maximum + (seconds ? " seconds" : " business days"));
            for (int n = 2; n <= count; n++)
                addReminderOccurrence(document, reminder, "repeat_" + n, first + (n - 1) * interval, "REGULAR");
            addReminderOccurrence(document, reminder, "deadline", deadline, "REJECT");
        }
    }

    private void addReminderOccurrence(Document document, Element original, String suffix, int days, String phase) {
        String id = original.getAttribute("id") + "__" + suffix;
        NodeList all = document.getElementsByTagName("*");
        for (int i = 0; i < all.getLength(); i++)
            if (id.equals(((Element) all.item(i)).getAttribute("id")))
                throw WorkflowExceptions.validation("Generated reminder id conflicts with existing element: " + id);
        Element copy = (Element) original.cloneNode(true);
        copy.setAttribute("id", id);
        if ("FINAL".equals(phase) && !attribute(original, "reminderFinalTemplateKey").isBlank()) {
            copy.setAttributeNS(APP_NS, "app:notificationTemplateKey", attribute(original, "reminderFinalTemplateKey"));
            copy.setAttributeNS(APP_NS, "app:notificationTemplateVersion", required(attribute(original, "reminderFinalTemplateVersion"), "Select an exact final reminder template version"));
        }
        copy.setAttribute("name", "REJECT".equals(phase) ? "Reminder deadline rejection" : "FINAL".equals(phase) ? "Final reminder" : "Recurring reminder");
        copy.setAttributeNS(APP_NS, "app:reminderBusinessDays", String.valueOf(days));
        if (secondsMode(original)) copy.setAttributeNS(APP_NS, "app:reminderDelaySeconds", String.valueOf(days));
        copy.setAttributeNS(APP_NS, "app:reminderSeriesId", original.getAttribute("id"));
        copy.setAttributeNS(APP_NS, "app:reminderPhase", phase);
        for (String name : List.of("incoming", "outgoing", "extensionElements")) {
            Element child;
            while ((child = directChild(copy, name)) != null) copy.removeChild(child);
        }
        String endId = id + "__end";
        String flowId = id + "__flow";
        Element outgoing = document.createElementNS(BPMN_NS, "bpmn:outgoing");
        outgoing.setTextContent(flowId);
        copy.insertBefore(outgoing, directChild(copy, "timerEventDefinition"));
        Element end = document.createElementNS(BPMN_NS, "bpmn:endEvent");
        end.setAttribute("id", endId);
        Element incoming = document.createElementNS(BPMN_NS, "bpmn:incoming");
        incoming.setTextContent(flowId);
        end.appendChild(incoming);
        if ("REJECT".equals(phase)) {
            Element terminate = document.createElementNS(BPMN_NS, "bpmn:terminateEventDefinition");
            terminate.setAttributeNS(FLOWABLE_NS, "flowable:terminateAll", "true");
            end.appendChild(terminate);
        }
        Element flow = document.createElementNS(BPMN_NS, "bpmn:sequenceFlow");
        flow.setAttribute("id", flowId);
        flow.setAttribute("sourceRef", id);
        flow.setAttribute("targetRef", endId);
        original.getParentNode().appendChild(copy);
        original.getParentNode().appendChild(end);
        original.getParentNode().appendChild(flow);
    }

    private boolean secondsMode(Element reminder) {
        if (!"true".equals(attribute(reminder, "reminderTesting"))) return false;
        if (!testSecondsEnabled) throw WorkflowExceptions.validation("Reminder seconds testing is disabled on this server");
        String seconds = attribute(reminder, "reminderDelaySeconds");
        if (seconds == null || seconds.isBlank()) return false;
        positiveInt(seconds, 1, 86400, "Testing delay must be 1 to 86400 seconds");
        return true;
    }

    private Element findElement(Document document, String localName, String id) {
        NodeList elements = document.getElementsByTagNameNS(BPMN_NS, localName);
        for (int index = 0; index < elements.getLength(); index++) {
            Element element = (Element) elements.item(index);
            if (id.equals(element.getAttribute("id"))) return element;
        }
        return null;
    }

    private Element directChild(Element parent, String localName) {
        NodeList children = parent.getChildNodes();
        for (int index = 0; index < children.getLength(); index++) {
            Node child = children.item(index);
            if (child instanceof Element element && BPMN_NS.equals(element.getNamespaceURI())
                    && localName.equals(element.getLocalName())) return element;
        }
        return null;
    }

    private void removeTimerConfiguration(Element timerDefinition) {
        List<Node> remove = new ArrayList<>();
        NodeList children = timerDefinition.getChildNodes();
        for (int index = 0; index < children.getLength(); index++) {
            Node child = children.item(index);
            if (child instanceof Element element && BPMN_NS.equals(element.getNamespaceURI())
                    && ("timeDate".equals(element.getLocalName()) || "timeDuration".equals(element.getLocalName())
                    || "timeCycle".equals(element.getLocalName()))) remove.add(child);
        }
        remove.forEach(timerDefinition::removeChild);
    }

    private void appendExecutionListener(Document document, Element extensions, String event,
                                         String delegateExpression) {
        Element listener = document.createElementNS(FLOWABLE_NS, "flowable:executionListener");
        listener.setAttribute("event", event);
        listener.setAttribute("delegateExpression", delegateExpression);
        extensions.appendChild(listener);
    }

    private long positiveLong(String value, String message) {
        try {
            long parsed = Long.parseLong(required(value, message));
            if (parsed < 1) throw new NumberFormatException();
            return parsed;
        } catch (NumberFormatException exception) {
            throw WorkflowExceptions.validation(message);
        }
    }

    private int positiveInt(String value, int minimum, int maximum, String message) {
        try {
            int parsed = Integer.parseInt(required(value, message));
            if (parsed < minimum || parsed > maximum) throw new NumberFormatException();
            return parsed;
        } catch (NumberFormatException exception) {
            throw WorkflowExceptions.validation(message);
        }
    }

    private void validTime(String value, String message) {
        try {
            LocalTime.parse(required(value, message));
        } catch (DateTimeParseException exception) {
            throw WorkflowExceptions.validation(message);
        }
    }

    /** {@code externalTopic} names the work; input/output variables are explicit boundary declarations. */
    private void validateExternalTask(Element element) {
        String label = "External task " + element.getAttribute("id");
        String topic = attribute(element, "externalTopic");
        if (topic == null || !EXTERNAL_TOPIC.matcher(topic.strip()).matches()) {
            throw WorkflowExceptions.validation(label
                    + " requires a topic of lower-case dot-separated words, such as pif.send-order");
        }
        String inputs = attribute(element, "externalInputVariables");
        if (inputs != null && !inputs.isBlank()) {
            for (String name : inputs.split(",")) {
                if (!VARIABLE_NAME.matcher(name.strip()).matches()) {
                    throw WorkflowExceptions.validation(label + " has an invalid input variable name: " + name.strip());
                }
            }
        }
        String outputs = attribute(element, "externalOutputVariables");
        if (outputs == null || outputs.isBlank()) {
            throw WorkflowExceptions.validation(label + " requires declared externalOutputVariables");
        }
        for (String name : outputs.split(",")) {
            if (!VARIABLE_NAME.matcher(name.strip()).matches()
                    || java.util.Set.of("caseId", "caseNumber", "requestType", "workflowInstanceId", "caseSource", "caseApplication",
                    "workflowStatus", "businessStatus", "externalTaskRequestId").contains(name.strip())) {
                throw WorkflowExceptions.validation(label + " has an invalid or reserved output variable name: " + name.strip());
            }
        }
    }

    private void validateNotification(Element element, String label) {
        required(attribute(element, "notificationTemplateKey"),
                label + " requires a shared notification template");
        positiveInt(attribute(element, "notificationTemplateVersion"), 1, Integer.MAX_VALUE,
                label + " requires a published notification template version");
        if ((attribute(element, "notificationTo") == null || attribute(element, "notificationTo").isBlank())
                && (attribute(element, "notificationGroups") == null
                || attribute(element, "notificationGroups").isBlank())) {
            throw WorkflowExceptions.validation(label + " requires a recipient email or recipient group");
        }
    }

    private List<VariableMapping> mappings(String json, String activityType, String elementId, String direction) throws Exception {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        List<VariableMapping> mappings = objectMapper.readValue(json, new TypeReference<>() { });
        for (VariableMapping mapping : mappings) {
            if (mapping.source() == null || mapping.source().isBlank()
                    || mapping.target() == null || mapping.target().isBlank()) {
                throw WorkflowExceptions.validation(activityType + " " + elementId + " has an invalid " + direction + " mapping");
            }
        }
        return List.copyOf(mappings);
    }

    private Element extensionElements(Document document, Element owner) {
        NodeList existing = owner.getElementsByTagNameNS(BPMN_NS, "extensionElements");
        if (existing.getLength() > 0 && existing.item(0).getParentNode() == owner) {
            return (Element) existing.item(0);
        }
        Element created = document.createElementNS(BPMN_NS, "bpmn:extensionElements");
        Node first = owner.getFirstChild();
        if (first == null) {
            owner.appendChild(created);
        } else {
            owner.insertBefore(created, first);
        }
        return created;
    }

    private void removeGeneratedMappings(Element extensionElements) {
        List<Node> remove = new ArrayList<>();
        NodeList children = extensionElements.getChildNodes();
        for (int index = 0; index < children.getLength(); index++) {
            Node child = children.item(index);
            if (FLOWABLE_NS.equals(child.getNamespaceURI())
                    && ("in".equals(child.getLocalName()) || "out".equals(child.getLocalName()))) {
                remove.add(child);
            }
        }
        remove.forEach(extensionElements::removeChild);
    }

    private void appendMapping(Document document, Element extensionElements, String name, VariableMapping mapping) {
        Element element = document.createElementNS(FLOWABLE_NS, "flowable:" + name);
        element.setAttribute("source", mapping.source());
        element.setAttribute("target", mapping.target());
        extensionElements.appendChild(element);
    }

    private String attribute(Element element, String localName) {
        String value = element.getAttributeNS(APP_NS, localName);
        if (value == null || value.isBlank()) {
            value = element.getAttribute("app:" + localName);
        }
        return value;
    }

    private UUID parseUuid(String value, String elementId) {
        try {
            return UUID.fromString(required(value, "%s %s has no selected workflow".formatted(reusableFlow, elementId)));
        } catch (IllegalArgumentException exception) {
            throw WorkflowExceptions.validation("%s %s has an invalid workflow selection".formatted(reusableFlow, elementId));
        }
    }

    private int parseVersion(String value, String elementId) {
        try {
            int version = Integer.parseInt(required(value, "%s %s has no selected version".formatted(reusableFlow, elementId)));
            if (version < 1) {
                throw new NumberFormatException();
            }
            return version;
        } catch (NumberFormatException exception) {
            throw WorkflowExceptions.validation("%s %s has an invalid workflow version".formatted(reusableFlow, elementId));
        }
    }

    private String required(String value, String message) {
        if (value == null || value.isBlank()) {
            throw WorkflowExceptions.validation(message);
        }
        return value;
    }

    String write(Document document) throws Exception {
        TransformerFactory factory = TransformerFactory.newInstance();
        factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
        factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_STYLESHEET, "");
        var transformer = factory.newTransformer();
        transformer.setOutputProperty(OutputKeys.ENCODING, "UTF-8");
        transformer.setOutputProperty(OutputKeys.INDENT, "yes");
        StringWriter output = new StringWriter();
        transformer.transform(new DOMSource(document), new StreamResult(output));
        return output.toString();
    }
}
