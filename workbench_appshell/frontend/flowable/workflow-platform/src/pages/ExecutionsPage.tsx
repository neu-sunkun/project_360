import { useCallback, useEffect, useState } from 'react'
import { Link, useLocation, useSearchParams } from 'react-router-dom'
import { incidentMonitorReturnTarget, processExecutionPath } from './processNavigation'
import { WorkflowBackLink } from '../components/WorkflowBackLink'
import { useStatusRefresh } from '../../../../flowable-shared-components/src/components/useStatusRefresh'
import { api } from '../../../../flowable-shared-components/src/api/client'
import type { ExecutionFilters, ExecutionOrigin, ExecutionSummary } from '../../../../flowable-shared-components/src/api/types'
import { ExecutionRestartDialog } from '../../../../flowable-shared-components/src/components/ExecutionRestartDialog'
import { workflowPlatformRuntime } from '../../../../flowable-shared-components/src/platform/runtime'

const DEFAULT_PAGE_SIZE = 25

interface FilterDraft {
  workflowKey: string
  businessKey: string
  status: '' | 'ACTIVE' | 'COMPLETED' | 'FAILED'
  origin: '' | Exclude<ExecutionOrigin, 'UNKNOWN'>
  startedFrom: string
  startedTo: string
  hasActiveIncident: boolean
}

const emptyFilters: FilterDraft = {
  workflowKey: '', businessKey: '', status: '', origin: '', startedFrom: '', startedTo: '',
  hasActiveIncident: false,
}

export function ExecutionsPage() {
  const location = useLocation()
  const [pageSize, setPageSize] = useState(DEFAULT_PAGE_SIZE)
  return <ExecutionMonitor key={location.search} pageSize={pageSize} setPageSize={setPageSize} />
}

