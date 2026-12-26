import { useCallback, useEffect, useState } from 'react'
import { Link, useLocation, useParams } from 'react-router-dom'
import { executionReturnTarget, processExecutionPath } from './processNavigation'
import { WorkflowBackLink } from '../components/WorkflowBackLink'
import { useStatusRefresh } from '../../../../flowable-shared-components/src/components/useStatusRefresh'
import { WorkflowError } from '../../../../flowable-shared-components/src/components/WorkflowError'
import { api } from '../../../../flowable-shared-components/src/api/client'
import type { ExecutionIncident, ExecutionTimelineEvent, PageResponse, ProcessInstance, RuntimeDiagram, WorkflowTask } from '../../../../flowable-shared-components/src/api/types'
import { ApprovalTestPanel } from '../../../../flowable-shared-components/src/components/ApprovalTestPanel'
import { ExecutionIncidents } from '../../../../flowable-shared-components/src/components/ExecutionIncidents'
import { ExecutionTimeline } from '../../../../flowable-shared-components/src/components/ExecutionTimeline'
import { CaseDataTable } from '../../../../flowable-shared-components/src/components/CaseDataTable'
import { RuntimeViewer } from '../../../../flowable-shared-components/src/components/RuntimeViewer'
import { DirectoryUserNames } from '../../../../flowable-shared-components/src/components/DirectoryUserName'
import { readTimelineSteps, type TimelineSteps } from '../../../../flowable-shared-components/src/components/timelinePresentation'

