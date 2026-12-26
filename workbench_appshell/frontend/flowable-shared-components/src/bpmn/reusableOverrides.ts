export interface ElementOverride { elementId: string; property: string; value: string }
export interface OverrideElement { id: string; name: string; fields: string[] }
export const appNamespace = 'https://uobkh.example/workflow-platform/bpmn'
const names: Record<string, string> = {
  name: 'Display name', assignee: 'Assignee', candidateGroup: 'Candidate groups', formKey: 'Form key', dueDate: 'Due date (UTC)', priority: 'Priority',
  currentStep: 'Current step', notificationTo: 'Recipient email', notificationRecipientName: 'Recipient name', notificationGroups: 'Recipient groups',
  notificationTemplateKey: 'Template key', notificationTemplateVersion: 'Template version', notificationDataMappings: 'Template value mappings (JSON)',
  reminderCalendarId: 'Business Calendar ID', reminderBusinessDays: 'Business days', reminderLocalTime: 'Local send time',
  reminderRepeatDays: 'Repeat interval (business days)', reminderFinalDays: 'Final grace (business days)', reminderTesting: 'Testing mode (true / false)',
  reminderDelaySeconds: 'Test delay (seconds)', reminderRepeatSeconds: 'Test repeat interval (seconds)', reminderFinalSeconds: 'Test final grace (seconds)',
}
export const overrideLabel = (field: string) => names[field] || field
export function parseOverrides(value: unknown): ElementOverride[] {
  try { const parsed = JSON.parse(typeof value === 'string' ? value : '[]'); return Array.isArray(parsed) ? parsed : [] } catch { return [] }
}
export function overrideElements(xml: string): OverrideElement[] {
  const document = new DOMParser().parseFromString(xml, 'application/xml')
  return [...document.getElementsByTagNameNS('http://www.omg.org/spec/BPMN/20100524/MODEL', '*')]
    .filter(element => ['startEvent', 'endEvent', 'userTask', 'serviceTask', 'businessRuleTask', 'receiveTask', 'callActivity',
      'exclusiveGateway', 'parallelGateway', 'intermediateCatchEvent', 'boundaryEvent', 'sequenceFlow'].includes(element.localName))
    .map(element => {
      const fields = ['name']
      if (element.localName === 'userTask') {
        fields.push('formKey', 'dueDate', 'priority')
        if (element.getAttributeNS(appNamespace, 'approvalMode') !== 'GROUP_VOTING') fields.push('assignee', 'candidateGroup')
      }
      const action = element.getAttributeNS(appNamespace, 'action')
      if (action === 'UPDATE_CASE_STATUS') fields.push('currentStep')
      if (action === 'SEND_NOTIFICATION' || action === 'SEND_REMINDER') fields.push('notificationTo', 'notificationRecipientName', 'notificationGroups',
        'notificationTemplateKey', 'notificationTemplateVersion', 'notificationDataMappings')
      if (action === 'SEND_REMINDER') fields.push('reminderCalendarId', 'reminderBusinessDays', 'reminderLocalTime', 'reminderRepeatDays',
        'reminderFinalDays', 'reminderTesting', 'reminderDelaySeconds', 'reminderRepeatSeconds', 'reminderFinalSeconds')
      return { id: element.getAttribute('id') || '', name: element.getAttribute('name') || element.localName, fields }
    })
}
export function projectOverrides(xml: string, overrides: ElementOverride[]) {
  const document = new DOMParser().parseFromString(xml, 'application/xml')
  for (const item of overrides) {
    const element = [...document.getElementsByTagName('*')].find(element => element.getAttribute('id') === item.elementId)
    if (!element || !item.value.trim()) continue
    if (item.property === 'name') element.setAttribute('name', item.value)
    else element.setAttributeNS(appNamespace, `app:${item.property}`, item.value)
  }
  return new XMLSerializer().serializeToString(document)
}
