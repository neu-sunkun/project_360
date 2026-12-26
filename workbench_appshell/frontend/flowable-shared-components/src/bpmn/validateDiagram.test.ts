import { describe, expect, it } from 'vitest'
import { validateDiagram } from './validateDiagram'

const definitions = (body: string) => `<?xml version="1.0" encoding="UTF-8"?>
<bpmn:definitions xmlns:bpmn="http://www.omg.org/spec/BPMN/20100524/MODEL"
 xmlns:app="https://uobkh.example/workflow-platform/bpmn" targetNamespace="test">
 <bpmn:process id="testProcess" isExecutable="true">${body}</bpmn:process>
</bpmn:definitions>`

describe('designer validation', () => {
  it('rejects a blank canvas until start and end events are modeled', async () => {
    const issues = await validateDiagram(definitions(''))
    expect(issues.map((issue) => issue.code)).toEqual(expect.arrayContaining(['MISSING_START_EVENT', 'MISSING_END_EVENT']))
  })

  it('accepts a connected reusable flow with pinned version and explicit mappings', async () => {
    const xml = definitions(`
      <bpmn:startEvent id="start"><bpmn:outgoing>flow1</bpmn:outgoing></bpmn:startEvent>
      <bpmn:callActivity id="approval" name="Manager Approval" calledElement="managerApproval"
        app:reusableWorkflowId="11111111-1111-1111-1111-111111111111"
        app:reusableWorkflowVersion="1"
        app:inputMappings="[{&quot;source&quot;:&quot;requestId&quot;,&quot;target&quot;:&quot;requestId&quot;}]"
        app:outputMappings="[{&quot;source&quot;:&quot;approved&quot;,&quot;target&quot;:&quot;approved&quot;}]">
        <bpmn:incoming>flow1</bpmn:incoming><bpmn:outgoing>flow2</bpmn:outgoing>
      </bpmn:callActivity>
      <bpmn:endEvent id="end"><bpmn:incoming>flow2</bpmn:incoming></bpmn:endEvent>
      <bpmn:sequenceFlow id="flow1" sourceRef="start" targetRef="approval" />
      <bpmn:sequenceFlow id="flow2" sourceRef="approval" targetRef="end" />`)
    expect(await validateDiagram(xml)).toEqual([])
  })

  it('accepts a Business Rule Task with a pinned decision and explicit mappings', async () => {
    const xml = definitions(`
      <bpmn:startEvent id="start"><bpmn:outgoing>flow1</bpmn:outgoing></bpmn:startEvent>
      <bpmn:businessRuleTask id="route" name="Determine Approval"
        app:decisionDefinitionId="11111111-1111-1111-1111-111111111111"
        app:decisionVersion="2"
        app:inputMappings="[{&quot;source&quot;:&quot;\${amount}&quot;,&quot;target&quot;:&quot;amount&quot;}]"
        app:outputMappings="[{&quot;source&quot;:&quot;approvalType&quot;,&quot;target&quot;:&quot;approvalType&quot;}]">
        <bpmn:incoming>flow1</bpmn:incoming><bpmn:outgoing>flow2</bpmn:outgoing>
      </bpmn:businessRuleTask>
      <bpmn:endEvent id="end"><bpmn:incoming>flow2</bpmn:incoming></bpmn:endEvent>
      <bpmn:sequenceFlow id="flow1" sourceRef="start" targetRef="route" />
      <bpmn:sequenceFlow id="flow2" sourceRef="route" targetRef="end" />`)
    expect(await validateDiagram(xml)).toEqual([])
  })

  it('requires a shared template version and recipient', async () => {
    const xml = definitions(`
      <bpmn:startEvent id="start"><bpmn:outgoing>flow1</bpmn:outgoing></bpmn:startEvent>
      <bpmn:serviceTask id="notify" name="Notify approver" app:activityType="INTERNAL" app:action="SEND_NOTIFICATION">
        <bpmn:incoming>flow1</bpmn:incoming><bpmn:outgoing>flow2</bpmn:outgoing>
      </bpmn:serviceTask>
      <bpmn:endEvent id="end"><bpmn:incoming>flow2</bpmn:incoming></bpmn:endEvent>
      <bpmn:sequenceFlow id="flow1" sourceRef="start" targetRef="notify" />
      <bpmn:sequenceFlow id="flow2" sourceRef="notify" targetRef="end" />`)
    expect((await validateDiagram(xml)).map((issue) => issue.code)).toEqual(expect.arrayContaining([
      'NOTIFICATION_TEMPLATE_REQUIRED',
      'NOTIFICATION_TEMPLATE_VERSION_REQUIRED',
      'NOTIFICATION_RECIPIENT_REQUIRED',
    ]))
  })

  it('accepts a configured send notification activity', async () => {
    const xml = definitions(`
      <bpmn:startEvent id="start"><bpmn:outgoing>flow1</bpmn:outgoing></bpmn:startEvent>
      <bpmn:serviceTask id="notify" name="Notify approver" app:activityType="INTERNAL" app:action="SEND_NOTIFICATION"
        app:notificationTo="\${approverEmail}" app:notificationTemplateKey="workflow.approval-reminder"
        app:notificationTemplateVersion="3" app:notificationDataMappings="[{&quot;source&quot;:&quot;\${caseNumber}&quot;,&quot;target&quot;:&quot;caseNumber&quot;}]">
        <bpmn:incoming>flow1</bpmn:incoming><bpmn:outgoing>flow2</bpmn:outgoing>
      </bpmn:serviceTask>
      <bpmn:endEvent id="end"><bpmn:incoming>flow2</bpmn:incoming></bpmn:endEvent>
      <bpmn:sequenceFlow id="flow1" sourceRef="start" targetRef="notify" />
      <bpmn:sequenceFlow id="flow2" sourceRef="notify" targetRef="end" />`)
    expect(await validateDiagram(xml)).toEqual([])
  })

  it('accepts a configured non-interrupting business-day reminder on a User Task', async () => {
    const xml = definitions(`
      <bpmn:startEvent id="start"><bpmn:outgoing>toTask</bpmn:outgoing></bpmn:startEvent>
      <bpmn:userTask id="approval" name="Manager approval">
        <bpmn:incoming>toTask</bpmn:incoming><bpmn:outgoing>toEnd</bpmn:outgoing>
      </bpmn:userTask>
      <bpmn:boundaryEvent id="reminder" name="Reminder" attachedToRef="approval" cancelActivity="false"
        app:activityType="REMINDER" app:action="SEND_REMINDER" app:reminderCalendarId="7"
        app:reminderCalendarCode="CAL-000007" app:reminderBusinessDays="3" app:reminderLocalTime="09:00"
        app:notificationTo="\${approverEmail}" app:notificationTemplateKey="workflow.approval-reminder"
        app:notificationTemplateVersion="3" app:notificationDataMappings="[{&quot;source&quot;:&quot;\${caseNumber}&quot;,&quot;target&quot;:&quot;caseNumber&quot;}]">
        <bpmn:outgoing>reminderDone</bpmn:outgoing><bpmn:timerEventDefinition />
      </bpmn:boundaryEvent>
      <bpmn:endEvent id="end"><bpmn:incoming>toEnd</bpmn:incoming></bpmn:endEvent>
      <bpmn:endEvent id="reminderEnd"><bpmn:incoming>reminderDone</bpmn:incoming></bpmn:endEvent>
      <bpmn:sequenceFlow id="toTask" sourceRef="start" targetRef="approval" />
      <bpmn:sequenceFlow id="toEnd" sourceRef="approval" targetRef="end" />
      <bpmn:sequenceFlow id="reminderDone" sourceRef="reminder" targetRef="reminderEnd" />`)
    expect(await validateDiagram(xml)).toEqual([])
  })

  it('rejects a reminder without calendar and notification settings', async () => {
    const xml = definitions(`
      <bpmn:startEvent id="start"><bpmn:outgoing>toTask</bpmn:outgoing></bpmn:startEvent>
      <bpmn:userTask id="approval" name="Manager approval">
        <bpmn:incoming>toTask</bpmn:incoming><bpmn:outgoing>toEnd</bpmn:outgoing>
      </bpmn:userTask>
      <bpmn:boundaryEvent id="reminder" attachedToRef="approval" cancelActivity="false"
        app:activityType="REMINDER" app:action="SEND_REMINDER">
        <bpmn:outgoing>reminderDone</bpmn:outgoing><bpmn:timerEventDefinition />
      </bpmn:boundaryEvent>
      <bpmn:endEvent id="end"><bpmn:incoming>toEnd</bpmn:incoming></bpmn:endEvent>
      <bpmn:endEvent id="reminderEnd"><bpmn:incoming>reminderDone</bpmn:incoming></bpmn:endEvent>
      <bpmn:sequenceFlow id="toTask" sourceRef="start" targetRef="approval" />
      <bpmn:sequenceFlow id="toEnd" sourceRef="approval" targetRef="end" />
      <bpmn:sequenceFlow id="reminderDone" sourceRef="reminder" targetRef="reminderEnd" />`)
    expect((await validateDiagram(xml)).map((issue) => issue.code)).toEqual(expect.arrayContaining([
      'REMINDER_CALENDAR_NOT_SELECTED',
      'REMINDER_BUSINESS_DAYS_INVALID',
      'REMINDER_TIME_INVALID',
      'NOTIFICATION_TEMPLATE_REQUIRED',
      'NOTIFICATION_TEMPLATE_VERSION_REQUIRED',
      'NOTIFICATION_RECIPIENT_REQUIRED',
    ]))
  })

  const externalTask = (topic: string, boundary = "") => definitions(`
      <bpmn:startEvent id="start"><bpmn:outgoing>flow1</bpmn:outgoing></bpmn:startEvent>
      <bpmn:serviceTask id="send" name="Send order" app:activityType="INTERNAL" app:action="EXTERNAL_TASK" app:externalTopic="${topic}">
        <bpmn:incoming>flow1</bpmn:incoming><bpmn:outgoing>flow2</bpmn:outgoing>
      </bpmn:serviceTask>${boundary}
      <bpmn:endEvent id="end"><bpmn:incoming>flow2</bpmn:incoming><bpmn:incoming>flow3</bpmn:incoming></bpmn:endEvent>
      <bpmn:sequenceFlow id="flow1" sourceRef="start" targetRef="send" />
      <bpmn:sequenceFlow id="flow2" sourceRef="send" targetRef="end" />`)
  const timeout = (attachedTo: string) => `
      <bpmn:boundaryEvent id="gaveUp" name="Gave up" attachedToRef="${attachedTo}" cancelActivity="true">
        <bpmn:outgoing>flow3</bpmn:outgoing><bpmn:timerEventDefinition><bpmn:timeDuration>PT30M</bpmn:timeDuration></bpmn:timerEventDefinition>
      </bpmn:boundaryEvent>
      <bpmn:sequenceFlow id="flow3" sourceRef="gaveUp" targetRef="end" />`

  it("accepts an External task with a topic and an interrupting timeout timer", async () => {
    expect(await validateDiagram(externalTask("pif.send-order", timeout("send")))).toEqual([])
  })

  it("requires an External task topic of dot-separated words", async () => {
    expect((await validateDiagram(externalTask("Send Order"))).map((issue) => issue.code)).toContain("EXTERNAL_TOPIC_INVALID")
  })
})
