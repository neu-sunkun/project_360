package com.uobkh.workflowplatform.acceptance;

import com.uobkh.workflowplatform.decisiondefinition.api.*;
import com.uobkh.workflowplatform.decisiondefinition.application.DecisionDefinitionService;
import com.uobkh.workflowplatform.workflowdefinition.api.*;
import com.uobkh.workflowplatform.workflowdefinition.application.WorkflowDefinitionService;
import com.uobkh.workflowplatform.workflowdefinition.domain.WorkflowType;
import com.uobkh.workflowplatform.workflowexecution.api.StartProcessRequest;
import com.uobkh.workflowplatform.workflowexecution.application.WorkflowExecutionService;
import com.uobkh.workflowplatform.workflowtask.application.WorkflowTaskService;
import org.flowable.engine.TaskService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import java.util.Map;
import java.util.UUID;
import static org.assertj.core.api.Assertions.*;

@SpringBootTest(properties = {"user-directory.provider=local", "spring.datasource.url=jdbc:h2:mem:directory;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1"})
@ActiveProfiles("test")
class DirectoryDmnAcceptanceTest {
    @Autowired DecisionDefinitionService decisions;
    @Autowired WorkflowDefinitionService workflows;
    @Autowired WorkflowExecutionService executions;
    @Autowired WorkflowTaskService workflowTasks;
    @Autowired TaskService taskService;
    @Autowired JdbcClient jdbc;

    @Test void selectsPinnedUserAssignsTaskAndQueuesEmailWithExplicitMappings() {
        String key = "directory_" + UUID.randomUUID().toString().replace("-", "");
        var decision = decisions.create(new CreateDecisionRequest("Directory routing", key, null), "test");
        decisions.saveDraft(decision.definition().id(), new SaveDecisionDraftRequest(dmn("local-alice"), decision.draft().lockVersion()));
        assertThat(decisions.validate(decision.definition().id()).valid()).isTrue();
        decisions.publish(decision.definition().id(), "test");
        assertThat(decisions.evaluate(new EvaluateDecisionRequest(key, 1, Map.of("amount", 12))).outputs())
                .containsEntry("approverUser", "local-alice").containsEntry("approverName", "Alice Tan")
                .containsEntry("approverEmail", "alice@example.com");
        // A later draft/version must not affect the original workflow's pin.
        var draft = decisions.createDraft(decision.definition().id(), "test");
        decisions.saveDraft(decision.definition().id(), new SaveDecisionDraftRequest(dmn("local-bob"), draft.lockVersion()));
        decisions.publish(decision.definition().id(), "test");
        var workflow = workflows.create(new CreateWorkflowRequest("Directory workflow", key, WorkflowType.MAIN, null), "test");
        workflows.saveDraft(workflow.definition().id(), new SaveDraftRequest(bpmn(key, decision.definition().id()), workflow.draft().lockVersion()));
        workflows.publish(workflow.definition().id(), "test");
        var instance = executions.start(new StartProcessRequest(key, 1, key, Map.of("amount", 12)));
        assertThat(executions.get(instance.processInstanceId()).variables())
                .containsEntry("approverUser", "local-alice").containsEntry("approverEmail", "alice@example.com");
        var task = taskService.createTaskQuery().processInstanceId(instance.processInstanceId()).singleResult();
        assertThat(task.getAssignee()).isEqualTo("local-alice");
        assertThat(jdbc.sql("select payload from application.notification_outbox where aggregate_id = :id")
                .param("id", instance.processInstanceId()).query(String.class).single())
                .contains("alice@example.com", "Alice Tan").doesNotContain("bob@example.com");
        assertThatThrownBy(() -> workflowTasks.assign(task.getId(), "local-bob", "test", null))
                .hasMessageContaining("selected by the workflow");
        workflowTasks.complete(task.getId(), Map.of("approved", true), "test", null);
        assertThat(executions.get(instance.processInstanceId()).status()).isEqualTo("COMPLETED");
    }

