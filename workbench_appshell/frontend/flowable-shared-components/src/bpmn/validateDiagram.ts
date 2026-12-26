import { BpmnModdle } from 'bpmn-moddle'
import appModdle from './appModdle'
import { parseMappings } from './mapping'
import { parseOverrides } from './reusableOverrides'

export interface ClientValidationIssue {
  code: string
  message: string
  elementId?: string
}

const supported = new Set([
  'bpmn:StartEvent',
  'bpmn:EndEvent',
  'bpmn:UserTask',
  'bpmn:ServiceTask',
  'bpmn:BusinessRuleTask',
  'bpmn:ReceiveTask',
  'bpmn:CallActivity',
  'bpmn:ExclusiveGateway',
  'bpmn:ParallelGateway',
  'bpmn:IntermediateCatchEvent',
  'bpmn:BoundaryEvent',
  'bpmn:SequenceFlow',
])

export async function validateDiagram(xml: string): Promise<ClientValidationIssue[]> {
  const moddle = new BpmnModdle({ app: appModdle })
  let definitions: any
  try {
    const result = await moddle.fromXML(xml)
    definitions = result.rootElement
  } catch (error) {
    return [{ code: 'BPMN_PARSE_ERROR', message: error instanceof Error ? error.message : 'Invalid BPMN' }]
  }
  const processes = (definitions.rootElements ?? []).filter((item: any) => item.$type === 'bpmn:Process')
  if (processes.length !== 1) {
    return [{ code: 'PROCESS_COUNT_INVALID', message: 'BPMN must contain exactly one process' }]
  }
  const elements: any[] = processes[0].flowElements ?? []
  const issues: ClientValidationIssue[] = []
  if (!elements.some((item) => item.$type === 'bpmn:StartEvent')) {
    issues.push({ code: 'MISSING_START_EVENT', message: 'Add a Start Event' })
  }
  if (!elements.some((item) => item.$type === 'bpmn:EndEvent')) {
    issues.push({ code: 'MISSING_END_EVENT', message: 'Add an End Event' })
  }
  for (const element of elements) {
    if (element.$type === 'bpmn:UserTask' && element.get('app:approvalMode') === 'GROUP_VOTING') {
      if (element.get('app:userTaskAction') && element.get('app:userTaskAction') !== 'APPROVAL')
        issues.push({ code: 'GROUP_VOTING_ACTION', message: 'Group voting requires an Approval task', elementId: element.id })
      if (!/^(?:local-[a-z0-9-]{1,80}|rbac-[a-f0-9]{8}(?:-[a-f0-9]{4}){3}-[a-f0-9]{12})$/.test(element.get('app:approvalGroupId') || ''))
        issues.push({ code: 'GROUP_VOTING_GROUP', message: 'Select a local approval group', elementId: element.id })
      for (const field of ['approvalsRequired', 'rejectionsRequired']) {
        const value = Number(element.get(`app:${field}`))
        if (!Number.isInteger(value) || value < 1 || value > 100)
          issues.push({ code: 'GROUP_VOTING_THRESHOLD', message: 'Approval and rejection thresholds must be whole numbers from 1 to 100', elementId: element.id })
      }
      if (elements.some(item => item.$type === 'bpmn:BoundaryEvent' && item.attachedToRef?.id === element.id))
        issues.push({ code: 'GROUP_VOTING_REMINDER', message: 'Reminders are not supported on group-voting tasks yet', elementId: element.id })
    }
    if (!supported.has(element.$type)) {
      issues.push({ code: 'UNSUPPORTED_BPMN_ELEMENT', message: `Unsupported element ${element.$type}`, elementId: element.id })
      continue
    }
    if (element.$type.endsWith('Task') || element.$type === 'bpmn:CallActivity') {
      if (!element.name?.trim()) {
        issues.push({ code: 'MISSING_ACTIVITY_NAME', message: 'Activity requires a name', elementId: element.id })
      }
    }
    if (element.$type !== 'bpmn:StartEvent' && element.$type !== 'bpmn:BoundaryEvent' && element.$type !== 'bpmn:SequenceFlow' && !(element.incoming?.length)) {
      issues.push({ code: 'DISCONNECTED_ACTIVITY', message: 'Element has no incoming flow', elementId: element.id })
    }
    if (element.$type !== 'bpmn:EndEvent' && element.$type !== 'bpmn:SequenceFlow' && !(element.outgoing?.length)) {
      issues.push({ code: 'DISCONNECTED_ACTIVITY', message: 'Element has no outgoing flow', elementId: element.id })
    }
    if (element.$type === 'bpmn:ServiceTask' && !element.get('app:action')) {
      issues.push({ code: 'MISSING_INTERNAL_ACTION', message: 'Internal Activity requires an action', elementId: element.id })
    }
    if (element.$type === 'bpmn:ServiceTask' && element.get('app:action') === 'UPDATE_CASE_STATUS' && !element.get('app:caseStatus')) {
      issues.push({ code: 'MISSING_CASE_STATUS', message: 'Update case status requires a business status', elementId: element.id })
    }
    if (element.$type === 'bpmn:ServiceTask' && element.get('app:action') === 'SEND_NOTIFICATION') {
      validateNotification(element, issues, 'Send notification')
    }
    if (element.$type === 'bpmn:ServiceTask' && element.get('app:action') === 'EXTERNAL_TASK' && !EXTERNAL_TOPIC.test(String(element.get('app:externalTopic') ?? '').trim())) {
      issues.push({ code: 'EXTERNAL_TOPIC_INVALID', message: 'External task requires a topic of lower-case dot-separated words, such as pif.send-order', elementId: element.id })
    }
    if (element.$type === 'bpmn:BoundaryEvent' && !isExternalTaskTimeout(element)) {
      const reminder = element.get('app:action') === 'SEND_REMINDER'
      const timerDefinitions = (element.eventDefinitions ?? []).filter((definition: any) => definition.$type === 'bpmn:TimerEventDefinition')
      if (!reminder || element.attachedToRef?.$type !== 'bpmn:UserTask' || element.cancelActivity !== false || timerDefinitions.length !== 1) {
        issues.push({ code: 'UNSUPPORTED_BOUNDARY_EVENT', message: 'Reminder must be a non-interrupting timer attached to a User Task', elementId: element.id })
      }
      const calendarId = Number(element.get('app:reminderCalendarId'))
      const businessDays = Number(element.get('app:reminderBusinessDays'))
      const secondsText = element.get('app:reminderDelaySeconds')
      const seconds = element.get('app:reminderTesting') === 'true' && Boolean(secondsText)
      const maximum = seconds ? 86400 : 10000
      const delay = seconds ? Number(secondsText) : businessDays
      if (!Number.isInteger(delay) || delay < 1 || delay > maximum) issues.push({ code: 'REMINDER_DELAY_INVALID', message: `Reminder delay must be between 1 and ${maximum} ${seconds ? 'seconds' : 'business days'}`, elementId: element.id })
      if (!seconds) {
      if (!Number.isInteger(calendarId) || calendarId < 1) issues.push({ code: 'REMINDER_CALENDAR_NOT_SELECTED', message: 'Select a published Business Calendar', elementId: element.id })
      if (!Number.isInteger(businessDays) || businessDays < 1 || businessDays > 10000) issues.push({ code: 'REMINDER_BUSINESS_DAYS_INVALID', message: 'Reminder business days must be between 1 and 10000', elementId: element.id })
      if (!validLocalTime(element.get('app:reminderLocalTime'))) issues.push({ code: 'REMINDER_TIME_INVALID', message: 'Select a valid local reminder time', elementId: element.id })
      }
      if (element.get('app:reminderMaxCount')) {
        if (element.get('app:reminderEndAction') === 'FINAL_THEN_REJECT' && element.get('app:reminderFinalTemplateKey') && (!Number.isInteger(Number(element.get('app:reminderFinalTemplateVersion'))) || Number(element.get('app:reminderFinalTemplateVersion')) < 1)) issues.push({ code: 'FINAL_TEMPLATE_VERSION_REQUIRED', message: 'Select an exact final reminder template version', elementId: element.id })
        const count = Number(element.get('app:reminderMaxCount'))
        const repeat = Number(element.get(seconds ? 'app:reminderRepeatSeconds' : 'app:reminderRepeatDays'))
        const endAction = element.get('app:reminderEndAction')
        const grace = endAction === 'FINAL_THEN_REJECT' ? Number(element.get(seconds ? 'app:reminderFinalSeconds' : 'app:reminderFinalDays')) : 0
        if (!Number.isInteger(count) || count < 1 || count > 100 || !Number.isInteger(repeat) || repeat < 1 || repeat > maximum ||
          !['REJECT', 'FINAL_THEN_REJECT'].includes(endAction) || (endAction === 'FINAL_THEN_REJECT' && (!Number.isInteger(grace) || grace < 1 || grace > maximum)) || delay + count * repeat + grace > maximum)
          issues.push({ code: 'REMINDER_RECURRENCE_INVALID', message: `Use 1–100 reminders, positive intervals and grace, and a total horizon of at most ${maximum} ${seconds ? 'seconds' : 'business days'}.`, elementId: element.id })
      }
      validateNotification(element, issues, 'Reminder')
    }
    if (element.$type === 'bpmn:BusinessRuleTask') {
      if (!element.get('app:decisionDefinitionId')) issues.push({ code: 'DECISION_NOT_SELECTED', message: 'Select a published decision', elementId: element.id })
      if (!element.get('app:decisionVersion')) issues.push({ code: 'DECISION_VERSION_NOT_SELECTED', message: 'Select a published decision version', elementId: element.id })
      if (parseMappings(element.get('app:inputMappings')).length === 0) issues.push({ code: 'MISSING_DECISION_INPUT_MAPPING', message: 'Add at least one decision input mapping', elementId: element.id })
      if (parseMappings(element.get('app:outputMappings')).length === 0) issues.push({ code: 'MISSING_DECISION_OUTPUT_MAPPING', message: 'Add at least one decision output mapping', elementId: element.id })
    }
    if (element.$type === 'bpmn:CallActivity') {
      const overrides = parseOverrides(element.get('app:elementOverrides'))
      const unique = new Set<string>()
      for (const item of overrides) {
        const key = `${item.elementId}/${item.property}`
        if (!item.elementId || !item.property || !item.value?.trim() || unique.has(key))
          issues.push({ code: 'REUSABLE_OVERRIDE_INVALID', message: 'Each override requires an element, property and value; duplicate properties are not allowed.', elementId: element.id })
        unique.add(key)
      }
      if (!element.get('app:reusableWorkflowId')) {
        issues.push({ code: 'REUSABLE_WORKFLOW_NOT_SELECTED', message: 'Select a reusable workflow', elementId: element.id })
      }
      if (!element.get('app:reusableWorkflowVersion')) {
        issues.push({ code: 'REUSABLE_VERSION_NOT_SELECTED', message: 'Select a published version', elementId: element.id })
      }
      if (parseMappings(element.get('app:inputMappings')).length === 0) {
        issues.push({ code: 'MISSING_INPUT_MAPPING', message: 'Add at least one input mapping', elementId: element.id })
      }
      if (parseMappings(element.get('app:outputMappings')).length === 0) {
        issues.push({ code: 'MISSING_OUTPUT_MAPPING', message: 'Add at least one output mapping', elementId: element.id })
      }
    }
  }
  return issues
}

