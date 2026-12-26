import { useEffect, useState } from 'react'
import { QueryClient, QueryClientProvider, useQuery, useQueryClient } from '@tanstack/react-query'
import { followModuleChanges } from '../platform/live'
import { api, ApiClientError } from '../api/client'
import type { BusinessCase, ExecutionTimelineEvent, WorkflowTask, GroupVotingStage } from '../api/types'
import type { ApprovalPlan } from '../case/workflowView'
import { approvalStepName, detailText } from '../case/workflowView'

import { DirectoryUserName } from './DirectoryUserName'
import { stepDisplayName } from './timelinePresentation'

interface Props {
  plan?: ApprovalPlan
  tasks: WorkflowTask[]
  events: ExecutionTimelineEvent[]
  caseStatus: BusinessCase['status']
  processInstanceId?: string
  groupStages?: GroupVotingStage[]
}

export function CaseApprovalProgress(props: Props) {
  return props.processInstanceId ? <VotingProgressQuery {...props} /> : <ApprovalProgressContent {...props} />
}
function VotingProgressQuery(props: Props) {
  const [client] = useState(() => new QueryClient({ defaultOptions: { queries: { retry: 1 } } }))
  useEffect(() => () => client.clear(), [client])
  return <QueryClientProvider client={client}><VotingProgress {...props} /></QueryClientProvider>
}
function VotingProgress(props: Props) {
  const cache = useQueryClient()
  const hasVoting = !!props.plan?.steps.some(step => step.approvalsRequired) || props.tasks.some(task => task.groupVoting)
    || props.events.some(event => detailText(event, 'groupVotingStageId'))
  const stages = useQuery({ queryKey: ['group-voting', props.processInstanceId, props.tasks.map(task => task.id).join(',')],
    queryFn: async ({ signal }) => {
      try { return await api.groupVotingStages(props.processInstanceId!, signal) }
      catch (error) {
        if (error instanceof ApiClientError && error.status === 404) return []
        throw error
      }
    }, enabled: hasVoting, refetchInterval: query => query.state.data?.some(stage => ['PENDING', 'BLOCKED'].includes(stage.status)) ? 60000 : false,
    refetchIntervalInBackground: false })
  const active = hasVoting && (!stages.data || stages.data.some(stage => ['PENDING', 'BLOCKED'].includes(stage.status)))
  useEffect(() => {
    if (!active) return
    const lifetime = new AbortController()
    void followModuleChanges('workflow', 'processInstanceId=' + encodeURIComponent(props.processInstanceId!), lifetime.signal,
      () => { void cache.invalidateQueries({ queryKey: ['group-voting', props.processInstanceId] }) })
    return () => lifetime.abort()
  }, [active, cache, props.processInstanceId])
  return <ApprovalProgressContent {...props} groupStages={stages.data ?? []} votingUnavailable={stages.isError || stages.isPending} />
}
function ApprovalProgressContent({ plan, tasks, events, caseStatus, groupStages = [], votingUnavailable = false }: Props & { votingUnavailable?: boolean }) {
  const [detailsExpanded, setDetailsExpanded] = useState(false)
  const decisions = uniqueDecisions(events)
  const groupTasks = new Set(groupStages.flatMap(stage => stage.members.map(member => member.taskId)))
  const ordinaryDecisions = decisions.filter(event => !detailText(event, 'groupVotingStageId') && !groupTasks.has(event.taskId) && !plan?.steps.some(step => step.approvalsRequired
    && step.activityId === event.activityId && step.workflowKey === event.workflowKey && step.workflowVersion === event.workflowVersion))
  const approved = ordinaryDecisions.filter(event => event.eventType === 'TASK_APPROVED')
  const rejected = ordinaryDecisions.filter(event => event.eventType === 'TASK_REJECTED')
  const approvedCount = approved.length + groupStages.reduce((sum, stage) => sum + stage.approvals, 0)
  const required = Math.max(plan?.steps.reduce((sum, step) => sum + (step.approvalsRequired || 1), 0) ?? 0,
    ordinaryDecisions.length + tasks.filter(task => !task.groupVoting).length + groupStages.reduce((sum, stage) => sum + stage.approvalsRequired, 0))
  const isRejected = rejected.length > 0 || groupStages.some(stage => stage.status === 'REJECTED') || caseStatus === 'REJECTED'
  const approvalFinished = isRejected || ['APPROVED', 'COMPLETED', 'CANCELLED'].includes(caseStatus)
  const pending = approvalFinished ? 0 : Math.max(required - approvedCount, 0)
  const routeUnresolved = plan?.routeResolved === false || (votingUnavailable && (!!plan?.steps.some(step => step.approvalsRequired) || tasks.some(task => task.groupVoting)))
  const routePending = routeUnresolved && !approvalFinished
  let requiredLabel: number | string = required
  if (routeUnresolved) requiredLabel = approvalFinished ? 'Unavailable' : 'Route pending'

  return <section className="runtime-section case-approval-progress">
    <div className="section-heading">
      <div><h2>Approval progress</h2><p>Who has decided and whose approval is still pending.</p></div>
    </div>
    {votingUnavailable && (plan?.steps.some(step => step.approvalsRequired) || tasks.some(task => task.groupVoting)) &&
      <p role="status">Group voting progress is being refreshed. If it does not appear, refresh this page.</p>}
    <div className="approval-progress-summary" aria-label="Approval totals">
      <ProgressStat label="Required approvals" value={requiredLabel} />
      <ProgressStat label="Approved" value={approvedCount} tone="approved" />
      <ProgressStat label="Pending" value={routePending ? 'Route pending' : pending} tone="pending" />
    </div>
    {groupStages.map(stage => <article className="card" key={stage.id} aria-label={`${stage.name} group voting`}>
      <h3>{stage.name} · {stage.groupName}</h3>
      <p>{stageLabels[stage.status]} · {stage.approvals} / {stage.approvalsRequired} approvals · {stage.rejections} / {stage.rejectionsRequired} rejections</p>
      {stage.blockedReason && <p role="status">{stage.blockedReason}. No automatic escalation is configured.</p>}
      <ul>{stage.members.map(member => <li key={member.userId}>{member.name}: {memberDecisionLabel(member.approved, stage.status)}</li>)}</ul>
      <p className="help">The original case creator is excluded. One vote per eligible member; the first threshold reached decides this step.</p>
    </article>)}
    <button type="button" className="secondary-button approval-details-toggle" aria-expanded={detailsExpanded}
      aria-controls="case-approval-details" onClick={() => setDetailsExpanded((current) => !current)}>
      {detailsExpanded ? 'Hide approval details' : 'Show approval details'}
    </button>
    {detailsExpanded && <div id="case-approval-details" className="approval-progress-details">
      {routeUnresolved && <p className="help">{approvalFinished ? 'The required total could not be determined from this execution’s route history.' : 'The required total depends on routing or repeated approval steps. Currently actionable approvals are listed below.'}</p>}
      {plan?.routeDependent && !routeUnresolved && <p className="help">Required approvals follow this case’s selected route, including later sequential steps. Approvals on other routes are excluded.</p>}
      {!plan?.routeDependent && required > 0 && <p className="help">Required approvals are counted from the exact published main workflow and its pinned reusable workflows.</p>}
      {!approvalFinished && !routePending && pending > tasks.length && <p className="help">Pending counts all remaining required decisions. Later sequential approval steps will appear below when they become active.</p>}
      {isRejected && <p className="help">{groupStages.length ? 'No further approvals are pending because the case reached a rejection outcome.' : 'No further approvals are pending because an approver rejected the case.'}</p>}
      {required === 0 && <p className="muted">This workflow has no configured approval steps.</p>}
      {(approved.length > 0 || rejected.length > 0 || tasks.length > 0) && <div className="approval-progress-columns">
        <div>
          <h3>Completed decisions</h3>
          {decisions.length === 0 ? <p className="muted">No approval decision has been recorded yet.</p> : <ul className="approval-person-list">
            {decisions.map((event) => {
              const person = detailText(event, 'assignee') || event.actor || 'Recorded approver'
              const approvedDecision = event.eventType === 'TASK_APPROVED'
              return <li key={event.id}>
                <span className={`approval-decision-icon ${approvedDecision ? 'approved' : 'rejected'}`} aria-hidden="true">{approvedDecision ? '✓' : '×'}</span>
                <div><strong><DirectoryUserName id={person} /></strong><span>{approvedDecision ? 'Approved' : 'Rejected'} · {approvalStepName(plan, event)}</span><time dateTime={event.occurredAt}>{new Date(event.occurredAt).toLocaleString()}</time></div>
              </li>
            })}
          </ul>}
        </div>
        <div>
          <h3>Currently awaiting action</h3>
          {approvalFinished || tasks.length === 0 ? <p className="muted">No approval task is currently awaiting action.</p> : <ul className="approval-person-list">
            {tasks.map((task) => <li key={task.id}>
              <span className="approval-decision-icon pending" aria-hidden="true">…</span>
              <div><strong>{pendingOwner(task)}</strong><span>Waiting for · {stepDisplayName(task.name, task.taskDefinitionKey)}</span><time dateTime={task.createdAt}>Since {new Date(task.createdAt).toLocaleString()}</time></div>
            </li>)}
          </ul>}
        </div>
      </div>}
    </div>}
  </section>
}