function ExecutionMonitor({ pageSize, setPageSize }: { pageSize: number; setPageSize(size: number): void }) {
  const location = useLocation()
  const [, setSearchParams] = useSearchParams()
  const returnTo = location.pathname + location.search + location.hash
  const backToIncidents = incidentMonitorReturnTarget(location.search)
  const [items, setItems] = useState<ExecutionSummary[]>([])
  const [filters] = useState<ExecutionFilters>(() => filtersFromSearch(location.search))
  const [draft, setDraft] = useState<FilterDraft>(() => ({
    ...emptyFilters, ...filters, workflowKey: filters.workflowKey || '', businessKey: filters.businessKey || '',
    status: filters.status || '', origin: filters.origin || '', hasActiveIncident: Boolean(filters.hasActiveIncident),
    startedFrom: localDate(filters.startedFrom), startedTo: localDate(filters.startedTo, true),
  }))
  const [page, setPage] = useState(0)
  const [totalElements, setTotalElements] = useState(0)
  const [totalPages, setTotalPages] = useState(0)
  const [loading, setLoading] = useState(true)
  const [error, setError] = useState('')
  const [selectedFailure, setSelectedFailure] = useState<ExecutionSummary>()
  const [notice, setNotice] = useState('')
  const canRestart = workflowPlatformRuntime().roles.some(role => role.toLowerCase() === 'superadmin')

  const load = useCallback(async () => {
    setLoading(true)
    setError('')
    try {
      const result = await api.listExecutions(filters, page, pageSize)
      if (result.items.length === 0 && page > 0 && result.totalPages > 0) {
        setPage(result.totalPages - 1)
        return
      }
      setItems(result.items)
      setTotalElements(result.totalElements)
      setTotalPages(result.totalPages)
    } catch (reason) {
      setError(reason instanceof Error ? reason.message : 'Could not load workflow executions')
    } finally {
      setLoading(false)
    }
  }, [filters, page, pageSize])

  useEffect(() => { void load() }, [load])
  useStatusRefresh(load, loading)

  function applyFilters(event: React.FormEvent) {
    event.preventDefault()
    setPage(0)
    const next: ExecutionFilters = {
      incidentId: filters.incidentId,
      workflowKey: draft.workflowKey.trim() || undefined,
      businessKey: draft.businessKey.trim() || undefined,
      status: draft.status || undefined,
      origin: draft.origin || undefined,
      startedFrom: startOfDay(draft.startedFrom),
      startedTo: startOfNextDay(draft.startedTo),
      hasActiveIncident: draft.hasActiveIncident || undefined,
    }
    const query = new URLSearchParams()
    Object.entries(next).forEach(([key, value]) => { if (value) query.set(key, String(value)) })
    //if (backToIncidents) query.set('returnTo', backToIncidents.to)
    setSearchParams(query)
  }

  function clearFilters() {
    setDraft(emptyFilters)
    setPage(0)
    setSearchParams({})
  }

  const firstRow = totalElements === 0 ? 0 : page * pageSize + 1
  const lastRow = Math.min((page + 1) * pageSize, totalElements)

  return <main className="page responsive-page executions-page">
    <div className='runtime-navigation'>{backToIncidents && <WorkflowBackLink to={backToIncidents.to}>← Back to Workflow Incidents</WorkflowBackLink>}</div>
    <div className="page-heading executions-heading">      
        <div className="eyebrow">Operate
        <h1>Execution monitor</h1><p>Find case, test and API-started workflow executions.</p>      
        </div>        
      <button type="button" className='primary-button' onClick={() => void load()} disabled={loading}>Refresh</button>
    </div>

    <form className="card execution-filters" aria-label="Execution filters" onSubmit={applyFilters}>
      <label>Workflow key<input value={draft.workflowKey} onChange={(event) => setDraft({ ...draft, workflowKey: event.target.value })} /></label>
      <label>Business key<input value={draft.businessKey} onChange={(event) => setDraft({ ...draft, businessKey: event.target.value })} /></label>
      <label>Status<select value={draft.status} onChange={(event) => setDraft({ ...draft, status: event.target.value as FilterDraft['status'] })}>
        <option value="">All statuses</option><option value="ACTIVE">Active</option><option value="COMPLETED">Completed</option><option value="FAILED">Error</option>
      </select></label>
      <label>Origin<select value={draft.origin} onChange={(event) => setDraft({ ...draft, origin: event.target.value as FilterDraft['origin'] })}>
        <option value="">All origins</option><option value="CASE">Case</option><option value="TEST">Test</option><option value="API">API</option>
      </select></label>
      <label>Started from<input type="date" value={draft.startedFrom} onChange={(event) => setDraft({ ...draft, startedFrom: event.target.value })} /></label>
      <label>Started to<input type="date" value={draft.startedTo} onChange={(event) => setDraft({ ...draft, startedTo: event.target.value })} /></label>
      <label className="execution-incident-filter"><input type="checkbox" checked={draft.hasActiveIncident}
        onChange={(event) => setDraft({ ...draft, hasActiveIncident: event.target.checked })} />Active incidents only</label>
      <div className="execution-filter-actions">
        <button type="button" className='reject-button' onClick={clearFilters}>Clear</button>
       <button type="submit" className="primary-button">Apply filters</button>
      </div>
    </form>

    {filters.incidentId && <p role="status" className="muted">Showing only the execution related to the selected incident. Clear filters to show all executions.</p>}
    {error && <div className="alert error" role="alert">{error}</div>}
    {notice && <div className="alert success" role="status">{notice}</div>}
    <div className="workflow-table responsive-data-list execution-table" role="table" aria-label="Workflow executions" tabIndex={0}>
      <div className="table-row table-head" role="row">
        <span role="columnheader">Started / attempted</span><span role="columnheader">Workflow</span><span role="columnheader">Reference</span>
        <span role="columnheader">Origin</span><span role="columnheader">Status</span><span role="columnheader">Incidents</span><span role="columnheader">Action</span>
      </div>
      {loading && items.length === 0 && <div className="loading">Loading executions…</div>}
      {!loading && items.length === 0 && <div className="empty-state"><h2>No executions found</h2><p>Adjust the filters or start a published workflow.</p></div>}
      {items.map((item) => <div className="table-row" role="row" key={item.processInstanceId || item.failureId}>
        <span role="cell" data-label="Started / attempted"><strong>{new Date(item.startedAt).toLocaleString()}</strong><small>{item.processInstanceId ? formatDuration(item.durationMillis) : 'Start attempt'}</small></span>
        <span role="cell" data-label="Workflow"><strong>{item.workflowName}</strong><small>{item.workflowKey} · {item.workflowVersion === 0 && item.origin === 'TEST' ? 'Submitted draft test' : `v${item.workflowVersion}`}</small></span>
        <span role="cell" data-label="Reference"><strong>{item.businessKey || '—'}</strong><small>{item.processInstanceId || 'No process instance was created'}</small></span>
        <span role="cell" data-label="Origin"><span className="badge">{originLabel(item.origin)}</span>{item.originReference && <small>Ref {item.originReference}</small>}</span>
        <span role="cell" data-label="Status"><span className={`badge ${item.status === 'FAILED' ? 'severity-error' : item.status === 'COMPLETED' ? 'published' : 'draft'}`}>{item.status === 'FAILED' ? 'Error' : item.status}</span>{item.recoveryStatus === 'RETRY_QUEUED' && <small>Retry queued</small>}<small>{item.currentStep || (item.status === 'COMPLETED' ? 'Finished' : 'Running')}</small>{item.failureMessage && <small>{item.failureMessage}</small>}</span>
        <span role="cell" data-label="Incidents">{item.activeIncidentCount > 0
          ? <><span className={`badge severity-${item.highestIncidentSeverity?.toLowerCase()}`}>{item.activeIncidentCount} active</span><small>{item.highestIncidentSeverity}</small></>
          : <span className="muted">None</span>}</span>
        <span className="row-actions execution-row-actions" role="cell" data-label="Action">
          {item.processInstanceId && <Link className="primary-button compact-button" to={processExecutionPath(item.processInstanceId, returnTo)}>{item.recoveryAction === 'TASK_OR_RUNNING_JOB' ? 'Open execution to retry' : 'View execution'}</Link>}
          {item.recoveryAction?.startsWith('NOTIFICATION_') && <span className="muted">Check Notification Service intake and delivery status.</span>}
          {item.failureId && canRestart && item.recoveryAction !== 'TASK_OR_RUNNING_JOB' && !item.recoveryAction?.startsWith('NOTIFICATION_') && item.recoveryStatus !== 'RETRY_QUEUED' && <button type="button" className="primary-button compact-button" onClick={() => { setNotice(''); setSelectedFailure(item) }}>{item.recoveryAction === 'JOB' ? 'Retry workflow step' : 'Restart'}</button>}
          {!item.processInstanceId && <Link className="compact-button" to={`/workflow/workflows/${item.workflowDefinitionId}/versions/${item.workflowVersion}`}>View workflow</Link>}
        </span>
      </div>)}
    </div>

    <div className="case-pagination execution-pagination" aria-label="Execution pagination">
      <span className="case-pagination-summary">{firstRow.toLocaleString()}–{lastRow.toLocaleString()} of {totalElements.toLocaleString()} executions</span>
      <label className="case-page-size">Rows<select value={pageSize} onChange={(event) => { setPageSize(Number(event.target.value)); setPage(0) }}>
        <option value={25}>25</option><option value={50}>50</option><option value={100}>100</option>
      </select></label>
      <div className="case-pagination-buttons">
        <button type="button" className="pagination-direction-button" disabled={page === 0 || loading} onClick={() => setPage((current) => current - 1)}>Previous</button>
        <span className="case-pagination-current">Page {totalPages === 0 ? 0 : page + 1} of {totalPages}</span>
        <button type="button" className="pagination-direction-button" disabled={page >= totalPages - 1 || loading || totalPages === 0} onClick={() => setPage((current) => current + 1)}>Next</button>
      </div>
    </div>
    {selectedFailure && <ExecutionRestartDialog item={selectedFailure} onClose={() => setSelectedFailure(undefined)} onRecovered={(message) => { setSelectedFailure(undefined); setNotice(message); void load() }} />}
  </main>
}