export function ProcessPage() {
  const { id = '' } = useParams()
  const location = useLocation()
  const back = executionReturnTarget(location.search)
  const [process, setProcess] = useState<ProcessInstance | null>(null)
  const [diagram, setDiagram] = useState<RuntimeDiagram | null>(null)
  const [tasks, setTasks] = useState<WorkflowTask[]>([])
  const [error, setError] = useState('')
  const [activeView, setActiveView] = useState<'diagram' | 'timeline' | 'incidents'>('diagram')
  const [timeline, setTimeline] = useState<PageResponse<ExecutionTimelineEvent>>()
  const [incidents, setIncidents] = useState<PageResponse<ExecutionIncident>>()
  const [historyLoading, setHistoryLoading] = useState(false)
  const [timelineSteps, setTimelineSteps] = useState<TimelineSteps>({})

  const load = useCallback(async () => {
    setError('')
    try {
      const [currentProcess, currentDiagram] = await Promise.all([api.getProcess(id), api.runtimeDiagram(id)])
      const processIds = [id, ...currentDiagram.childProcesses.map((child) => child.processInstanceId)]
      const taskLists = await Promise.all(processIds.map((processId) => api.listTasks(processId)))
      setProcess(currentProcess)
      setDiagram(currentDiagram)
      setTimelineSteps((current) => ({ ...current, [id]: readTimelineSteps(currentDiagram.bpmnXml) }))
      setTasks(taskLists.flat())
    }
    catch (reason) {
      setError(reason instanceof Error ? reason.message : 'Could not load process execution')
    }
  }, [id])

  useEffect(() => { void load() }, [load])
  const refreshStatus = useCallback(async () => {
    try { setProcess(await api.getProcess(id)) }
    catch (reason) { setError(reason instanceof Error ? reason.message : 'Could not refresh execution status') }
  }, [id])
  useStatusRefresh(refreshStatus, historyLoading)

  const loadTimeline = useCallback(async (page = 0) => {
    setHistoryLoading(true)
    setError('')
    try {
      const result = await api.executionTimeline(id, page)
      const processIds = [...new Set(result.items.map((event) => event.processInstanceId)
        .filter((processId): processId is string => Boolean(processId) && processId !== id))]
      const childSteps = await Promise.all(processIds.map(async (processId) => {
        try {
          const childDiagram = await api.runtimeDiagram(processId)
          return [processId, readTimelineSteps(childDiagram.bpmnXml)] as const
        } catch {
          // Names are optional; use generic labels if the historical diagram is unavailable.
          return [processId, {}] as const
        }
      }))
      setTimelineSteps((current) => ({ ...current, ...Object.fromEntries(childSteps) }))
      setTimeline((current) => page === 0 || !current ? result : { ...result, items: [...current.items, ...result.items] })
      return true
    } catch (reason) {
      setError(reason instanceof Error ? reason.message : 'Could not load execution timeline')
      return false
    } finally { setHistoryLoading(false) }
  }, [id])

  const loadIncidents = useCallback(async (page = 0) => {
    setHistoryLoading(true)
    setError('')
    try {
      const result = await api.executionIncidents(id, page)
      setIncidents((current) => page === 0 || !current ? result : { ...result, items: [...current.items, ...result.items] })
    } catch (reason) {
      setError(reason instanceof Error ? reason.message : 'Could not load execution incidents')
    } finally { setHistoryLoading(false) }
  }, [id])

  useEffect(() => {
    if (activeView === 'timeline' && !timeline) void loadTimeline()
    if (activeView === 'incidents' && !incidents) void loadIncidents()
  }, [activeView, incidents, loadIncidents, loadTimeline, timeline])

  const refresh = async () => {
    await load()
    if (activeView === 'timeline') await loadTimeline()
    if (activeView === 'incidents') await loadIncidents()
  }

  return <DirectoryUserNames key={id}><main className="page runtime-page">
    <nav className="runtime-navigation" aria-label="Runtime navigation">
      <WorkflowBackLink to={back.to}>← {back.label}</WorkflowBackLink>
      {process && process.workflowVersion > 0 && <Link to={`/workflow/workflows/${process.workflowDefinitionId}/versions/${process.workflowVersion}?processInstanceId=${encodeURIComponent(id)}`}>View workflow for this execution</Link>}
    </nav>
    <div className="page-heading runtime-heading">
      <div>
        <div className="eyebrow">Runtime</div>
        <h1>Process execution</h1><p><code>{id}</code></p>
      </div>
        <button type="button" className='primary-button' onClick={() => void refresh()}>Refresh</button>
    </div>
    {error && <div className="alert error">{error}</div>}
    {process && <>{process.status === 'FAILED' && <WorkflowError message={process.failureMessage} recoveryAction={process.recoveryAction} queued={process.recoveryStatus === 'RETRY_QUEUED'} />}
    <section className="runtime-summary card">
      <div>
        <span className={`badge ${process.status === 'FAILED' ? 'severity-error' : process.status === 'COMPLETED' ? 'published' : 'draft'}`}>{process.status === 'FAILED' ? 'Error' : process.status}</span>
        <strong>{process.workflowKey} {process.workflowVersion === 0 && process.origin === 'TEST' ? '· Submitted draft test' : `v${process.workflowVersion}`}</strong>
        </div>
        <dl>
          <dt>Business key</dt>
          <dd>
            {process.businessKey || '—'}
            </dd>
          <dt>Origin</dt><dd>{!process.origin || process.origin === 'UNKNOWN' ? 'Legacy / unknown' : process.origin}{process.originReference ? ` · ${process.originReference}` : ''}</dd>
          </dl>
    </section></>}
    {process && <section className="runtime-section" aria-label="Process variables"><h2>Variables</h2><CaseDataTable data={process.variables || {}} caption="Process variables" emptyMessage="No process variables have been recorded." /></section>}
    <div className="runtime-view-tabs" role="tablist" aria-label="Execution views">
      {(['diagram', 'timeline', 'incidents'] as const).map((view) => <button key={view} type="button" role="tab"
        aria-selected={activeView === view} className={activeView === view ? 'active' : ''} onClick={() => setActiveView(view)}>
        {view[0].toUpperCase() + view.slice(1)}
      </button>)}
    </div>
    {activeView === 'diagram' && diagram && <><ApprovalTestPanel tasks={tasks} onChanged={refresh} /><RuntimeViewer xml={diagram.bpmnXml} completed={diagram.completedActivityIds} active={diagram.activeActivityIds} interactive /><section className="runtime-section"><h2>Reusable flow executions</h2>{diagram.childProcesses.length === 0 ? <p className="muted">No child process has started.</p> : <div className="child-links">{diagram.childProcesses.map((child) => <Link className="card" to={processExecutionPath(child.processInstanceId, back.to)} key={child.processInstanceId}><strong>{child.workflowKey} v{child.workflowVersion}</strong><span>{child.status}</span><small>via {child.callActivityId}</small></Link>)}</div>}</section></>}
    {activeView === 'timeline' && <section className="runtime-section"><h2>Execution timeline</h2><p className="muted">See what happened, which step ran and who made each decision. Events are shown newest first; expand Technical details for IDs and event codes.</p><ExecutionTimeline page={timeline} steps={timelineSteps} loading={historyLoading} onLoadMore={() => loadTimeline((timeline?.page ?? 0) + 1)} /></section>}
    {activeView === 'incidents' && <section className="runtime-section"><h2>Incidents</h2><p className="muted">Failures are retained independently from rolled-back workflow commands.</p><ExecutionIncidents page={incidents} loading={historyLoading} onLoadMore={() => void loadIncidents((incidents?.page ?? 0) + 1)} /></section>}
  </main></DirectoryUserNames>
}
