package com.uobkh.workflowplatform.acceptance;

import com.uobkh.workflowplatform.workflowdefinition.api.CopyWorkflowRequest;
import com.uobkh.workflowplatform.workflowdefinition.api.CreateWorkflowRequest;
import com.uobkh.workflowplatform.workflowdefinition.api.SaveDraftRequest;
import com.uobkh.workflowplatform.workflowdefinition.application.WorkflowDefinitionService;
import com.uobkh.workflowplatform.workflowdefinition.domain.WorkflowStatus;
import com.uobkh.workflowplatform.workflowdefinition.domain.WorkflowType;
import com.uobkh.workflowplatform.workflowdefinition.domain.WorkflowVersionStatus;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("test")
class WorkflowCopyAcceptanceTest {

    @Autowired
    private WorkflowDefinitionService workflows;

    @Test
    void copiesTheCurrentMainDraftIntoAnIndependentVersionOneDraft() {
        var source = workflows.create(new CreateWorkflowRequest(
                "Copy Source Main", "copySourceMain", WorkflowType.MAIN, "Copied description"), "author");
        String sourceXml = BpmnFixtures.reusableUserTask("copySourceMain", "Review copied request");
        workflows.saveDraft(source.definition().id(), new SaveDraftRequest(sourceXml, source.draft().lockVersion()));

        var copy = workflows.copy(source.definition().id(), new CopyWorkflowRequest("  Main copy and review  "), "copy-user");

        assertThat(copy.definition().id()).isNotEqualTo(source.definition().id());
        assertThat(copy.definition().name()).isEqualTo("Main copy and review");
        assertThat(copy.definition().key()).startsWith("copySourceMainCopy").hasSizeLessThanOrEqualTo(120);
        assertThat(copy.definition().description()).isEqualTo("Copied description");
        assertThat(copy.definition().workflowType()).isEqualTo(WorkflowType.MAIN);
        assertThat(copy.definition().status()).isEqualTo(WorkflowStatus.DRAFT);
        assertThat(copy.definition().latestDraftVersion()).isEqualTo(1);
        assertThat(copy.definition().latestPublishedVersion()).isNull();
        assertThat(copy.draft().version()).isEqualTo(1);
        assertThat(copy.draft().status()).isEqualTo(WorkflowVersionStatus.DRAFT);
        assertThat(copy.draft().bpmnXml())
                .contains("id=\"" + copy.definition().key() + "\"")
                .contains("name=\"Main copy and review\"")
                .contains("Review copied request")
                .doesNotContain("id=\"copySourceMain\"");
        assertThat(workflows.get(source.definition().id()).draft().bpmnXml()).isEqualTo(sourceXml);
    }

    @Test
    void copiesTheLatestPublishedReusableWorkflowWhenNoDraftExists() {
        var source = workflows.create(new CreateWorkflowRequest(
                "Copy Source Reusable", "copySourceReusable", WorkflowType.REUSABLE, null), "author");
        workflows.saveDraft(source.definition().id(), new SaveDraftRequest(
                BpmnFixtures.reusableUserTask("copySourceReusable", "Reusable copied approval"),
                source.draft().lockVersion()));
        workflows.publish(source.definition().id(), "publisher");

        var copy = workflows.copy(source.definition().id(), new CopyWorkflowRequest("Reusable approval copy"), "copy-user");

        assertThat(copy.definition().workflowType()).isEqualTo(WorkflowType.REUSABLE);
        assertThat(copy.definition().status()).isEqualTo(WorkflowStatus.DRAFT);
        assertThat(copy.definition().latestDraftVersion()).isEqualTo(1);
        assertThat(copy.definition().latestPublishedVersion()).isNull();
        assertThat(copy.draft().bpmnXml())
                .contains("id=\"" + copy.definition().key() + "\"")
                .contains("Reusable copied approval");

        var publishedCopy = workflows.publish(copy.definition().id(), "publisher");
        assertThat(publishedCopy.status()).isEqualTo(WorkflowVersionStatus.PUBLISHED);
        assertThat(publishedCopy.flowableProcessDefinitionId()).isNotBlank();
    }
}