    @Test void rejectsMissingEmailUnknownUsersAndCompanionNameCollisionsAtPublication() {
        for (String id : new String[]{"local-no-email", "local-disabled", "local-missing"}) {
            String key = "invalid_" + UUID.randomUUID().toString().replace("-", "");
            var decision = decisions.create(new CreateDecisionRequest("Invalid user", key, null), "test");
            decisions.saveDraft(decision.definition().id(), new SaveDecisionDraftRequest(dmn(id), decision.draft().lockVersion()));
            assertThat(decisions.validate(decision.definition().id()).valid()).isFalse();
            assertThatThrownBy(() -> decisions.publish(decision.definition().id(), "test")).isInstanceOf(RuntimeException.class);
        }
    }

    @Test void publishesAndEvaluatesClearedAndInitiallyBlankUserOutputs() {
        for (String expression : new String[]{"null", ""}) {
            String key = "optional_" + UUID.randomUUID().toString().replace("-", "");
            var decision = decisions.create(new CreateDecisionRequest("Optional approver", key, null), "test");
            String xml = dmn("local-alice").replace("<text>" + (char) 34 + "local-alice" + (char) 34 + "</text>", "<text>" + expression + "</text>");
            decisions.saveDraft(decision.definition().id(), new SaveDecisionDraftRequest(xml, decision.draft().lockVersion()));
            assertThat(decisions.validate(decision.definition().id()).valid()).isTrue();
            decisions.publish(decision.definition().id(), "test");
            var outputs = decisions.evaluate(new EvaluateDecisionRequest(key, 1, Map.of("amount", 12))).outputs();
            assertThat(outputs.get("approverUser")).isNull();
            assertThat(outputs).containsEntry("approverName", null).containsEntry("approverEmail", null);
        }
    }

    @Test void generatesConsistentNameBasedDecisionKeysWithoutManualInput() {
        String[] names = {"Approval Routing", "Approval Routing", "  Credit & Risk  ", "123 Review", "批准", "Émail Routing", "A".repeat(200)};
        String[] bases = {"approval_routing", "approval_routing", "credit_risk", "decision_123_review", "decision", "email_routing", "a".repeat(87)};
        java.util.Set<String> keys = new java.util.HashSet<>();
        for (int i = 0; i < names.length; i++) {
            var created = decisions.create(new CreateDecisionRequest(names[i], null, null), "test");
            String key = created.definition().key();
            assertThat(key).isEqualTo(bases[i] + "_" + created.definition().id().toString().replace("-", ""));
            assertThat(key).hasSizeLessThanOrEqualTo(120).matches("[a-z][a-z0-9_]*");
            assertThat(keys.add(key)).isTrue();
            assertThat(created.draft().dmnXml()).contains(key);
            assertThat(decisions.get(created.definition().id()).definition().key()).isEqualTo(key);
        }
    }

