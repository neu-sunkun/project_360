import { useState } from 'react'
import { DirectoryUserName } from './DirectoryUserName'
import { api } from '../api/client'
import type { ExecutionIncident, ExecutionIncidentDetail, PageResponse } from '../api/types'

interface Props {
  page?: PageResponse<ExecutionIncident>
  loading: boolean
  onLoadMore: () => void
}

export function ExecutionIncidents({ page, loading, onLoadMore }: Props) {
  if (loading && !page) return <p className="muted">Loading incidents…</p>
  if (!page || page.items.length === 0) return <p className="muted">No incidents were recorded for this execution.</p>

  return <div className="execution-incident-list" aria-label="Execution incidents">
    {page.items.map((incident) => <IncidentCard incident={incident} key={incident.id} />)}
    {!page.last && <button type="button" className="secondary-button" onClick={onLoadMore} disabled={loading}>
      {loading ? 'Loading…' : 'Load older incidents'}
    </button>}
  </div>
}

function IncidentCard({ incident }: { incident: ExecutionIncident }) {
  const [detail, setDetail] = useState<ExecutionIncidentDetail>()
  const [expanded, setExpanded] = useState(false)
  const [loading, setLoading] = useState(false)
  const [error, setError] = useState('')

  async function toggleHistory() {
    if (expanded) {
      setExpanded(false)
      return
    }
    setExpanded(true)
    if (detail) return
    setLoading(true)
    setError('')
    try { setDetail(await api.executionIncident(incident.id)) }
    catch (reason) { setError(reason instanceof Error ? reason.message : 'Could not load incident history') }
    finally { setLoading(false) }
  }

  return <article className="card execution-incident">
      <div className="execution-history-entry-heading">
        <div>
          <span className={`badge ${incident.status === 'RESOLVED' ? 'published' : 'incident-open'}`}>{incident.status}</span>
          <span className={`badge severity-${incident.severity.toLowerCase()}`}>{incident.severity}</span>
        </div>
        <time dateTime={incident.lastOccurredAt}>{new Date(incident.lastOccurredAt).toLocaleString()}</time>
      </div>
      <h3>{incident.errorCode}</h3>
      <p>{incident.safeMessage}</p>
      <dl className="execution-history-details">
        <dt>Category</dt><dd>{incident.category}</dd>
        <dt>Attempts</dt><dd>{incident.attemptCount}</dd>
        {incident.workflowKey && <><dt>Workflow</dt><dd>{incident.workflowKey} v{incident.workflowVersion}</dd></>}
        {incident.activityId && <><dt>Activity</dt><dd><code>{incident.activityId}</code></dd></>}
        {incident.taskId && <><dt>Task</dt><dd><code>{incident.taskId}</code></dd></>}
        {incident.lastTraceId && <><dt>Trace ID</dt><dd><code>{incident.lastTraceId}</code></dd></>}
        {incident.resolvedAt && <><dt>Resolved</dt><dd>{new Date(incident.resolvedAt).toLocaleString()} by <DirectoryUserName id={incident.resolvedBy || 'unknown'} /></dd></>}
      </dl>
      <button type="button" className="text-button incident-history-toggle" aria-expanded={expanded} onClick={() => void toggleHistory()}>
        {expanded ? 'Hide history' : 'View history'}
      </button>
      {expanded && <div className="incident-event-history">
        {loading && <p className="muted">Loading incident history…</p>}
        {error && <div className="inline-error" role="alert">{error}</div>}
        {detail?.events.map((event) => <div key={event.id}>
          <strong>{event.action}</strong><span>Attempt {event.attempt}</span>
          <time dateTime={event.occurredAt}>{new Date(event.occurredAt).toLocaleString()}</time>
          <small><DirectoryUserName id={event.actor} />{event.traceId ? ` · ${event.traceId}` : ''}</small>
        </div>)}
      </div>}
    </article>
}
