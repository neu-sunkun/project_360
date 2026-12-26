package com.uobkh.workflowplatform.workflowdefinition;

import com.uobkh.workflowplatform.workflowdefinition.application.WorkflowBpmnService;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class WorkflowBpmnServiceUserTaskTest {

    @Test
    void preservesDynamicAssigneeAndCandidateGroupExpressionsForFlowable() {
        WorkflowBpmnService service = new WorkflowBpmnService(null, null, null);
        String bpmn = """
                <?xml version="1.0" encoding="UTF-8"?>
                <bpmn:definitions xmlns:bpmn="http://www.omg.org/spec/BPMN/20100524/MODEL"
                  xmlns:app="https://uobkh.example/workflow-platform/bpmn"
                  xmlns:flowable="http://flowable.org/bpmn"
                  id="Definitions_dynamic" targetNamespace="https://uobkh.example/workflow-platform">
                  <bpmn:process id="dynamicApproval" isExecutable="true">
                    <bpmn:startEvent id="start"><bpmn:outgoing>toTask</bpmn:outgoing></bpmn:startEvent>
                    <bpmn:userTask id="approval" name="Approval" app:assignee="${approverUser}" app:candidateGroup="${approverGroup}">
                      <bpmn:incoming>toTask</bpmn:incoming><bpmn:outgoing>toEnd</bpmn:outgoing>
                    </bpmn:userTask>
                    <bpmn:endEvent id="end"><bpmn:incoming>toEnd</bpmn:incoming></bpmn:endEvent>
                    <bpmn:sequenceFlow id="toTask" sourceRef="start" targetRef="approval" />
                    <bpmn:sequenceFlow id="toEnd" sourceRef="approval" targetRef="end" />
                  </bpmn:process>
                </bpmn:definitions>
                """;

        String executable = service.prepareForDeployment(bpmn).executableXml();

        assertThat(executable)
                .contains("flowable:assignee=\"${approverUser}\"")
                .contains("flowable:candidateGroups=\"${approverGroup}\"");
    }
}
