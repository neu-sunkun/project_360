import { useId, useRef, useState } from 'react'
import type { ExecutionTimelineEvent, PageResponse } from '../api/types'
import type { ApprovalPlan } from '../case/workflowView'
import { approvalStepName, detailText } from '../case/workflowView'

import { stepDisplayName, type TimelineSteps } from './timelinePresentation'
import { assigneeDisplayName } from '../case/testAssignees'
import { DirectoryUserText } from './DirectoryUserName'
import { useHistoryOverflow } from './useHistoryOverflow'

interface Props {
  steps?: TimelineSteps
  workflowNames?: Record<string, string>
  page?: PageResponse<ExecutionTimelineEvent>
  plan?: ApprovalPlan
  loading: boolean
  onLoadMore: (pageNumber: number) => Promise<PageResponse<ExecutionTimelineEvent> | undefined>
}

export function CaseProcessTimeline({ page, plan, steps = {}, workflowNames = {}, loading, onLoadMore }: Props) {
  const [visibleCount, setVisibleCount] = useState(3)
  const [expanding, setExpanding] = useState(false)
  const pending = useRef(false)
  const start = useRef<HTMLDivElement>(null)
  const timelineId = useId()
  const showTop = useHistoryOverflow(start, visibleCount > 3)
  if (loading && !page) return <p className="muted">Loading process timeline…</p>
  const items = page?.items ?? []
  function milestones(items: ExecutionTimelineEvent[]) {
    const recordedDecisionTasks = new Set(items
    .filter((event) => event.eventType === 'TASK_APPROVED' || event.eventType === 'TASK_REJECTED')
    .map((event) => event.taskId).filter(Boolean))
    return items
    .filter((event) => !(event.kind === 'ACTIVITY' && event.eventType === 'ACTIVITY_COMPLETED'
      && event.taskId && recordedDecisionTasks.has(event.taskId)))
    .map((event) => friendlyEvent(event, plan, steps, workflowNames)).filter(Boolean) as FriendlyEvent[]
  }
  const entries = milestones(items)
  const visibleEntries = entries.slice(0, visibleCount)
  const hasEarlierPages = Boolean(page && !page.last)
  const canExpand = visibleCount < entries.length || hasEarlierPages
  const expanded = visibleCount > 3
  async function showMore() {
    if (loading || pending.current || !page) return
    pending.current = true
    setExpanding(true)
    try {
      const nextCount = visibleCount === 3 ? 10 : visibleCount + 10
      let loaded = page
      // Engine-only events do not count towards a batch of business milestones.
      while (milestones(loaded.items).length < nextCount && !loaded.last) {
        const next = await onLoadMore(loaded.page + 1)
        if (!next || next.page <= loaded.page) return
        loaded = { ...next, items: [...loaded.items, ...next.items] }
      }
      if (milestones(loaded.items).length > visibleEntries.length) setVisibleCount(nextCount)
    } finally {
      pending.current = false
      setExpanding(false)
    }
  }

  return <div ref={start} id={timelineId} tabIndex={-1} className="case-process-timeline" aria-label="Case process timeline">
    {entries.length === 0 && <p className="muted">{hasEarlierPages ? 'No process milestones in the loaded events. Earlier events are available.' : 'No process milestones have been recorded yet.'}</p>}
    {visibleEntries.map((entry) => <article className={`case-process-entry ${entry.tone}`} key={entry.id}>
      <div className="case-process-marker" aria-hidden="true">{entry.icon}</div>
      <div><strong><DirectoryUserText text={entry.title} /></strong><p><DirectoryUserText text={entry.description} /></p><small><time dateTime={entry.occurredAt}>{new Date(entry.occurredAt).toLocaleString()}</time>{entry.workflow && <> · {entry.workflow}</>}</small></div>
    </article>)}
    {(canExpand || expanded) && <div className="execution-timeline-controls">
      {canExpand && <button type="button" aria-controls={timelineId} aria-expanded={expanded}
        onClick={() => void showMore()} disabled={loading || expanding}>{loading || expanding ? 'Loading…' : 'Show more events'}</button>}
      {showTop && <a href={`#${timelineId}`} onClick={(event) => {
        event.preventDefault()
        start.current?.scrollIntoView({ block: 'start' })
        start.current?.focus({ preventScroll: true })
      }}>Move to top</a>}
    </div>}
  </div>
}

interface FriendlyEvent {
  id: string
  title: string
  description: string
  occurredAt: string
  workflow?: string
  icon: string
  tone: string
}

