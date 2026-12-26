package com.uobkh.workflowplatform.acceptance;

import com.uobkh.workflowplatform.decisiondefinition.api.CreateDecisionRequest;
import com.uobkh.workflowplatform.decisiondefinition.api.SaveDecisionDraftRequest;
import com.uobkh.workflowplatform.decisiondefinition.application.DecisionDefinitionService;
import com.uobkh.workflowplatform.definitionaudit.DefinitionAuditType;
import com.uobkh.workflowplatform.definitionaudit.application.DefinitionAuditService;
import com.uobkh.workflowplatform.workflowdefinition.api.CreateWorkflowRequest;
import com.uobkh.workflowplatform.workflowdefinition.api.SaveDraftRequest;
import com.uobkh.workflowplatform.workflowdefinition.api.UpdateWorkflowRequest;
import com.uobkh.workflowplatform.workflowdefinition.application.WorkflowDefinitionService;
import com.uobkh.workflowplatform.workflowdefinition.domain.WorkflowType;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("test")
class DefinitionAuditAcceptanceTest {

    @Autowired
    private WorkflowDefinitionService workflows;

    @Autowired
    private DecisionDefinitionService decisions;

    @Autowired
    private DefinitionAuditService audit;

    @Test
    void createsNameBasedStableUniqueKeysAndValidBlankBpmn() throws Exception {
        for (String name : java.util.List.of("Notification flow", "123 Review & Sign-off", "Caf\u00e9 Approval", "\u5ba2\u6237\u5ba1\u6279", "!?!", "Very long workflow ".repeat(10))) {
            var created = workflows.create(new CreateWorkflowRequest(name, null, WorkflowType.MAIN, null), "author");
            String key = created.definition().key();
            assertThat(key).matches("[A-Za-z][A-Za-z0-9_-]*");
            assertThat(key.length()).isLessThanOrEqualTo(120);
            assertThat(created.draft().bpmnXml()).contains("id=\"" + key + "\"");
            var xml = javax.xml.parsers.DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(
                    new java.io.ByteArrayInputStream(created.draft().bpmnXml().getBytes(java.nio.charset.StandardCharsets.UTF_8)));
            assertThat(xml.getElementsByTagName("bpmn:process").item(0).getAttributes().getNamedItem("id").getNodeValue())
                    .isEqualTo(key);
            var duplicate = workflows.create(new CreateWorkflowRequest(name, null, WorkflowType.REUSABLE, null), "author");
            assertThat(duplicate.definition().key()).isNotEqualTo(key);
            workflows.update(created.definition().id(), new UpdateWorkflowRequest("Renamed workflow", null), "editor");
            assertThat(workflows.get(created.definition().id()).definition().key()).isEqualTo(key);
        }
        var readable = workflows.create(new CreateWorkflowRequest("Notification flow", null, WorkflowType.MAIN, null), "author");
        assertThat(readable.definition().key()).startsWith("notification_flow_");
    }

    @Test
    void recordsWorkflowLifecycleAndReturnsExactHistoricalVersion() {
        var created = workflows.create(new CreateWorkflowRequest(
                "Audited Workflow", "auditedWorkflow", WorkflowType.REUSABLE, null), "workflow-author");
        var saved = workflows.saveDraft(created.definition().id(), new SaveDraftRequest(
                BpmnFixtures.reusableUserTask("auditedWorkflow", "Approval"), created.draft().lockVersion()),
                "workflow-author");
        workflows.publish(created.definition().id(), "workflow-publisher");
        workflows.createDraft(created.definition().id(), "workflow-editor");

        var historical = workflows.versionResponse(created.definition().id(), 1);
        var history = audit.history(DefinitionAuditType.WORKFLOW, created.definition().id(), 0, 25);

        assertThat(historical.status().name()).isEqualTo("PUBLISHED");
        assertThat(historical.bpmnXml()).isEqualTo(saved.bpmnXml());
        assertThat(history.items()).extracting(event -> event.action())
                .containsExactly("DRAFT_CREATED", "PUBLISHED", "DRAFT_SAVED", "CREATED");
        assertThat(history.items()).allSatisfy(event ->
                assertThat(event.details().toString()).doesNotContain("<?xml"));
        assertThat(history.items().stream()
                .filter(event -> event.action().equals("DRAFT_SAVED"))
                .findFirst().orElseThrow().details())
                .containsKey("contentSha256");
    }

    @Test
    void recordsDecisionLifecycleAndReturnsExactHistoricalVersion() {
        var created = decisions.create(new CreateDecisionRequest(
                "Audited Decision", "auditedDecision", null), "decision-author");
        var saved = decisions.saveDraft(created.definition().id(), new SaveDecisionDraftRequest(
                DmnFixtures.approvalRouting(), created.draft().lockVersion()), "decision-author");
        decisions.publish(created.definition().id(), "decision-publisher");
        decisions.createDraft(created.definition().id(), "decision-editor");

        var historical = decisions.versionResponse(created.definition().id(), 1);
        var history = audit.history(DefinitionAuditType.DECISION, created.definition().id(), 0, 25);

        assertThat(historical.status().name()).isEqualTo("PUBLISHED");
        assertThat(historical.dmnXml()).isEqualTo(saved.dmnXml());
        assertThat(history.items()).extracting(event -> event.action())
                .containsExactly("DRAFT_CREATED", "PUBLISHED", "DRAFT_SAVED", "CREATED");
        assertThat(history.items()).allSatisfy(event ->
                assertThat(event.details().toString()).doesNotContain("<?xml"));
    }

    @Test
    void retainsAuditAfterDraftOnlyDefinitionIsDeleted() {
        var created = workflows.create(new CreateWorkflowRequest(
                "Deleted Audited Workflow", "deletedAuditedWorkflow", WorkflowType.MAIN, null), "creator");
        workflows.delete(created.definition().id(), "deleter");

        var history = audit.history(DefinitionAuditType.WORKFLOW, created.definition().id(), 0, 25);

        assertThat(history.items()).extracting(event -> event.action())
                .containsExactly("DELETED", "CREATED");
        assertThat(history.items().getFirst().actor()).isEqualTo("deleter");
    }
}