const stageLabels: Record<GroupVotingStage['status'], string> = {
  BLOCKED: 'Paused', PENDING: 'Approval in progress', APPROVED: 'Approved', REJECTED: 'Rejected',
}

function memberDecisionLabel(approved: boolean | null | undefined, status: GroupVotingStage['status']) {
  if (approved === true) return 'Approved'
  if (approved === false) return 'Rejected'
  if (status === 'PENDING') return 'Awaiting approval'
  if (status === 'BLOCKED') return 'Approval paused'
  return 'No longer required'
}

function ProgressStat({ label, value, tone = '' }: { label: string; value: number | string; tone?: string }) {
  return <div className={`approval-progress-stat ${tone}`}><strong>{value}</strong><span>{label}</span></div>
}

function uniqueDecisions(events: ExecutionTimelineEvent[]) {
  const decisions = new Map<string, ExecutionTimelineEvent>()
  events.filter((event) => event.eventType === 'TASK_APPROVED' || event.eventType === 'TASK_REJECTED')
    .forEach((event) => {
      const key = event.taskId || event.id
      if (!decisions.has(key)) decisions.set(key, event)
    })
  return [...decisions.values()]
}

function pendingOwner(task: WorkflowTask) {
  if (task.assignee) return <DirectoryUserName id={task.assignee} />
  if (task.candidateGroups.length === 1) return `Any member of ${task.candidateGroups[0]}`
  if (task.candidateGroups.length > 1) return `Any member of ${task.candidateGroups.join(', ')}`
  return 'Unassigned'
}
