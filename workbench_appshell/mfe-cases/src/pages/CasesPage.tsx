import { useCallback, useEffect, useRef, useState } from 'react'
import { Link } from 'react-router-dom'
import { useCaseLiveRefresh, type CaseRefreshResult } from '../../../frontend/flowable-shared-components/src/components/useCaseLiveRefresh'
import { api } from '../../../frontend/flowable-shared-components/src/api/client'
import { CaseTaskAssignments } from '../../../frontend/flowable-shared-components/src/components/CaseTaskAssignments'
import { handleTaskActionDenied } from '../../../frontend/flowable-shared-components/src/case/handleTaskActionDenied'
import { canApproveTask } from '../../../frontend/flowable-shared-components/src/case/canApproveTask'
import type { BusinessCase, WorkflowTask } from '../../../frontend/flowable-shared-components/src/api/types'
import { CASE_ACTION_ERROR, CASE_ASSIGNEE_ERROR, CASE_USERS_ERROR, caseReadDenied, caseRequestMessage, caseWorkflowMessage } from '../caseMessages'
import { casePageTasks } from '../casePageTasks'

const DEFAULT_PAGE_SIZE = 25
const REFRESH_BATCH_SIZE = 5

function requestCasePage(page: number, size: number, search: string, dates: { from: string; to: string }, snapshot?: string) {
  if (snapshot) return api.listCases(page, size, search, dates.from, dates.to, snapshot)
  if (dates.from || dates.to) return api.listCases(page, size, search, dates.from, dates.to)
  if (search) return api.listCases(page, size, search)
  return api.listCases(page, size)
}

async function mapInBatches<T, R>(items: T[], mapper: (item: T) => Promise<R>): Promise<R[]> {
  const results: R[] = []
  for (let index = 0; index < items.length; index += REFRESH_BATCH_SIZE) {
    results.push(...await Promise.all(items.slice(index, index + REFRESH_BATCH_SIZE).map(mapper)))
  }
  return results
}