function friendlyEvent(event: ExecutionTimelineEvent, plan: ApprovalPlan | undefined, steps: TimelineSteps, workflowNames: Record<string, string>): FriendlyEvent | undefined {
  const workflow = workflowNames[event.processInstanceId || ''] ? `${workflowNames[event.processInstanceId || '']}${event.workflowVersion ? ` v${event.workflowVersion}` : ''}` : undefined
  const step = steps[event.processInstanceId || '']?.[event.activityId || '']
  const activityName = stepDisplayName(step?.name || detailText(event, 'activityName') || detailText(event, 'taskName') || approvalStepName(plan, event), event.activityId, step?.type === 'userTask' || event.eventType.startsWith('TASK_') ? 'User task' : 'Workflow step')
  const actor = assigneeDisplayName(detailText(event, 'assignee') || event.actor || 'An approver')
  const isApproval = plan ? plan.steps.some((step) => step.activityId === event.activityId && (!event.workflowKey || step.workflowKey === event.workflowKey))
    : (!detailText(event, 'completionAction') || detailText(event, 'completionAction') === 'APPROVAL')

  switch (event.eventType) {
    case 'PROCESS_STARTED': return entry(event, 'Workflow started', 'The case entered its assigned workflow.', workflow, '▶', 'started')
    case 'PROCESS_COMPLETED': return entry(event, 'Workflow completed', 'All workflow processing for this path finished.', workflow, '✓', 'completed')
    case 'TASK_ASSIGNED': return entry(event, `Task assigned: ${activityName}`, `Assigned to ${assigneeDisplayName(String(event.details?.assignee || 'a user'))}.`, workflow, '>', 'active')
    case 'TASK_CLAIMED': return entry(event, `${actor} accepted the ${isApproval ? 'approval' : 'task'}`, `${activityName} is now assigned and ready for ${isApproval ? 'a decision' : 'work'}.`, workflow, '↳', 'active')
    case 'TASK_APPROVED': return entry(event, `${actor} approved`, `${activityName} was approved and the workflow continued.`, workflow, '✓', 'completed')
    case 'TASK_REJECTED': return entry(event, `${actor} rejected`, `${activityName} was rejected.`, workflow, '×', 'rejected')
    case 'TASK_COMPLETED': return entry(event, `Task completed: ${activityName}`, 'The configured user action finished.', workflow, '✓', 'completed')
    case 'TASK_EXPIRED': return entry(event, `Task expired: ${activityName}`, 'The task was not completed before its reminder deadline.', workflow, '×', 'rejected')
    case 'REMINDER_FINAL_TRIGGERED': return entry(event, 'Final reminder queued', 'The final reminder was queued; the grace period has started.', workflow, '✉', 'active')
    case 'REMINDER_EXHAUSTED': return entry(event, 'Case rejected after reminder deadline', 'The pending work was not completed within the configured reminder period.', workflow, '×', 'rejected')
    case 'REMINDER_SCHEDULED': return entry(event, 'Task reminder scheduled', 'A reminder was scheduled for the pending task.', workflow, '◷', 'active')
    case 'REMINDER_TRIGGERED': return entry(event, 'Task reminder sent for delivery', 'The reminder was added to the notification delivery queue.', workflow, '✉', 'active')
    case 'REMINDER_CANCELLED': return entry(event, 'Task reminder cancelled', 'The task finished before the reminder was due.', workflow, '✓', 'completed')
    case 'REMINDER_SKIPPED': return entry(event, 'Task reminder skipped', 'The task was no longer pending when the reminder was due.', workflow, '–', 'completed')
  }

  if (event.kind === 'INCIDENT') return entry(event, 'Workflow needs attention', 'Open the process execution details for more information.', workflow, '!', 'rejected')
  if (event.kind !== 'ACTIVITY') return entry(event, humanize(event.eventType), 'A workflow update was recorded.', workflow, '•', 'active')

  const activityType = detailText(event, 'activityType')
  if (activityType === 'sequenceFlow' || activityType === 'process' || activityType === 'exclusiveGateway'
      || activityType === 'parallelGateway' || activityType === 'startEvent' || activityType === 'endEvent') return undefined
  if (activityType === 'userTask') {
    if (!isApproval) return entry(event, event.eventType === 'ACTIVITY_STARTED' ? `Waiting for work: ${activityName}` : `Task finished: ${activityName}`, 'The workflow requires a user to complete the configured action.', workflow, '•', 'active')
    if (event.eventType === 'ACTIVITY_STARTED') return entry(event, `Waiting for approval: ${activityName}`, 'The workflow is waiting for the named person or eligible group to decide.', workflow, '…', 'active')
    return entry(event, `Approval step finished: ${activityName}`, 'The approval task was completed.', workflow, '✓', 'completed')
  }
  if (activityType === 'callActivity') {
    return entry(event, event.eventType === 'ACTIVITY_COMPLETED' ? `Reusable workflow finished: ${activityName}` : `Reusable workflow started: ${activityName}`,
      event.eventType === 'ACTIVITY_COMPLETED' ? 'Processing returned to the main workflow.' : 'The case moved into a reusable workflow.', workflow,
      event.eventType === 'ACTIVITY_COMPLETED' ? '✓' : '↳', event.eventType === 'ACTIVITY_COMPLETED' ? 'completed' : 'active')
  }
  return entry(event, event.eventType === 'ACTIVITY_COMPLETED' ? `Completed: ${activityName}` : `Current step: ${activityName}`,
    event.eventType === 'ACTIVITY_COMPLETED' ? 'This workflow step finished.' : 'This workflow step is in progress.', workflow,
    event.eventType === 'ACTIVITY_COMPLETED' ? '✓' : '•', event.eventType === 'ACTIVITY_COMPLETED' ? 'completed' : 'active')
}

function entry(event: ExecutionTimelineEvent, title: string, description: string, workflow: string | undefined,
  icon: string, tone: string): FriendlyEvent {
  return { id: event.id, title, description, occurredAt: event.occurredAt, workflow, icon, tone }
}

function humanize(value: string) {
  const normalized = value.replaceAll('_', ' ').replace(/([a-z])([A-Z])/g, '$1 $2').trim()
  return normalized ? normalized[0].toUpperCase() + normalized.slice(1).toLowerCase() : 'Workflow update'
}
