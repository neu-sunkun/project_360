import type { BpmnModelerLike } from '../bpmn/modelerTypes'

interface Props {
  modeler: BpmnModelerLike | null
}

const elements = [
  { label: 'Start event', type: 'bpmn:StartEvent' },
  { label: 'End event', type: 'bpmn:EndEvent' },
  { label: 'User task', type: 'bpmn:UserTask', userTaskAction: 'COMPLETE' },
  { label: 'Approval task', type: 'bpmn:UserTask', userTaskAction: 'APPROVAL' },
  { label: 'Internal activity', type: 'bpmn:ServiceTask', activityType: 'INTERNAL' },
  { label: 'Send notification', type: 'bpmn:ServiceTask', activityType: 'INTERNAL', action: 'SEND_NOTIFICATION' },
  { label: 'Reminder notification', type: 'bpmn:BoundaryEvent', activityType: 'REMINDER', action: 'SEND_REMINDER', eventDefinition: 'bpmn:TimerEventDefinition', cancelActivity: false, name: 'Reminder', reminderBusinessDays: '1', reminderLocalTime: '09:00' },
  { label: 'Business rule task', type: 'bpmn:BusinessRuleTask', activityType: 'DMN' },
  { label: 'Receive task', type: 'bpmn:ReceiveTask' },
  { label: 'Reusable flow', type: 'bpmn:CallActivity', activityType: 'REUSABLE_FLOW' },
  { label: 'Exclusive gateway', type: 'bpmn:ExclusiveGateway' },
  { label: 'Parallel gateway', type: 'bpmn:ParallelGateway' },
  { label: 'Timer catch', type: 'bpmn:IntermediateCatchEvent', eventDefinition: 'bpmn:TimerEventDefinition' },
  { label: 'Message catch', type: 'bpmn:IntermediateCatchEvent', eventDefinition: 'bpmn:MessageEventDefinition' },
]

export function DesignerPalette({ modeler }: Readonly<Props>) {
  function startCreate(event: React.MouseEvent, item: (typeof elements)[number]) {
    if (!modeler) return
    const elementFactory: any = modeler.get('elementFactory')
    const bpmnFactory: any = modeler.get('bpmnFactory')
    const create: any = modeler.get('create')
    const properties: Record<string, unknown> = {}
    if ('userTaskAction' in item) properties['app:userTaskAction'] = item.userTaskAction
    if (item.activityType) properties['app:activityType'] = item.activityType
    if ('action' in item && item.action) properties['app:action'] = item.action
    if ('cancelActivity' in item) properties.cancelActivity = item.cancelActivity
    if ('name' in item && item.name) properties.name = item.name
    if ('reminderBusinessDays' in item && item.reminderBusinessDays) properties['app:reminderBusinessDays'] = item.reminderBusinessDays
    if ('reminderLocalTime' in item && item.reminderLocalTime) properties['app:reminderLocalTime'] = item.reminderLocalTime
    if (item.eventDefinition) {
      properties.eventDefinitions = [bpmnFactory.create(item.eventDefinition)]
    }
    const businessObject = bpmnFactory.create(item.type, properties)
    const shape = elementFactory.createShape({ type: item.type, businessObject })
    create.start(event.nativeEvent, shape)
  }

  return (
    <aside className="designer-palette" aria-label="BPMN palette">
      <div className="eyebrow">BPMN palette</div>
      {elements.map((item) => (
        <button type="button" key={`${item.label}-${item.eventDefinition ?? ''}`} onMouseDown={(event) => startCreate(event, item)}>
          <span className="palette-glyph" aria-hidden="true" />
          {item.label}
        </button>
      ))}
    </aside>
  )
}