function filtersFromSearch(search: string): ExecutionFilters {
  const query = new URLSearchParams(search)
  const result: ExecutionFilters = {}
  for (const field of ['workflowKey', 'businessKey', 'incidentId'] as const) {
    const value = query.get(field)?.trim()
    if (value) result[field] = value
  }
  const status = query.get('status')
  if (status === 'ACTIVE' || status === 'COMPLETED' || status === 'FAILED') result.status = status
  const origin = query.get('origin')
  if (origin === 'CASE' || origin === 'TEST' || origin === 'API') result.origin = origin
  for (const field of ['startedFrom', 'startedTo'] as const) {
    const value = query.get(field)
    if (value && !Number.isNaN(Date.parse(value))) result[field] = value
  }
  if (query.get('hasActiveIncident') === 'true') result.hasActiveIncident = true
  return result
}

function localDate(value?: string, exclusiveEnd = false) {
  if (!value) return ''
  const date = new Date(value)
  if (exclusiveEnd) date.setDate(date.getDate() - 1)
  return `${date.getFullYear()}-${String(date.getMonth() + 1).padStart(2, '0')}-${String(date.getDate()).padStart(2, '0')}`
}

function startOfDay(value: string) {
  return value ? new Date(`${value}T00:00:00`).toISOString() : undefined
}

function startOfNextDay(value: string) {
  if (!value) return undefined
  const date = new Date(`${value}T00:00:00`)
  date.setDate(date.getDate() + 1)
  return date.toISOString()
}

function formatDuration(value?: number) {
  if (value === undefined) return 'Duration unavailable'
  if (value < 60_000) return `${Math.max(1, Math.round(value / 1000))} sec`
  if (value < 3_600_000) return `${Math.round(value / 60_000)} min`
  return `${Math.round(value / 3_600_000)} hr`
}

function originLabel(origin: ExecutionOrigin) {
  return origin === 'UNKNOWN' ? 'Legacy / unknown' : origin[0] + origin.slice(1).toLowerCase()
}
