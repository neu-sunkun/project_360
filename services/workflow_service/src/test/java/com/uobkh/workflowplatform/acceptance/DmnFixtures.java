package com.uobkh.workflowplatform.acceptance;

import java.util.UUID;

final class DmnFixtures {
    private DmnFixtures() { }

    static String approvalRouting() {
        return """
                <?xml version="1.0" encoding="UTF-8"?>
                <definitions xmlns="https://www.omg.org/spec/DMN/20191111/MODEL/"
                  id="Definitions_approvalRouting" name="Approval Routing"
                  namespace="https://uobkh.example/workflow-platform/dmn">
                  <decision id="approvalRouting" name="Approval Routing">
                    <decisionTable id="DecisionTable_approvalRouting" hitPolicy="FIRST">
                      <input id="Input_amount" label="Amount"><inputExpression id="Expr_amount" typeRef="number"><text>amount</text></inputExpression></input>
                      <input id="Input_risk" label="Risk"><inputExpression id="Expr_risk" typeRef="string"><text>riskLevel</text></inputExpression></input>
                      <input id="Input_customer" label="Customer Type"><inputExpression id="Expr_customer" typeRef="string"><text>customerType</text></inputExpression></input>
                      <output id="Output_approval" label="Approval Type" name="approvalType" typeRef="string" />
                      <output id="Output_group" label="Approver Group" name="approverGroup" typeRef="string" />
                      <rule id="Rule_compliance"><inputEntry id="In_compliance_amount"><text>-</text></inputEntry><inputEntry id="In_compliance_risk"><text>"HIGH"</text></inputEntry><inputEntry id="In_compliance_customer"><text>-</text></inputEntry><outputEntry id="Out_compliance"><text>"COMPLIANCE"</text></outputEntry><outputEntry id="Out_compliance_group"><text>"COMPLIANCE"</text></outputEntry></rule>
                      <rule id="Rule_none"><inputEntry id="In_none_amount"><text>&lt; 10000</text></inputEntry><inputEntry id="In_none_risk"><text>"LOW"</text></inputEntry><inputEntry id="In_none_customer"><text>"STANDARD"</text></inputEntry><outputEntry id="Out_none"><text>"NONE"</text></outputEntry><outputEntry id="Out_none_group"><text>"NONE"</text></outputEntry></rule>
                      <rule id="Rule_manager"><inputEntry id="In_manager_amount"><text>&gt;= 10000</text></inputEntry><inputEntry id="In_manager_risk"><text>"LOW"</text></inputEntry><inputEntry id="In_manager_customer"><text>"STANDARD"</text></inputEntry><outputEntry id="Out_manager"><text>"MANAGER"</text></outputEntry><outputEntry id="Out_manager_group"><text>"MANAGERS"</text></outputEntry></rule>
                    </decisionTable>
                  </decision>
                </definitions>
                """;
    }

    static String approvalProcess(String key, UUID decisionId, int decisionVersion, UUID childId, int childVersion) {
        return """
                <?xml version="1.0" encoding="UTF-8"?>
                <bpmn:definitions xmlns:bpmn="http://www.omg.org/spec/BPMN/20100524/MODEL"
                  xmlns:bpmndi="http://www.omg.org/spec/BPMN/20100524/DI"
                  xmlns:dc="http://www.omg.org/spec/DD/20100524/DC"
                  xmlns:di="http://www.omg.org/spec/DD/20100524/DI"
                  xmlns:app="https://uobkh.example/workflow-platform/bpmn"
                  xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance" id="Definitions_Dmn" targetNamespace="https://uobkh.example/workflow-platform">
                  <bpmn:process id="%s" name="DMN Approval" isExecutable="true">
                    <bpmn:startEvent id="start"><bpmn:outgoing>f1</bpmn:outgoing></bpmn:startEvent>
                    <bpmn:businessRuleTask id="decision" name="Determine Approval" app:activityType="DMN"
                      app:decisionDefinitionId="%s" app:decisionVersion="%d"
                      app:inputMappings="[{&quot;source&quot;:&quot;${amount}&quot;,&quot;target&quot;:&quot;amount&quot;},{&quot;source&quot;:&quot;${riskLevel}&quot;,&quot;target&quot;:&quot;riskLevel&quot;},{&quot;source&quot;:&quot;${customerType}&quot;,&quot;target&quot;:&quot;customerType&quot;}]"
                      app:outputMappings="[{&quot;source&quot;:&quot;approvalType&quot;,&quot;target&quot;:&quot;approvalType&quot;},{&quot;source&quot;:&quot;approverGroup&quot;,&quot;target&quot;:&quot;approverGroup&quot;}]"><bpmn:incoming>f1</bpmn:incoming><bpmn:outgoing>f2</bpmn:outgoing></bpmn:businessRuleTask>
                    <bpmn:exclusiveGateway id="route" default="noneFlow"><bpmn:incoming>f2</bpmn:incoming><bpmn:outgoing>managerFlow</bpmn:outgoing><bpmn:outgoing>noneFlow</bpmn:outgoing></bpmn:exclusiveGateway>
                    <bpmn:callActivity id="managerApproval" name="Reusable Manager Approval" app:reusableWorkflowId="%s" app:reusableWorkflowVersion="%d"
                      app:inputMappings="[{&quot;source&quot;:&quot;requestId&quot;,&quot;target&quot;:&quot;requestId&quot;},{&quot;source&quot;:&quot;approverGroup&quot;,&quot;target&quot;:&quot;approverGroup&quot;}]"
                      app:outputMappings="[{&quot;source&quot;:&quot;approved&quot;,&quot;target&quot;:&quot;approved&quot;}]"><bpmn:incoming>managerFlow</bpmn:incoming><bpmn:outgoing>f3</bpmn:outgoing></bpmn:callActivity>
                    <bpmn:endEvent id="end"><bpmn:incoming>noneFlow</bpmn:incoming><bpmn:incoming>f3</bpmn:incoming></bpmn:endEvent>
                    <bpmn:sequenceFlow id="f1" sourceRef="start" targetRef="decision" />
                    <bpmn:sequenceFlow id="f2" sourceRef="decision" targetRef="route" />
                    <bpmn:sequenceFlow id="managerFlow" sourceRef="route" targetRef="managerApproval"><bpmn:conditionExpression xsi:type="bpmn:tFormalExpression">${approvalType == 'MANAGER'}</bpmn:conditionExpression></bpmn:sequenceFlow>
                    <bpmn:sequenceFlow id="noneFlow" sourceRef="route" targetRef="end" />
                    <bpmn:sequenceFlow id="f3" sourceRef="managerApproval" targetRef="end" />
                  </bpmn:process>
                  <bpmndi:BPMNDiagram id="Diagram"><bpmndi:BPMNPlane id="Plane" bpmnElement="%s" /></bpmndi:BPMNDiagram>
                </bpmn:definitions>
                """.formatted(key, decisionId, decisionVersion, childId, childVersion, key);
    }
}
