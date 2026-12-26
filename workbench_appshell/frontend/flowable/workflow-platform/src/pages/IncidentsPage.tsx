import { useCallback, useEffect, useRef, useState } from 'react'
import { Link, useLocation } from 'react-router-dom'
import { processExecutionPath } from './processNavigation'
import { api } from '../../../../flowable-shared-components/src/api/client'
import type { ExecutionIncident } from '../../../../flowable-shared-components/src/api/types'
import { useStatusRefresh } from '../../../../flowable-shared-components/src/components/useStatusRefresh'
import { IncidentDetailsDialog } from './IncidentDetailsDialog'
import { categoryLabel, categoryLabels, incidentActivityLabel, IncidentRecovery, statusLabels } from './incidentPresentation'

export function IncidentsPage() {
  const location = useLocation()
  const returnTo = location.pathname + location.search + location.hash
  const [items, setItems] = useState<ExecutionIncident[]>([])
  const [status, setStatus] = useState('')
  const [category, setCategory] = useState('')
  const [severity, setSeverity] = useState('')
  const [page, setPage] = useState(0)
  const [size, setSize] = useState(25)
  const [total, setTotal] = useState(0)
  const [pages, setPages] = useState(0)
  const [loading, setLoading] = useState(true)
  const [error, setError] = useState('')
  const [selected, setSelected] = useState<ExecutionIncident>()
  const sequence = useRef(0)
  const load = useCallback(async () => {
    const current = ++sequence.current
    setLoading(true)
    try {
      const result = await api.listIncidents({ status, category, severity }, page, size)
      if (current !== sequence.current) return
      if (page > 0 && page >= result.totalPages) { setPage(Math.max(0, result.totalPages - 1)); return }
      setItems(result.items); setTotal(result.totalElements); setPages(result.totalPages); setError('')
    } catch (reason) {
      if (current === sequence.current) setError(reason instanceof Error ? reason.message : 'Could not load workflow incidents.')
    } finally { if (current === sequence.current) setLoading(false) }
  }, [status, category, severity, page, size])
  useEffect(() => { void load(); return () => { sequence.current++ } }, [load])
  useStatusRefresh(load, loading || Boolean(selected))

  const categories = Array.from(new Set([...Object.keys(categoryLabels), ...items.map(item => item.category)]))
  return <main className="page responsive-page workflow-incidents-page">
    <div className="page-heading"><div><div className="eyebrow">Workflow operations</div><h1>Workflow Incidents</h1>
      <p>All recorded workflow failures, including resolved incidents and failures that never entered a dead-letter queue.</p></div>
      <button type="button" className="primary-button" disabled={loading} onClick={() => void load()}>Refresh</button></div>
    <div className="filter-bar incident-filters">
      <label>Status<select value={status} onChange={event => { setStatus(event.target.value); setPage(0) }}>
        <option value="">All statuses</option>{Object.entries(statusLabels).map(([value, label]) => <option key={value} value={value}>{label}</option>)}
      </select></label>
      <label>Category<select value={category} onChange={event => { setCategory(event.target.value); setPage(0) }}>
        <option value="">All categories</option>{categories.map(value => <option key={value} value={value}>{categoryLabel(value)}</option>)}
      </select></label>
      <label>Severity<select value={severity} onChange={event => { setSeverity(event.target.value); setPage(0) }}>
        <option value="">All severities</option><option value="WARNING">Warning</option><option value="ERROR">Error</option><option value="CRITICAL">Critical</option>
      </select></label>
      <button type="button" onClick={() => { setStatus(''); setCategory(''); setSeverity(''); setPage(0) }}>Clear filters</button>
      <span>Updates every 15 seconds while this page is visible.</span>
    </div>
    {error && <div className="alert error" role="alert">{error}</div>}
    <div className="workflow-table responsive-data-list incident-table" role="table" aria-label="Workflow incidents" tabIndex={0} aria-busy={loading}>
      <div className="table-row table-head" role="row"><span role="columnheader">Last occurred</span><span role="columnheader">Case number</span><span role="columnheader">Workflow / reference</span>
        <span role="columnheader">Category / severity</span><span role="columnheader">Error</span><span role="columnheader">Status</span><span role="columnheader">Actions</span></div>
      {loading && items.length === 0 && <p role="status">Loading workflow incidents…</p>}
      {!loading && !error && items.length === 0 && <div className="empty-state"><h2>No workflow incidents found</h2><p>No records match these filters.</p></div>}
      {items.map(item => {
        const processId = item.rootProcessInstanceId || item.processInstanceId
        return <div className="table-row" role="row" key={item.id}>
          <span role="cell" data-label="Last occurred"><time dateTime={item.lastOccurredAt}>{new Date(item.lastOccurredAt).toLocaleString()}</time><small>First: {new Date(item.firstOccurredAt).toLocaleString()}</small></span>
          <span role="cell" data-label="Case number"><strong>{item.caseNumber || '—'}</strong></span>
          <span role="cell" data-label="Workflow / reference"><strong>{item.workflowKey || 'Workflow unavailable'}{item.workflowVersion != null ? ` · v${item.workflowVersion}` : ''}</strong>{item.businessKey !== item.caseNumber && <small>{item.businessKey || 'No business reference'}</small>}<small>{incidentActivityLabel(item)}</small></span>
          <span role="cell" data-label="Category / severity"><strong>{categoryLabel(item.category)}</strong><span className={`badge severity-${item.severity.toLowerCase()}`}>{item.severity}</span></span>
          <span role="cell" data-label="Error"><strong>{item.errorCode}</strong><span>{item.safeMessage}</span></span>
          <span role="cell" data-label="Status"><span className={`badge ${item.status === 'RESOLVED' ? 'published' : 'incident-open'}`}>{statusLabels[item.status] || item.status}</span><small>{item.attemptCount} recorded occurrences</small></span>
          <span role="cell" data-label="Actions" className="row-actions">
            <button type="button" className="text-button" onClick={() => setSelected(item)}>View details and history</button>
            {processId && <Link to={processExecutionPath(processId, returnTo)}>View execution</Link>}
            <IncidentRecovery incident={item} />
          </span>
        </div>
      })}
    </div>
    <div className="case-pagination" aria-label="Incident pagination"><span className="case-pagination-summary">{total === 0 ? 0 : page * size + 1}–{Math.min((page + 1) * size, total)} of {total} incidents</span>
      <label className="case-page-size">Rows<select value={size} onChange={event => { setSize(Number(event.target.value)); setPage(0) }}>
        <option value={25}>25</option><option value={50}>50</option><option value={100}>100</option></select></label>
      <div className="case-pagination-buttons"><button type="button" disabled={page === 0 || loading} onClick={() => setPage(value => value - 1)}>Previous</button>
        <span className="case-pagination-current">Page {pages === 0 ? 0 : page + 1} of {pages}</span><button type="button" disabled={page + 1 >= pages || loading} onClick={() => setPage(value => value + 1)}>Next</button></div>
    </div>
    {selected && <IncidentDetailsDialog key={selected.id} incident={selected} onClose={() => setSelected(undefined)} />}
  </main>
}
