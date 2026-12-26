import { Link, useLocation } from 'react-router-dom'
import { processExecutionPath } from './processNavigation'
import type { ExecutionIncident } from '../../../../flowable-shared-components/src/api/types'

export const categoryLabels: Record<string, string> = {
  PROCESS_START: 'Workflow start', TASK_CLAIM: 'Task claim', TASK_COMPLETION: 'Task completion',
  TASK_ASSIGNMENT: 'Task assignment', ASYNC_JOB: 'Async job', DEAD_LETTER_JOB: 'Dead-letter job',
  NOTIFICATION: 'Notification', EXECUTION_FAILURE: 'Other execution failure',
}
export const statusLabels: Record<ExecutionIncident['status'], string> = {
  OPEN: 'Open', DEAD_LETTERED: 'Dead-lettered', RETRY_QUEUED: 'Retry queued', RESOLVED: 'Resolved',
}
export function categoryLabel(value: string) { return categoryLabels[value] || value.replaceAll('_', ' ').toLowerCase() }

export function incidentActivityLabel(incident: ExecutionIncident) {
  if (incident.activityName && incident.activityName !== incident.activityId) return incident.activityName
  if (incident.activityType) return incident.activityType
  if (incident.activityId) return 'Workflow step name unavailable'
  return incident.processInstanceId || incident.rootProcessInstanceId ? 'Workflow execution' : 'No process instance was created'
}

export function incidentRecoveryPath(incident: ExecutionIncident, returnTo?: string) {
  const query = new URLSearchParams()
  if (incident.caseNumber) {
    query.set('businessKey', incident.caseNumber)
    query.set('origin', 'CASE')
  } else {
    query.set('incidentId', incident.id)
  }
  if (returnTo?.split(/[?#]/, 1)[0] === '/workflow/dead-letters') query.set('returnTo', returnTo)
  return `/workflow/executions${query.size ? `?${query}` : ''}`
}

export function IncidentRecovery({ incident }: { incident: ExecutionIncident }) {
  const location = useLocation()
  if (incident.status === 'RESOLVED') return null
  if (incident.category === 'NOTIFICATION') return <span className="muted">Check Notification Service delivery status; workflow retry cannot recover email.</span>
  if (incident.status === 'RETRY_QUEUED') return <span className="muted">Waiting for retry outcome</span>
  const processId = incident.processInstanceId || incident.rootProcessInstanceId
  if (incident.category.startsWith('TASK_') && processId) return <Link to={processExecutionPath(processId, location.pathname + location.search + location.hash)}>Open task execution</Link>
  return <Link to={incidentRecoveryPath(incident, location.pathname + location.search + location.hash)}>Review recovery in Execution Monitor</Link>
}
