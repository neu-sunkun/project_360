package com.uobkh.workflowplatform.workflowdefinition;

import com.uobkh.workflowplatform.workflowdefinition.application.ReusableOverrides;
import org.flowable.bpmn.model.CallActivity;
import org.flowable.bpmn.model.ExtensionAttribute;
import org.flowable.engine.delegate.DelegateExecution;
import org.junit.jupiter.api.Test;
import java.util.Map;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class ReusableOverridesTest {
    @Test void votingAssignmentCannotBeOverriddenByAParent() throws Exception {
        var document=javax.xml.parsers.DocumentBuilderFactory.newInstance(); document.setNamespaceAware(true);
        var element=document.newDocumentBuilder().parse(new java.io.ByteArrayInputStream(("<bpmn:userTask xmlns:bpmn=\"http://www.omg.org/spec/BPMN/20100524/MODEL\" xmlns:app=\""+ReusableOverrides.APP_NS+"\" app:approvalMode=\"GROUP_VOTING\"/>").getBytes(java.nio.charset.StandardCharsets.UTF_8))).getDocumentElement();
        assertThat(ReusableOverrides.properties(element)).doesNotContain("assignee","candidateGroup","approvalGroupId","approvalsRequired","rejectionsRequired");
    }
    @Test
    void resolvesOnlyParentVariablesAndOmitsMissingValues() {
        CallActivity call = new CallActivity();
        for (String name : java.util.List.of("reusableWorkflowId", "reusableWorkflowVersion", "inputMappings")) {
            ExtensionAttribute metadata = new ExtensionAttribute();
            metadata.setNamespace(ReusableOverrides.APP_NS); metadata.setName(name); metadata.setValue("fixture");
            call.addAttribute(metadata);
        }
        ExtensionAttribute attribute = new ExtensionAttribute();
        attribute.setNamespace(ReusableOverrides.APP_NS); attribute.setName("elementOverrides");
        attribute.setValue("""
                [{"elementId":"task","property":"name","value":"${label}"},
                 {"elementId":"task","property":"assignee","value":"${missing}"},
                 {"elementId":"end","property":"name","value":"Completed"}]
                """);
        call.addAttribute(attribute);
        DelegateExecution execution = mock(DelegateExecution.class);
        when(execution.getCurrentFlowElement()).thenReturn(call);
        when(execution.getVariable("label")).thenReturn("Credit review");
        var values = new ReusableOverrides().forCall(execution);
        assertThat(values).containsEntry("task", Map.of("name", "Credit review"));
        when(execution.getVariable("label")).thenReturn("Changed later");
        assertThat(values.get("task").get("name")).isEqualTo("Credit review");
        assertThat(ReusableOverrides.value(values, "task", "assignee", "default")).isEqualTo("default");
        assertThatThrownBy(() -> ReusableOverrides.validateValue("name", "${execution.setVariable('x', true)}"))
                .hasMessageContaining("one parent variable");
    }

    @Test
    void templateMappingValuesCanContainProcessExpressions() {
        ReusableOverrides.validateValue("notificationDataMappings", "[{\"source\":\"${caseNumber}\",\"target\":\"caseNumber\"}]");
        assertThatThrownBy(() -> ReusableOverrides.validateValue("reminderRepeatSeconds", "0")).hasMessageContaining("Invalid");
    }
}