    @Test void executesPinnedMixedApproverOutputsWithoutChangingSavedNullExpressions() {
        for (String empty : new String[]{"null", ""}) {
            String key = "mixed_" + UUID.randomUUID().toString().replace("-", "");
            var decision = decisions.create(new CreateDecisionRequest("Mixed approvers", key, null), "test");
            String xml = dmn("local-alice")
                    .replace("<rule id=\"rule\">", "<output id=\"unused\" name=\"creditUser\" typeRef=\"string\" directory:userSelection=\"directory\"/><rule id=\"rule\">")
                    .replace("</outputEntry></rule>", "</outputEntry><outputEntry id=\"unusedEntry\"><text>" + empty + "</text></outputEntry></rule>");
            decisions.saveDraft(decision.definition().id(), new SaveDecisionDraftRequest(xml, decision.draft().lockVersion()));
            decisions.publish(decision.definition().id(), "test");
            var evaluated = decisions.evaluate(new EvaluateDecisionRequest(key, 1, Map.of("amount", 30001))).outputs();
            assertThat(evaluated).containsEntry("approverUser", "local-alice")
                    .containsEntry("creditUser", null).containsEntry("creditName", null).containsEntry("creditEmail", null);
            var workflow = workflows.create(new CreateWorkflowRequest("Mixed approvers", key, WorkflowType.MAIN, null), "test");
            String bpmn = bpmn(key, decision.definition().id()).replace(
                    "{\"source\":\"approverEmail\",\"target\":\"approverEmail\"}]",
                    "{\"source\":\"approverEmail\",\"target\":\"approverEmail\"},{\"source\":\"creditUser\",\"target\":\"unusedApprover\"}]");
            workflows.saveDraft(workflow.definition().id(), new SaveDraftRequest(bpmn, workflow.draft().lockVersion()));
            workflows.publish(workflow.definition().id(), "test");
            var instance = executions.start(new StartProcessRequest(key, 1, key, Map.of("amount", 30001)));
            assertThat(executions.get(instance.processInstanceId()).variables())
                    .containsEntry("approverUser", "local-alice").containsEntry("unusedApprover", null);
            var task = taskService.createTaskQuery().processInstanceId(instance.processInstanceId()).singleResult();
            assertThat(task.getAssignee()).isEqualTo("local-alice");
            workflowTasks.complete(task.getId(), Map.of("approved", true), "test", null);
            assertThat(decisions.versionResponse(decision.definition().id(), 1).dmnXml()).isEqualTo(xml);
        }
    }

    static String dmn(String user) {
        return """
            <definitions xmlns="https://www.omg.org/spec/DMN/20191111/MODEL/" xmlns:directory="https://uobkh.example/workflow-platform/dmn" id="defs" name="Users" namespace="test">
              <decision id="routing" name="Users"><decisionTable id="table" hitPolicy="FIRST">
                <input id="input" label="Amount"><inputExpression id="expr" typeRef="number"><text>amount</text></inputExpression></input>
                <output id="output" name="approverUser" label="Approver" typeRef="string" directory:userSelection="directory"/>
                <rule id="rule"><inputEntry id="in"><text>-</text></inputEntry><outputEntry id="out"><text>"%s"</text></outputEntry></rule>
              </decisionTable></decision>
            </definitions>
            """.formatted(user);
    }
    static String bpmn(String key, UUID decisionId) {
        return """
            <bpmn:definitions xmlns:bpmn="http://www.omg.org/spec/BPMN/20100524/MODEL" xmlns:app="https://uobkh.example/workflow-platform/bpmn" targetNamespace="test">
              <bpmn:process id="%s" isExecutable="true">
                <bpmn:startEvent id="start"/><bpmn:sequenceFlow id="a" sourceRef="start" targetRef="route"/>
                <bpmn:businessRuleTask id="route" name="Select approver" app:decisionDefinitionId="%s" app:decisionVersion="1"
                  app:inputMappings='[{"source":"amount","target":"amount"}]'
                  app:outputMappings='[{"source":"approverUser","target":"approverUser"},{"source":"approverName","target":"approverName"},{"source":"approverEmail","target":"approverEmail"}]'/>
                <bpmn:sequenceFlow id="b" sourceRef="route" targetRef="notify"/>
                <bpmn:serviceTask id="notify" name="Notify approver" app:activityType="INTERNAL" app:action="SEND_NOTIFICATION" app:notificationTemplateKey="workflow.directory-test" app:notificationTemplateVersion="1"
                  app:notificationTo="${approverEmail}" app:notificationRecipientName="${approverName}" app:notificationDataMappings='[{"source":"${approverName}","target":"name"}]'/>
                <bpmn:sequenceFlow id="c" sourceRef="notify" targetRef="approve"/>
                <bpmn:userTask id="approve" name="Review application" app:completionAction="APPROVAL" app:assignee="${approverUser}"/>
                <bpmn:sequenceFlow id="d" sourceRef="approve" targetRef="end"/><bpmn:endEvent id="end"/>
              </bpmn:process>
            </bpmn:definitions>
            """.formatted(key, decisionId);
    }
}