export function CasesPage() {
  const [workflowNames, setWorkflowNames] = useState<Record<string, string>>({})
  const [cases, setCases] = useState<BusinessCase[]>([])
  const [activeTasks, setActiveTasks] = useState<Record<number, WorkflowTask[]>>({})
  const [searchText, setSearchText] = useState('')
  const [search, setSearch] = useState('')
  const [createdFromInput, setCreatedFromInput] = useState('')
  const [createdToInput, setCreatedToInput] = useState('')
  const [createdDates, setCreatedDates] = useState({ from: '', to: '' })
  const [filterError, setFilterError] = useState('')
  const [page, setPage] = useState(0)
  const [pageSize, setPageSize] = useState(DEFAULT_PAGE_SIZE)
  const [totalElements, setTotalElements] = useState(0)
  const [totalPages, setTotalPages] = useState(0)
  const [loading, setLoading] = useState(true)
  const [tasksLoading, setTasksLoading] = useState(false)
  const [pendingTasks, setPendingTasks] = useState<Set<number>>(new Set())
  const [busyTaskId, setBusyTaskId] = useState('')
  const [error, setError] = useState('')
  const [denial, setDenial] = useState('')
  const [liveRevision, setLiveRevision] = useState<string>()
  const [snapshotEpoch, setSnapshotEpoch] = useState(0)
  const [browsing, setBrowsing] = useState(false)
  const [snapshotExpired, setSnapshotExpired] = useState(false)
  useEffect(() => { if (page > 0) setBrowsing(true) }, [page])
  const browse = useRef<{ key: string; token?: string }>({ key: '' })
  const [staleCases, setStaleCases] = useState<Set<number>>(new Set())
  const [submittedTasks, setSubmittedTasks] = useState<Set<string>>(new Set())
  const requestVersion = useRef(0)
  const taskRequest = useRef<AbortController>()
  const namesAttempt = useRef({ epoch: -1, keys: new Set<string>() })
  useEffect(() => {
    if (!cases.length) return
    const keys = [...new Set(cases.map(item => item.workflow.workflowDefinitionKey))]
    const fresh = namesAttempt.current.epoch !== snapshotEpoch
    if (!fresh && keys.every(key => workflowNames[key] || namesAttempt.current.keys.has(key))) return
    if (fresh) namesAttempt.current = { epoch: snapshotEpoch, keys: new Set() }
    keys.forEach(key => namesAttempt.current.keys.add(key))
    let active = true, settled = false
    const controller = new AbortController()
    void api.listWorkflows('MAIN', controller.signal).then(definitions => {
      settled = true
      if (active) setWorkflowNames(current => ({ ...current, ...Object.fromEntries(definitions
        .filter(definition => fresh || !current[definition.key]).map(definition => [definition.key, definition.name])) }))
    }).catch(() => { settled = true })
    return () => {
      active = false; controller.abort()
      if (!settled) namesAttempt.current = { epoch: -1, keys: new Set() }
    }
  }, [cases, snapshotEpoch, workflowNames])
  const previousTasks = useRef(activeTasks)
  useEffect(() => { previousTasks.current = activeTasks }, [activeTasks])
  const load = useCallback(async (): Promise<CaseRefreshResult> => {
    const key = JSON.stringify([search, createdDates, snapshotEpoch])
    if (browse.current.key !== key) browse.current = { key }
    const version = ++requestVersion.current
    taskRequest.current?.abort()
    const controller = new AbortController()
    taskRequest.current = controller
    setLoading(true)
    setTasksLoading(true)
    setPendingTasks(new Set(Object.keys(previousTasks.current).map(Number)))
    let requestedCases: BusinessCase[] = []
    try {
      const result = await requestCasePage(page, pageSize, search, createdDates, browse.current.token)
      if (version !== requestVersion.current) return { success: false, superseded: true }
      browse.current.token = result.snapshotToken
      setTotalElements(result.totalElements)
      setTotalPages(result.totalPages)
      if (result.items.length === 0 && page > 0 && result.totalPages > 0) {
        setPage(result.totalPages - 1)
        return { success: true, revision: result.liveRevision }
      }

      let refreshFailures = 0
      const failedCases = new Set<number>()
      const refreshed = await mapInBatches(result.items, async (item) => {
        if (result.snapshotToken || !item.workflow.workflowInstanceId || item.workflow.status === 'COMPLETED') return item
        try { return await api.syncCaseWorkflow(item.id) }
        catch { refreshFailures += 1; failedCases.add(item.id); return item }
      })
      if (version !== requestVersion.current) return { success: false, superseded: true }
      setCases(refreshed)
      requestedCases = refreshed
      setPendingTasks(new Set(refreshed.filter(item => item.workflow.workflowInstanceId && item.workflow.status !== 'COMPLETED').map(item => item.id)))
      // Case rows and navigation are ready independently of the fresh task permissions.
      setLoading(false)
      const taskResult = await casePageTasks(refreshed, controller.signal)
      if (version !== requestVersion.current) return { success: false, superseded: true }
      for (const id of taskResult.failed) { failedCases.add(id); refreshFailures++; taskResult.tasks[id] = previousTasks.current[id] || [] }
      setActiveTasks(taskResult.tasks); setStaleCases(failedCases)
      if (refreshFailures > 0) {
        setError("Some case information couldn't be updated. The last available information is shown. Please contact support if the issue continues.")
      } else { setError(''); setSnapshotExpired(false); setLiveRevision(result.liveRevision) }
      return { success: refreshFailures === 0, revision: result.liveRevision }
    } catch (reason) {
      if (version !== requestVersion.current) return { success: false, superseded: true }
      if (reason && typeof reason === 'object' && 'code' in reason &&
        (reason.code === 'CASE_SNAPSHOT_EXPIRED' || reason.code === 'CASE_SNAPSHOT_FILTER_CHANGED')) {
        setSnapshotExpired(true); setError('This case result set has expired. Select Refresh to load current results.'); return { success: false }
      }
      setStaleCases(new Set([...Object.keys(previousTasks.current).map(Number), ...requestedCases.map(item => item.id)]))
      if (caseReadDenied(reason)) { setCases([]); setActiveTasks({}); setTotalElements(0); setTotalPages(0) }
      setError(caseRequestMessage(reason, "We couldn't load the cases. Please contact support if the issue continues."))
      return { success: false, denied: caseReadDenied(reason) }
    } finally {
      if (version === requestVersion.current) { setLoading(false); setTasksLoading(false); setPendingTasks(new Set()) }
    }
  }, [page, pageSize, search, createdDates, snapshotEpoch])
  useEffect(() => {
    void load()
    return () => { requestVersion.current++; taskRequest.current?.abort() }
  }, [load])
  const loadLatest = async () => { browse.current.token = undefined; return load() }
  const recovery = useCaseLiveRefresh(loadLatest, { busy: loading || tasksLoading || Boolean(busyTaskId), revision: liveRevision, deferUpdates: browsing || page > 0,
    onDenied: () => { requestVersion.current++; taskRequest.current?.abort(); browse.current = { key: '' }; setCases([]); setActiveTasks({}); setTotalElements(0); setTotalPages(0); setLoading(false); setTasksLoading(false); setPendingTasks(new Set()) },
  })
  const refreshResults = () => { setDenial(''); setLoading(true); setBrowsing(false); setPage(0); setSnapshotEpoch(value => value + 1) }

  async function completeApproval(item: BusinessCase, task: WorkflowTask, approved: boolean) {
    if (!canApproveTask(task) || loading || pendingTasks.has(item.id) || staleCases.has(item.id) || submittedTasks.has(task.id)) return
    setBusyTaskId(task.id)
    let saved = false
    try {
      await api.completeTask(task.id, {
        approved,
        approvalComment: '',
        approvedBy: task.assignee,
      })
      saved = true
      setSubmittedTasks(current => new Set([...current, task.id]))
      try { await api.syncCaseWorkflow(item.id) } catch { /* Always read again after an accepted decision. */ }
      await load()
    } catch (reason) {
      if (!await handleTaskActionDenied(reason, setDenial, load)) {
        setError(saved ? 'Your decision was saved. The latest case information is still being retrieved.' : caseRequestMessage(reason, CASE_ACTION_ERROR))
      }
    } finally {
      setBusyTaskId('')
    }
  }

  const rangeStart = totalElements === 0 ? 0 : page * pageSize + 1
  const rangeEnd = Math.min((page + 1) * pageSize, totalElements)
  const displayedPageCount = Math.max(totalPages, 1)
  const hasFilters = Boolean(search || createdDates.from || createdDates.to)

  return <main className="page responsive-page cases-page">
    <div className="page-heading">
      <div><div className="eyebrow">Case operations</div><h1>Cases</h1><p>Submit cases and follow their pinned workflow instances.</p></div>
      <Link className="primary-button" to="/workflow/cases/new">Create case</Link>
    </div>
    <form className="filter-bar case-search" role="search" onSubmit={(event) => {
      event.preventDefault()
      if (createdFromInput && createdToInput && createdFromInput > createdToInput) {
        setFilterError('Please select a Created to date that is on or after the Created from date.')
        return
      }
      setFilterError(''); setPage(0); setBrowsing(false); setSearch(searchText.trim()); setSnapshotEpoch(value => value + 1)
      setLoading(true)
      setCreatedDates({ from: createdFromInput, to: createdToInput })
    }}>
      <label htmlFor="case-search">Search cases<input id="case-search" type="search" maxLength={200}
        value={searchText} onChange={(event) => setSearchText(event.target.value)}
        placeholder="Case number, request type, status or creator" /></label>
      <label className="case-date-filter" htmlFor="case-created-from">Created from<input id="case-created-from" type="date"
        value={createdFromInput} onChange={(event) => { setCreatedFromInput(event.target.value); setFilterError('') }}
        aria-invalid={Boolean(filterError)} aria-describedby={filterError ? 'case-created-date-help case-created-date-error' : 'case-created-date-help'} /></label>
      <label className="case-date-filter" htmlFor="case-created-to">Created to<input id="case-created-to" type="date"
        value={createdToInput} onChange={(event) => { setCreatedToInput(event.target.value); setFilterError('') }}
        aria-invalid={Boolean(filterError)} aria-describedby={filterError ? 'case-created-date-help case-created-date-error' : 'case-created-date-help'} /></label>
      <button type="submit" className="primary-button" disabled={loading}>Search</button>
      <button type="button" className="secondary-button" disabled={loading || (!searchText && !search && !createdFromInput && !createdToInput && !createdDates.from && !createdDates.to)}
        onClick={() => { setLoading(true); setSearchText(''); setSearch(''); setCreatedFromInput(''); setCreatedToInput(''); setCreatedDates({ from: '', to: '' }); setFilterError(''); setPage(0); setBrowsing(false); setSnapshotEpoch(value => value + 1) }}>Clear</button>
      <small id="case-created-date-help" className="case-date-help">Created dates include the full day in Singapore time. Leave either date blank for an open-ended range.</small>
    </form>
    {filterError && <div id="case-created-date-error" className="alert error" role="alert">{filterError}</div>}
    {error && <div className="alert error" role="alert">{error}</div>}
    {denial && <div className="alert" role="alert">{denial}</div>}
    {((browsing || page > 0) && recovery.updateAvailable || snapshotExpired) && !recovery.blocked && <div className="alert case-update-notice" role="status">New case is available. Click <button type="button" className="case-update-refresh" onClick={refreshResults} disabled={loading || Boolean(busyTaskId)}>Refresh</button> to see latest update</div>}
    {(recovery.stale || recovery.disconnected || staleCases.size > 0) && <div className="alert" role="note">{recovery.blocked ? 'Updates could not be authorized. Sign in again or retry.' : recovery.stale || staleCases.size > 0 ? 'Displayed case information may be out of date.' : 'Live updates are reconnecting.'} {(recovery.stale || staleCases.size > 0) && <button type="button" onClick={staleCases.size > 0 ? () => void load() : browsing || page > 0 ? refreshResults : recovery.retry} disabled={loading || tasksLoading}>Retry updates</button>}</div>}
    <div className="workflow-table responsive-data-list case-table" role="table" aria-label="Cases" tabIndex={0}>
      <div className="table-row table-head" role="row"><span role="columnheader">Case</span><span role="columnheader">Request type</span><span role="columnheader">Case status</span><span role="columnheader">Workflow</span><span role="columnheader">Assignee</span><span role="columnheader">Actions</span></div>
      {cases.map((item) => {
        const currentTasks = activeTasks[item.id] || []
        const tasks = currentTasks.filter((task) => !task.completionAction || task.completionAction === 'APPROVAL')
        const actionableApprovals = tasks.filter(canApproveTask)
        const checkingTasks = loading || pendingTasks.has(item.id)
        const directTask = actionableApprovals.length === 1 ? actionableApprovals[0] : undefined
        const needsApprovalReview = !checkingTasks && !staleCases.has(item.id) && tasks.some(task => !task.externalApplication
          && task.groupVoting?.status === 'BLOCKED' && task.groupVoting.canChangeGroup === true)
        const workflowMessage = caseWorkflowMessage(item)
        const caseTone = item.status === 'IN_PROGRESS' ? 'published' : 'draft'
        return <div className="table-row" role="row" key={item.id}>
        <span className="case-cell case-identity-cell" role="cell" data-label="Case"><Link to={`/workflow/cases/${item.id}`}><strong>{item.caseNumber}</strong></Link><small>{new Date(item.createdAt).toLocaleString('en-SG', { timeZone: 'Asia/Singapore' })}</small></span>
        <span className="case-cell" role="cell" data-label="Request type"><strong>{item.requestTypeName}</strong><small>{item.requestTypeCode}</small></span>
        <span className="case-cell" role="cell" data-label="Case status"><span className={`badge ${item.workflow.status === 'FAILED' ? 'severity-error' : caseTone}`}>{item.workflow.status === 'FAILED' ? 'Error' : item.status}</span></span>
        <span className="case-cell" role="cell" data-label="Workflow"><strong>{workflowNames[item.workflow.workflowDefinitionKey] || 'Workflow name unavailable'}{item.workflow.workflowDefinitionVersion ? ` v${item.workflow.workflowDefinitionVersion}` : ''}</strong><small>{item.workflow.status === 'FAILED' ? 'Error' : item.workflow.status}</small></span>
        <div className="case-cell case-list-assignment" role="cell" data-label="Assignee/Approval">
          {checkingTasks && <small role="status">Checking task permissions…</small>}
          {staleCases.has(item.id) && !checkingTasks && <small role="status">Task information is unavailable. Retry updates to check permissions.</small>}
          {currentTasks.length > 0 && <fieldset className="case-assignment-fields" disabled={checkingTasks || staleCases.has(item.id) || Boolean(busyTaskId) || recovery.updateAvailable}>
            <CaseTaskAssignments onActionDenied={setDenial} tasks={currentTasks} onChanged={async () => { await load() }} compact errorMessage={CASE_ASSIGNEE_ERROR} directoryErrorMessage={CASE_USERS_ERROR} />
          </fieldset>}
        </div>
        <span className="row-actions case-row-actions" role="cell">
          {directTask && <button type="button" className="approve-button compact-button" onClick={() => void completeApproval(item, directTask, true)} disabled={checkingTasks || Boolean(busyTaskId) || recovery.updateAvailable || staleCases.has(item.id) || submittedTasks.has(directTask.id)} aria-label={`Approve ${item.caseNumber}`} title={`Assigned to ${directTask.assignee}`}>Approve</button>}
          {directTask && <button type="button" className="reject-button compact-button" onClick={() => void completeApproval(item, directTask, false)} disabled={checkingTasks || Boolean(busyTaskId) || recovery.updateAvailable || staleCases.has(item.id) || submittedTasks.has(directTask.id)} aria-label={`Reject ${item.caseNumber}`} title={`Assigned to ${directTask.assignee}`}>Reject</button>}
          <Link className={needsApprovalReview ? 'primary-button compact-button' : ''} to={`/workflow/cases/${item.id}`}>{needsApprovalReview ? 'Review approval' : 'View case'}</Link>
        </span>
        {workflowMessage && <span className="case-row-error" role="cell" data-label="Workflow update"><span>{workflowMessage}</span></span>}
      </div>})}
      {loading && cases.length === 0 && <div className="loading">Loading cases…</div>}
      {!loading && cases.length === 0 && <div className="empty-state">{hasFilters ? 'No cases match your search.' : 'No cases have been submitted.'}</div>}
    </div>
    <nav className="case-pagination" aria-label="Case list pagination">
      <span className="case-pagination-summary" aria-live="polite">
        {rangeStart.toLocaleString()}–{rangeEnd.toLocaleString()} of {totalElements.toLocaleString()} cases
      </span>
      <label className="case-page-size" htmlFor="case-page-size">
        <span>Rows per page</span>
        <select id="case-page-size" value={pageSize} disabled={loading} onChange={(event) => {setLoading(true); setPage(0); setPageSize(Number(event.target.value));}}>
          <option value={25}>25</option>
          <option value={50}>50</option>
          <option value={100}>100</option>
        </select>
      </label>
      <div className="case-pagination-buttons">
        <button type="button" className="compact-button pagination-direction-button" onClick={() => { setLoading(true); setPage(0) }} disabled={loading || page === 0}>First</button>

        <button type="button" className="compact-button pagination-direction-button" aria-label='Previous Page' title='Previous Page' onClick={() => { setLoading(true); setPage((current) => Math.max(0, current - 1)) }} disabled={loading || page === 0}>
        <span className='pagination-direction-text'>Previous</span>
        <svg className="pagination-direction-icon" aria-hidden="true" viewBox="0 0 24 24"><path d="M15 18l-6-6 6-6" /></svg></button>

        <span className="case-pagination-current">Page {Math.min(page + 1, displayedPageCount)} of {displayedPageCount}</span>

        <button type="button" className="compact-button pagination-direction-button" aria-label='Next Page' title='Next Page' onClick={() => { setLoading(true); setPage((current) => Math.min(totalPages - 1, current + 1)) }} disabled={loading || totalPages === 0 || page >= totalPages - 1}>
        <span className='pagination-direction-text'>Next</span>
        <svg className="pagination-direction-icon" aria-hidden="true" viewBox="0 0 24 24"><path d="M9 6l6 6-6 6" /></svg></button>

        <button type="button" className="compact-button" onClick={() => { setLoading(true); setPage(Math.max(0, totalPages - 1)) }} disabled={loading || totalPages === 0 || page >= totalPages - 1}>Last</button>
      </div>
    </nav>
  </main>
}
