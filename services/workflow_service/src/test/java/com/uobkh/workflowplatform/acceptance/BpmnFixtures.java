package com.uobkh.workflowplatform.acceptance;

import java.util.UUID;

final class BpmnFixtures {

    private BpmnFixtures() {
    }

    static String reusableUserTask(String key, String taskName) {
        return definitions(key, """
                <bpmn:startEvent id="start">
                  <bpmn:outgoing>toTask</bpmn:outgoing>
                </bpmn:startEvent>
                <bpmn:userTask id="approvalTask" name="%s">
                  <bpmn:incoming>toTask</bpmn:incoming>
                  <bpmn:outgoing>toEnd</bpmn:outgoing>
                </bpmn:userTask>
                <bpmn:endEvent id="end">
                  <bpmn:incoming>toEnd</bpmn:incoming>
                </bpmn:endEvent>
                <bpmn:sequenceFlow id="toTask" sourceRef="start" targetRef="approvalTask" />
                <bpmn:sequenceFlow id="toEnd" sourceRef="approvalTask" targetRef="end" />
                """.formatted(taskName));
    }

    static String reusableUserTaskWithCandidateGroup(String key, String taskName) {
        return definitions(key, """
                <bpmn:startEvent id="start">
                  <bpmn:outgoing>toTask</bpmn:outgoing>
                </bpmn:startEvent>
                <bpmn:userTask id="approvalTask" name="%s" app:candidateGroup="${approverGroup}">
                  <bpmn:incoming>toTask</bpmn:incoming>
                  <bpmn:outgoing>toEnd</bpmn:outgoing>
                </bpmn:userTask>
                <bpmn:endEvent id="end">
                  <bpmn:incoming>toEnd</bpmn:incoming>
                </bpmn:endEvent>
                <bpmn:sequenceFlow id="toTask" sourceRef="start" targetRef="approvalTask" />
                <bpmn:sequenceFlow id="toEnd" sourceRef="approvalTask" targetRef="end" />
                """.formatted(taskName));
    }

    static String userTaskWithFailingGateway(String key, String taskName) {
        return definitions(key, """
                <bpmn:startEvent id="start">
                  <bpmn:outgoing>toTask</bpmn:outgoing>
                </bpmn:startEvent>
                <bpmn:userTask id="approvalTask" name="%s">
                  <bpmn:incoming>toTask</bpmn:incoming>
                  <bpmn:outgoing>toGateway</bpmn:outgoing>
                </bpmn:userTask>
                <bpmn:exclusiveGateway id="routeDecision" default="fallbackRoute">
                  <bpmn:incoming>toGateway</bpmn:incoming>
                  <bpmn:outgoing>invalidRoute</bpmn:outgoing>
                  <bpmn:outgoing>fallbackRoute</bpmn:outgoing>
                </bpmn:exclusiveGateway>
                <bpmn:endEvent id="end">
                  <bpmn:incoming>invalidRoute</bpmn:incoming>
                </bpmn:endEvent>
                <bpmn:endEvent id="fallbackEnd">
                  <bpmn:incoming>fallbackRoute</bpmn:incoming>
                </bpmn:endEvent>
                <bpmn:sequenceFlow id="toTask" sourceRef="start" targetRef="approvalTask" />
                <bpmn:sequenceFlow id="toGateway" sourceRef="approvalTask" targetRef="routeDecision" />
                <bpmn:sequenceFlow id="invalidRoute" sourceRef="routeDecision" targetRef="end">
                  <bpmn:conditionExpression xsi:type="bpmn:tFormalExpression">${missingExecutionFunction()}</bpmn:conditionExpression>
                </bpmn:sequenceFlow>
                <bpmn:sequenceFlow id="fallbackRoute" sourceRef="routeDecision" targetRef="fallbackEnd" />
                """.formatted(taskName));
    }

    static String reminderUserTask(String key) {
        return definitions(key, """
                <bpmn:startEvent id="start"><bpmn:outgoing>toTask</bpmn:outgoing></bpmn:startEvent>
                <bpmn:userTask id="approval" name="Manager approval">
                  <bpmn:incoming>toTask</bpmn:incoming><bpmn:outgoing>toEnd</bpmn:outgoing>
                </bpmn:userTask>
                <bpmn:boundaryEvent id="reminder" name="Reminder" attachedToRef="approval" cancelActivity="false"
                  app:activityType="REMINDER" app:action="SEND_REMINDER"
                  app:reminderCalendarId="7" app:reminderCalendarCode="CAL-000007"
                  app:reminderBusinessDays="3" app:reminderLocalTime="09:00"
                  app:notificationTo="${approverEmail}"
                  app:notificationTemplateKey="workflow.approval-reminder"
                  app:notificationTemplateVersion="3"
                  app:notificationDataMappings="[{&quot;source&quot;:&quot;${caseNumber}&quot;,&quot;target&quot;:&quot;caseNumber&quot;}]">
                  <bpmn:outgoing>reminderDone</bpmn:outgoing><bpmn:timerEventDefinition />
                </bpmn:boundaryEvent>
                <bpmn:endEvent id="end"><bpmn:incoming>toEnd</bpmn:incoming></bpmn:endEvent>
                <bpmn:endEvent id="reminderEnd"><bpmn:incoming>reminderDone</bpmn:incoming></bpmn:endEvent>
                <bpmn:sequenceFlow id="toTask" sourceRef="start" targetRef="approval" />
                <bpmn:sequenceFlow id="toEnd" sourceRef="approval" targetRef="end" />
                <bpmn:sequenceFlow id="reminderDone" sourceRef="reminder" targetRef="reminderEnd" />
                """);
    }

    static String parent(String key, String callId, UUID childId, int childVersion) {
        return definitions(key, """
                <bpmn:startEvent id="start">
                  <bpmn:outgoing>toCall</bpmn:outgoing>
                </bpmn:startEvent>
                <bpmn:callActivity id="%s" name="Manager Approval" calledElement="managerApproval"
                  app:reusableWorkflowId="%s"
                  app:reusableWorkflowVersion="%d"
                  app:inputMappings="[{&quot;source&quot;:&quot;requestId&quot;,&quot;target&quot;:&quot;requestId&quot;}]"
                  app:outputMappings="[{&quot;source&quot;:&quot;approved&quot;,&quot;target&quot;:&quot;approved&quot;},{&quot;source&quot;:&quot;approvalComment&quot;,&quot;target&quot;:&quot;comment&quot;}]">
                  <bpmn:incoming>toCall</bpmn:incoming>
                  <bpmn:outgoing>toEnd</bpmn:outgoing>
                </bpmn:callActivity>
                <bpmn:endEvent id="end">
                  <bpmn:incoming>toEnd</bpmn:incoming>
                </bpmn:endEvent>
                <bpmn:sequenceFlow id="toCall" sourceRef="start" targetRef="%s" />
                <bpmn:sequenceFlow id="toEnd" sourceRef="%s" targetRef="end" />
                """.formatted(callId, childId, childVersion, callId, callId));
    }

    static String definitions(String key, String body) {
        return """
                <?xml version="1.0" encoding="UTF-8"?>
                <bpmn:definitions xmlns:bpmn="http://www.omg.org/spec/BPMN/20100524/MODEL"
                  xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
                  xmlns:flowable="http://flowable.org/bpmn"
                  xmlns:app="https://uobkh.example/workflow-platform/bpmn"
                  targetNamespace="https://uobkh.example/workflow-platform/test">
                  <bpmn:process id="%s" name="%s" isExecutable="true">
                    %s
                  </bpmn:process>
                </bpmn:definitions>
                """.formatted(key, key, body);
    }
}
