import { useEffect, useRef, useState } from 'react'
import { api } from '../../../../flowable-shared-components/src/api/client'
import type { ExecutionIncident, ExecutionIncidentDetail } from '../../../../flowable-shared-components/src/api/types'
import { DirectoryUserName } from '../../../../flowable-shared-components/src/components/DirectoryUserName'
import { categoryLabel, incidentActivityLabel, IncidentRecovery, statusLabels } from './incidentPresentation'

const date = (value: string) => new Date(value).toLocaleString()

export function IncidentDetailsDialog({ incident, onClose }: { incident: ExecutionIncident; onClose(): void }) {
  const [detail, setDetail] = useState<ExecutionIncidentDetail>()
  const [error, setError] = useState('')
  const [attempt, setAttempt] = useState(0)
  const dialog = useRef<HTMLElement>(null)
  useEffect(() => {
    let current = true
    setDetail(undefined); setError('')
    api.executionIncident(incident.id).then(value => { if (current) setDetail(value) })
      .catch(reason => { if (current) setError(reason instanceof Error ? reason.message : 'Could not load incident history.') })
    return () => { current = false }
  }, [incident.id, attempt])
  useEffect(() => {
    const previous = document.activeElement as HTMLElement | null
    dialog.current?.focus()
    return () => previous?.focus()
  }, [])
  const item = detail?.incident || incident
  return <div className="modal-backdrop"><section className="configuration-dialog incident-details-dialog" role="dialog" aria-modal="true"
    aria-label="Incident details and history" ref={dialog} tabIndex={-1} onKeyDown={event => {
      if (event.key === 'Escape') onClose()
      if (event.key !== 'Tab') return
      const controls = Array.from(dialog.current?.querySelectorAll<HTMLElement>('button:not(:disabled), a[href]') || [])
      const first = controls[0], last = controls[controls.length - 1]
      if (event.shiftKey && (document.activeElement === first || document.activeElement === dialog.current)) { event.preventDefault(); last?.focus() }
      else if (!event.shiftKey && (document.activeElement === last || document.activeElement === dialog.current)) { event.preventDefault(); first?.focus() }
    }}>
    <div className="page-heading"><div><h2>Incident details and history</h2><p>{item.safeMessage}</p></div><button type="button" onClick={onClose}>Close</button></div>
    <div className="incident-details-content">
      <dl className="execution-history-details">
        <dt>Incident ID</dt><dd>{item.id}</dd><dt>Error code</dt><dd>{item.errorCode}</dd>
        <dt>Category</dt><dd>{categoryLabel(item.category)}</dd><dt>Severity</dt><dd>{item.severity}</dd>
        <dt>Status</dt><dd>{statusLabels[item.status] || item.status}</dd><dt>Recorded occurrences</dt><dd>{item.attemptCount}</dd>
        <dt>First occurred</dt><dd>{date(item.firstOccurredAt)}</dd><dt>Last occurred</dt><dd>{date(item.lastOccurredAt)}</dd>
        {item.workflowKey && <><dt>Workflow</dt><dd>{item.workflowKey} · v{item.workflowVersion}</dd></>}
        {item.caseNumber && <><dt>Case number</dt><dd>{item.caseNumber}</dd></>}
        {item.businessKey && <><dt>Business reference</dt><dd>{item.businessKey}</dd></>}
        {item.processInstanceId && <><dt>Process ID</dt><dd>{item.processInstanceId}</dd></>}
        {item.rootProcessInstanceId && <><dt>Root process ID</dt><dd>{item.rootProcessInstanceId}</dd></>}
        {item.activityId && <><dt>Affected step / event</dt><dd>{incidentActivityLabel(item)}</dd>
          {item.activityType && <><dt>Step / event type</dt><dd>{item.activityType}</dd></>}
          <dt>Activity ID</dt><dd>{item.activityId}</dd></>}
        {item.taskId && <><dt>Task ID</dt><dd>{item.taskId}</dd></>}
        {item.jobId && <><dt>Job ID</dt><dd>{item.jobId}</dd></>}
        {item.lastTraceId && <><dt>Trace ID</dt><dd>{item.lastTraceId}</dd></>}
        {item.exceptionClass && <><dt>Exception class</dt><dd>{item.exceptionClass}</dd></>}
        {item.resolvedAt && <><dt>Resolved</dt><dd>{date(item.resolvedAt)}{item.resolvedBy && <> by <DirectoryUserName id={item.resolvedBy} /></>}</dd></>}
      </dl>
      <p><IncidentRecovery incident={item} /></p>
      <h3>Occurrence and recovery history</h3>
      {!detail && !error && <p role="status">Loading incident history…</p>}
      {error && <><div className="alert error" role="alert">{error}</div><button type="button" onClick={() => setAttempt(value => value + 1)}>Retry loading history</button></>}
      {detail?.events.length === 0 && <p>No history events were returned.</p>}
      <ol className="incident-history">{detail?.events.map(event => <li key={event.id}>
        <strong>{event.action.replaceAll('_', ' ').toLowerCase()}</strong><time dateTime={event.occurredAt}>{date(event.occurredAt)}</time>
        <p>{event.summary}</p><small>Occurrence {event.attempt} · <DirectoryUserName id={event.actor} />{event.traceId && ` · Trace ${event.traceId}`}</small>
      </li>)}</ol>
    </div>
  </section></div>
}
