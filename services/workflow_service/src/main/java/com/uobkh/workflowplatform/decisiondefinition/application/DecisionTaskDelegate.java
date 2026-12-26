package com.uobkh.workflowplatform.decisiondefinition.application;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.uobkh.workflowplatform.common.api.ApiException;
import com.uobkh.workflowplatform.decisiondefinition.infrastructure.DecisionDefinitionRepository;
import com.uobkh.workflowplatform.workflowdefinition.application.VariableMapping;
import org.flowable.dmn.api.DmnDecisionService;
import org.flowable.engine.delegate.DelegateExecution;
import org.flowable.engine.delegate.JavaDelegate;
import org.springframework.stereotype.Component;
import org.springframework.http.HttpStatus;

import java.util.*;

@Component("decisionTaskDelegate")
public class DecisionTaskDelegate implements JavaDelegate {
    private static final String APP_NS = "https://uobkh.example/workflow-platform/bpmn";
    private final DecisionUserOutputs userOutputs;
    private final DmnDecisionService decisionService;
    private final DecisionDefinitionRepository definitions;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public DecisionTaskDelegate(DmnDecisionService decisionService, DecisionUserOutputs userOutputs,
                                DecisionDefinitionRepository definitions) {
        this.userOutputs = userOutputs;
        this.decisionService = decisionService;
        this.definitions = definitions;
    }

    @Override
    public void execute(DelegateExecution execution) {
        var element = execution.getCurrentFlowElement();
        String decisionKey = element.getAttributeValue(APP_NS, "decisionExecutableKey");
        List<VariableMapping> inputs = mappings(element.getAttributeValue(APP_NS, "inputMappings"));
        List<VariableMapping> outputs = mappings(element.getAttributeValue(APP_NS, "outputMappings"));
        Map<String, Object> decisionInputs = new LinkedHashMap<>();
        List<String> missingVariables = new ArrayList<>();
        for (VariableMapping mapping : inputs) {
            String variable = variableName(mapping.source());
            decisionInputs.put(mapping.target(), execution.getVariable(variable));
            if (!execution.hasVariable(variable)) missingVariables.add(variable);
        }
        var audit = decisionService.createExecuteDecisionBuilder().decisionKey(decisionKey)
                .variables(decisionInputs).instanceId(execution.getProcessInstanceId()).executionId(execution.getId())
                .activityId(execution.getCurrentActivityId()).scopeType("bpmn").executeDecisionWithAuditTrail();
        var results = audit.getDecisionResult();
        boolean matched = audit.getRuleExecutions() != null && audit.getRuleExecutions().values().stream()
                .anyMatch(rule -> Boolean.TRUE.equals(rule.isValid()));
        if (Boolean.TRUE.equals(audit.isFailed()) || !matched || (results != null && results.size() > 1)) {
            String decisionName = "selected decision";
            String definitionId = element.getAttributeValue(APP_NS, "decisionDefinitionId");
            if (definitionId != null) {
                decisionName = definitions.findById(UUID.fromString(definitionId))
                        .map(definition -> definition.getName()).orElse(decisionName);
            }
            String step = element.getName() == null || element.getName().isBlank()
                    ? execution.getCurrentActivityId() : element.getName().trim();
            String version = element.getAttributeValue(APP_NS, "decisionVersion");
            boolean failed = Boolean.TRUE.equals(audit.isFailed());
            boolean multiple = results != null && results.size() > 1;
            String reason = failed ? "Could not evaluate decision '" : multiple
                    ? "More than one result was returned by decision '" : "No rule matched decision '";
            throw new ApiException(HttpStatus.BAD_REQUEST, failed ? "DECISION_EVALUATION_FAILED"
                    : multiple ? "DECISION_MULTIPLE_RESULTS" : "DECISION_NO_MATCH",
                    reason + decisionName + "'" + (version == null ? "" : " version " + version)
                            + " at workflow step '" + step + "'."
                            + (missingVariables.isEmpty() ? "" : " Missing workflow variables: " + String.join(", ", missingVariables) + ".")
                            + " Check the decision input mappings and rule conditions before retrying.");
        }
        Map<String, Object> result = results == null || results.isEmpty() ? new LinkedHashMap<>() : results.getFirst();
        result = userOutputs.enrich(decisionKey, result);
        for (VariableMapping mapping : outputs) {
            execution.setVariable(mapping.target(), result.get(mapping.source()));
        }
    }

    private List<VariableMapping> mappings(String json) {
        try {
            return objectMapper.readValue(json, new TypeReference<>() { });
        } catch (Exception exception) {
            throw new IllegalArgumentException("Invalid Business Rule Task variable mappings", exception);
        }
    }

    private String variableName(String source) {
        String value = source.trim();
        return value.startsWith("${") && value.endsWith("}") ? value.substring(2, value.length() - 1).trim() : value;
    }
}