function validateNotification(element: any, issues: ClientValidationIssue[], label: string) {
  if (!element.get('app:notificationTemplateKey')) {
    issues.push({ code: 'NOTIFICATION_TEMPLATE_REQUIRED', message: `${label} requires a shared notification template`, elementId: element.id })
  }
  const version = Number(element.get('app:notificationTemplateVersion'))
  if (!Number.isInteger(version) || version < 1) {
    issues.push({ code: 'NOTIFICATION_TEMPLATE_VERSION_REQUIRED', message: `${label} requires a published template version`, elementId: element.id })
  }
  if (!element.get('app:notificationTo') && !element.get('app:notificationGroups')) {
    issues.push({ code: 'NOTIFICATION_RECIPIENT_REQUIRED', message: `${label} requires a recipient email or recipient group`, elementId: element.id })
  }
}

const EXTERNAL_TOPIC = /^[a-z0-9]+(\.[a-z0-9-]+)+$/

/** The only boundary event besides reminders: one interrupting timer that stops waiting for an External task. */
function isExternalTaskTimeout(element: any) {
  const timers = (element.eventDefinitions ?? []).filter((definition: any) => definition.$type === 'bpmn:TimerEventDefinition')
  return timers.length === 1 && element.eventDefinitions.length === 1 && element.cancelActivity !== false
    && element.attachedToRef?.$type === 'bpmn:ServiceTask' && element.attachedToRef.get?.('app:action') === 'EXTERNAL_TASK'
}

function validLocalTime(value: unknown) {
  if (typeof value !== 'string' || !/^\d{2}:\d{2}$/.test(value)) return false
  const [hours, minutes] = value.split(':').map(Number)
  return hours >= 0 && hours <= 23 && minutes >= 0 && minutes <= 59
}
