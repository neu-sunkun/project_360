import type { ExecutionTimelineEvent } from '../api/types'
import { assigneeDisplayName } from '../case/testAssignees'

export interface TimelineStep { name: string; type: string; completionAction?: string }
export type TimelineSteps = Record<string, Record<string, TimelineStep>>

export function readTimelineSteps(xml: string): Record<string, TimelineStep> {
  const document = new DOMParser().parseFromString(xml, 'application/xml')
  if (document.getElementsByTagName('parsererror').length) return {}
  const steps: Record<string, TimelineStep> = {}
  for (const element of Array.from(document.getElementsByTagNameNS('http://www.omg.org/spec/BPMN/20100524/MODEL', '*'))) {
    const id = element.getAttribute('id')
    if (id) steps[id] = { name: element.getAttribute('name')?.trim() || '', type: element.localName, completionAction: element.getAttributeNS('https://uobkh.example/workflow-platform/bpmn', 'userTaskAction') || undefined }
  }
  return steps
}

export function readableLabel(value: string) {
  const label = value.replace(/([a-z0-9])([A-Z])/g, '$1 $2').replace(/[_-]+/g, ' ').toLowerCase()
  return label ? label[0].toUpperCase() + label.slice(1) : ''
}

export function stepDisplayName(name: string | undefined, id: string | undefined, fallback = 'User task') {
  const value = name?.trim()
  return value && value !== id && !/^(Activity|Task|Event|Gateway|Flow)_[A-Za-z0-9]+$/.test(value) ? value : fallback
}

export function workflowDisplayName(key: string) {
  return readableLabel(key.replace(/_[a-f0-9]{32}$/i, '')) || 'Workflow'
}

export function timelinePresentation(event: ExecutionTimelineEvent, steps: TimelineSteps) {
  const step = steps[event.processInstanceId || '']?.[event.activityId || '']
  const type = text(event, 'activityType') || step?.type
  const name = stepDisplayName(step?.name || text(event, 'activityName') || text(event, 'taskName'), event.activityId, '')
  const label = name || (type === 'userTask' || event.eventType.startsWith('TASK_') ? 'Approval step' : 'Workflow step')
  const action = text(event, 'completionAction') || step?.completionAction
  const isApproval = !action || action === 'APPROVAL'
  const completed = event.eventType === 'ACTIVITY_COMPLETED'
  const actor = event.actor ? assigneeDisplayName(event.actor) : undefined
  const assignee = text(event, 'assignee') ? assigneeDisplayName(text(event, 'assignee')!) : undefined
  switch (event.eventType) {
    case 'PROCESS_STARTED': return { title: 'Workflow started', description: 'This execution entered the workflow.' }
    case 'PROCESS_COMPLETED': return { title: 'Workflow completed', description: 'Processing finished for this workflow path. Individual decisions are shown separately.' }
    case 'TASK_ASSIGNED': return { title: `Task assigned: ${label}`, description: assignee ? `Assigned to ${assignee}.` : 'The task assignee was updated.' }
    case 'TASK_CLAIMED': if (!isApproval) return { title: `Task assigned: ${label}`, description: assignee ? `Assigned to ${assignee}.` : 'The task was claimed.' }; return { title: `Approval assigned: ${label}`, description: assignee ? `This task was assigned to ${assignee} for a decision.` : 'This task was claimed and assigned for a decision.' }
    case 'TASK_APPROVED': return { title: `Approved: ${label}`, description: actor ? `${actor} recorded an approval for this step.` : 'An approval was recorded for this step.' }
    case 'TASK_REJECTED': return { title: `Rejected: ${label}`, description: actor ? `${actor} recorded a rejection for this step.` : 'A rejection was recorded for this step.' }
    case 'REMINDER_FINAL_TRIGGERED': return { title: 'Final reminder queued', description: 'The final reminder was queued. Pending work will be rejected when its grace period ends.' }
    case 'REMINDER_EXHAUSTED': return { title: 'Reminder deadline reached', description: 'The workflow was rejected automatically because the pending work was not completed in time.' }
    case 'TASK_EXPIRED': return { title: `Task expired: ${label}`, description: 'The reminder deadline ended while this task was still pending.' }
    case 'TASK_COMPLETED': return { title: `Task completed: ${label}`, description: 'This task finished. Completion alone does not indicate approval.' }
    case 'REMINDER_SCHEDULED': return { title: 'Task reminder scheduled', description: 'A reminder was scheduled for the pending task.' }
    case 'REMINDER_TRIGGERED': return { title: 'Task reminder queued', description: 'The reminder was submitted for notification delivery; this does not confirm email delivery.' }
    case 'REMINDER_CANCELLED': return { title: 'Task reminder cancelled', description: 'The task finished before the reminder was due.' }
    case 'REMINDER_SKIPPED': return { title: 'Task reminder skipped', description: 'The task was no longer pending when the reminder was due.' }
  }
  if (event.kind === 'INCIDENT') return {
    title: event.outcome === 'RESOLVED' ? 'Workflow issue resolved' : 'Workflow issue recorded',
    description: event.summary || 'An issue was recorded for this execution. Open Incidents for more information.',
  }
  if (event.kind === 'ACTIVITY') {
    switch (type) {
      case 'sequenceFlow': return { title: name ? `Path followed: ${name}` : 'Workflow path followed', description: 'Processing moved along a connection between workflow steps.' }
      case 'exclusiveGateway': return { title: name ? `Routing decision: ${name}` : 'Workflow route selected', description: 'The workflow evaluated its routing conditions and followed the matching path.' }
      case 'parallelGateway': return { title: name ? `Parallel routing: ${name}` : 'Parallel workflow routing', description: 'The workflow split into parallel paths or waited for those paths to join.' }
      case 'startEvent': return { title: name ? `Started: ${name}` : 'Workflow start reached', description: 'Processing entered this workflow path.' }
      case 'endEvent': return { title: name ? `End reached: ${name}` : 'Workflow end reached', description: 'Processing reached the end of this path.' }
      case 'userTask': if (!isApproval) return { title: completed ? `Task finished: ${label}` : `Waiting for work: ${label}`, description: completed ? 'The configured task action finished.' : 'An assigned user or eligible group needs to complete this work.' }; return { title: completed ? `Approval task finished: ${label}` : `Waiting for approval: ${label}`, description: completed ? 'The task finished. See the recorded decision for its approval or rejection outcome.' : (actor ? `This task is awaiting a decision from ${actor}.` : 'This task is waiting for an assigned person or eligible group to decide.') }
      case 'callActivity': return { title: `${completed ? 'Reusable workflow finished' : 'Reusable workflow started'}: ${name || 'Reusable workflow'}`, description: completed ? 'The reusable workflow finished and processing returned to its parent.' : 'Processing entered a reusable workflow. Its steps appear in this timeline too.' }
      default: return { title: `${completed ? 'Step completed' : 'Step started'}: ${label}`, description: completed ? 'This workflow step finished.' : 'This workflow step is in progress.' }
    }
  }
  return { title: readableLabel(event.eventType) || 'Workflow update', description: 'An execution update was recorded. Technical details contain the original event.' }
}

function text(event: ExecutionTimelineEvent, key: string) {
  const value = event.details?.[key]
  return typeof value === 'string' && value.trim() && value !== event.activityId ? value.trim() : undefined
}
