import { DirectoryUserName } from '../../../frontend/flowable-shared-components/src/components/DirectoryUserName'
import { useCallback, useEffect, useRef, useState } from 'react'
import { Link, useParams } from 'react-router-dom'
import { useCaseLiveRefresh, type CaseRefreshResult } from '../../../frontend/flowable-shared-components/src/components/useCaseLiveRefresh'
import { CASE_ACTION_ERROR, CASE_ASSIGNEE_ERROR, CASE_USERS_ERROR, caseReadDenied, caseRequestMessage, caseWorkflowMessage } from '../caseMessages'
import { api } from '../../../frontend/flowable-shared-components/src/api/client'
import { workflowPlatformRuntime } from '../../../frontend/flowable-shared-components/src/platform/runtime'
import type { ApprovalPlan } from '../../../frontend/flowable-shared-components/src/case/workflowView'
import { loadApprovalPlan } from '../../../frontend/flowable-shared-components/src/case/workflowView'
import { canApproveTask } from '../../../frontend/flowable-shared-components/src/case/canApproveTask'
import type { BusinessCase, ChildProcess, ExecutionTimelineEvent, PageResponse, ProcessInstance, RuntimeDiagram, WorkflowTask } from '../../../frontend/flowable-shared-components/src/api/types'
import { ApprovalTestPanel } from '../../../frontend/flowable-shared-components/src/components/ApprovalTestPanel'
import { CaseApprovalProgress } from '../../../frontend/flowable-shared-components/src/components/CaseApprovalProgress'
import { CaseTaskAssignments } from '../../../frontend/flowable-shared-components/src/components/CaseTaskAssignments'
import { CaseDataTable } from '../../../frontend/flowable-shared-components/src/components/CaseDataTable'
import { CaseProcessTimeline } from '../../../frontend/flowable-shared-components/src/components/CaseProcessTimeline'
import { RuntimeViewer } from '../../../frontend/flowable-shared-components/src/components/RuntimeViewer'

import { readTimelineSteps, stepDisplayName, workflowDisplayName, type TimelineSteps } from '../../../frontend/flowable-shared-components/src/components/timelinePresentation'

interface WorkflowDisplay {
  process: ProcessInstance
  name: string
}

interface WorkflowView {
  main: WorkflowDisplay
  current: WorkflowDisplay[]
  mainDiagram: RuntimeDiagram
  diagram: RuntimeDiagram
  diagramWorkflow: WorkflowDisplay
  timeline: PageResponse<ExecutionTimelineEvent>
  approvalEvents: ExecutionTimelineEvent[]
  timelineSteps: TimelineSteps
  workflowNames: Record<string, string>
  definitionNames: Map<string, string>
  approvalPlan: ApprovalPlan
}

export function CaseDetailPage() {
  const roles = workflowPlatformRuntime().roles
  const canViewWorkflowVersion = roles.includes('workflow-editor') || roles.includes('workflow-publisher')
  const { id = '' } = useParams()
  const caseId = Number(id)
  const [item, setItem] = useState<BusinessCase | null>(null)
  const [tasks, setTasks] = useState<WorkflowTask[]>([])
  const [workflow, setWorkflow] = useState<WorkflowView | null>(null)
  const [diagramLoading, setDiagramLoading] = useState(false)
  const [timelineLoading, setTimelineLoading] = useState(false)
  const [error, setError] = useState('')
  const [denial, setDenial] = useState('')
  const [loading, setLoading] = useState(true)
  const [liveRevision, setLiveRevision] = useState<string>()
  const lastResult = useRef<CaseRefreshResult>({ success: false })
  const requestVersion = useRef(0)

  const load = useCallback(async () => {
    const version = ++requestVersion.current
    setLoading(true)
    try {
      let current = await api.getCase(caseId)
      const revision = current.liveRevision
      if (version !== requestVersion.current) return
      setItem(current)
      const processId = current.workflow.workflowInstanceId
      if (processId) {
        try {
          current = await api.syncCaseWorkflow(caseId)
          if (version !== requestVersion.current) return
          setItem(current)
          const currentTasks = await api.listProcessTreeTasks(processId)
          if (version !== requestVersion.current) return
          setTasks(currentTasks)

          const [mainProcess, mainDiagram, timeline, definitions] = await Promise.all([
            api.getProcess(processId), api.runtimeDiagram(processId), api.executionTimeline(processId, 0, 50, true),
            api.listWorkflows(),
          ])
          const activeProcessIds = [...new Set(currentTasks.map((task) => task.processInstanceId))]
          const currentProcesses = activeProcessIds.length === 0
            ? [mainProcess]
            : await Promise.all(activeProcessIds.map((activeId) => activeId === processId
              ? Promise.resolve(mainProcess) : api.getProcess(activeId)))
          const allProcesses = [...new Map([mainProcess, ...currentProcesses]
            .map((process) => [process.processInstanceId, process])).values()]
          const definitionNames = new Map(definitions.map(({ id, name }) => [id, name]))
          const display = (process: ProcessInstance): WorkflowDisplay => ({
            process, name: definitionNames.get(process.workflowDefinitionId) || workflowDisplayName(process.workflowKey),
          })
          const diagrams = new Map<string, Promise<RuntimeDiagram>>([[processId, Promise.resolve(mainDiagram)]])
          const loadDiagram = (id: string) => {
            if (!diagrams.has(id)) diagrams.set(id, api.runtimeDiagram(id))
            return diagrams.get(id)!
          }
          const approvalPlan = await loadApprovalPlan({
            workflowKey: mainProcess.workflowKey,
            workflowVersion: mainProcess.workflowVersion,
            bpmnXml: mainDiagram.bpmnXml,
          }, (definitionId, version) => api.caseWorkflowVersion(processId, definitionId, version),
          { diagram: mainDiagram, loadDiagram })
          const timelineSteps = await loadTimelineSteps(timeline.items, { [processId]: readTimelineSteps(mainDiagram.bpmnXml) })
          const workflowNames = Object.fromEntries(allProcesses.map((process) => [process.processInstanceId, display(process).name]))
          const approvalEvents = await loadApprovalDecisionEvents(processId, timeline)
          if (version !== requestVersion.current) return
          setWorkflow({
            main: display(mainProcess),
            current: currentProcesses.map(display),
            mainDiagram,
            diagram: mainDiagram,
            diagramWorkflow: display(mainProcess),
            timeline,
            approvalEvents,
            approvalPlan,
            timelineSteps,
            workflowNames,
            definitionNames,
          })
        } catch (reason) {
          if (version !== requestVersion.current) return
          if (caseReadDenied(reason)) { setTasks([]); setWorkflow(null) }
          setError(caseRequestMessage(reason, "We couldn't load the latest workflow information. The saved case information is shown. Please contact support if the issue continues."))
          lastResult.current = { success: false, denied: caseReadDenied(reason) }
          return
        }
      } else {
        setTasks([])
        setWorkflow(null)
      }
      setLiveRevision(revision); setError(''); lastResult.current = { success: true, revision }
    } catch (reason) {
      if (version !== requestVersion.current) return
      if (caseReadDenied(reason)) { setItem(null); setTasks([]); setWorkflow(null) }
      setError(caseRequestMessage(reason, "We couldn't load this case. Please contact support if the issue continues."))
      lastResult.current = { success: false, denied: caseReadDenied(reason) }
    } finally {
      if (version === requestVersion.current) setLoading(false)
    }
  }, [caseId])

  useEffect(() => { setDenial(''); if (Number.isFinite(caseId)) void load() }, [caseId, load])

  const recovery = useCaseLiveRefresh(async () => { await load(); return lastResult.current }, { busy: loading, revision: liveRevision, caseId,
    onDenied: () => { setItem(null); setTasks([]); setWorkflow(null) },
  })

  async function loadEarlierTimeline(pageNumber: number) {
    if (!workflow || workflow.timeline.last) return
    setTimelineLoading(true)
    setError('')
    try {
      const next = await api.executionTimeline(workflow.main.process.processInstanceId, pageNumber, 50, true)
      const timelineSteps = await loadTimelineSteps(next.items, workflow.timelineSteps)
      setWorkflow((current) => current ? {
        ...current,
        timelineSteps: { ...current.timelineSteps, ...timelineSteps },
        timeline: { ...next, items: [...current.timeline.items, ...next.items] },
      } : current)
      return next
    } catch (reason) {
      setError(caseRequestMessage(reason, "We couldn't load earlier case updates. Please contact support if the issue continues."))
    } finally {
      setTimelineLoading(false)
    }
  }

  async function showReusableWorkflow(child: ChildProcess) {
    if (!workflow) return
    setDiagramLoading(true)
    setError('')
    try {
      let selected = workflow.current.find(({ process }) => process.processInstanceId === child.processInstanceId)
      if (!selected) {
        const process = await api.getProcess(child.processInstanceId)
        selected = { process, name: workflow.definitionNames.get(process.workflowDefinitionId) || workflowDisplayName(process.workflowKey) }
      }
      const diagram = await api.runtimeDiagram(child.processInstanceId)
      setWorkflow((current) => current ? { ...current, diagram, diagramWorkflow: selected } : current)
    } catch (reason) {
      setError(caseRequestMessage(reason, "We couldn't display this workflow diagram. Please contact support if the issue continues."))
    } finally {
      setDiagramLoading(false)
    }
  }

  function showMainWorkflow() {
    setWorkflow((current) => current ? {
      ...current, diagram: current.mainDiagram, diagramWorkflow: current.main,
    } : current)
  }

  const approvalTasks = tasks.filter((task) => !task.completionAction || task.completionAction === 'APPROVAL')
  const actionableApprovals = approvalTasks.filter(canApproveTask)
  const generalTasks = tasks.filter((task) => !task.externalApplication && task.completionAction && task.completionAction !== 'APPROVAL')
  const hasApprovals = Boolean(workflow && (
    workflow.approvalPlan.steps.length > 0 || approvalTasks.length > 0 || workflow.approvalEvents.length > 0
  ))
  const showingMainDiagram = Boolean(workflow
    && workflow.diagramWorkflow.process.processInstanceId === workflow.main.process.processInstanceId)
  const workflowMessage = item ? caseWorkflowMessage(item) : undefined

  return <main className="page responsive-page case-detail-page">
    {(recovery.stale || recovery.disconnected) && <div className="alert" role="note">{recovery.blocked ? 'Updates could not be authorized. Sign in again or retry.' : recovery.stale ? 'Displayed case information may be out of date. Updates will retry automatically.' : 'Live updates are reconnecting.'} {recovery.stale && <button type="button" onClick={recovery.retry} disabled={loading}>Retry updates</button>}</div>}
    <Link className="back-link" to="/workflow/cases">← Cases</Link>
    <div className="page-heading">
      <div><div className="eyebrow">Case operations</div><h1>{item?.caseNumber || 'Case'}</h1><p>{item ? `${item.requestTypeName} · ${item.requestTypeCode}` : 'Loading case…'}</p></div>
      <div className="case-detail-actions">
        <button type="button" className='primary-button' onClick={() => { setDenial(''); void load() }}>Refresh status</button>
      </div>
    </div>
    {error && <div className="alert error" role="alert">{error}</div>}
    {denial && <div className="alert" role="alert">{denial}</div>}
    {item && <>
      {workflowMessage && <div className="alert error" role="status"><strong>Workflow needs attention</strong><p>{workflowMessage}</p></div>}
      <section className="card case-summary">
        <div><span className={`badge ${item.workflow.status === 'FAILED' ? 'severity-error' : caseBadge(item.status)}`}>{item.workflow.status === 'FAILED' ? 'Error' : item.status.replaceAll('_', ' ')}</span><strong>{item.currentStep || (item.workflow.workflowInstanceId ? 'Workflow started' : 'Workflow not started')}</strong></div>
        <dl>
          <dt>Main workflow</dt><dd>{workflow ? workflowLabel(workflow.main) : savedWorkflowLabel(item)}</dd>
          {workflow && <><dt>Current workflow</dt><dd>{workflow.current.map(workflowLabel).join(', ')}</dd></>}
          {tasks.length > 0 && <><dt>Current step</dt><dd>{tasks.map((task) => stepDisplayName(task.name, task.taskDefinitionKey)).join(', ')}</dd></>}
          {tasks.length > 0 && <><dt>Task assignment</dt><dd className="case-task-assignments">
            <CaseTaskAssignments onActionDenied={setDenial} tasks={tasks} onChanged={load} errorMessage={CASE_ASSIGNEE_ERROR} directoryErrorMessage={CASE_USERS_ERROR} />
          </dd></>}
          <dt>Workflow status</dt><dd>{item.workflow.status === 'FAILED' ? 'Error' : item.workflow.status}</dd>
          <dt>Created by</dt><dd><DirectoryUserName id={item.createdBy} /></dd>
          <dt>Created</dt><dd>{new Date(item.createdAt).toLocaleString()}</dd>
        </dl>
      </section>
      <section className="runtime-section"><h2>Case data</h2><CaseDataTable data={item.payload} /></section>
      {workflow && <section className="runtime-section case-diagram-section">
        <div className="section-heading">
          <div><h2>{showingMainDiagram ? 'Main workflow diagram' : 'Reusable workflow diagram'}</h2><p>{workflowLabel(workflow.diagramWorkflow)} · completed steps are green and the current step is blue.</p></div>
          <div className="case-diagram-actions">
            {canViewWorkflowVersion && <Link className="secondary-button" to={`/workflow/workflows/${workflow.diagramWorkflow.process.workflowDefinitionId}/versions/${workflow.diagramWorkflow.process.workflowVersion}?processInstanceId=${encodeURIComponent(workflow.diagramWorkflow.process.processInstanceId)}`}>View workflow for this case</Link>}
            {!showingMainDiagram && <button type="button" className="secondary-button" onClick={showMainWorkflow}>← Back to main workflow</button>}
          </div>
        </div>
        {showingMainDiagram && workflow.mainDiagram.childProcesses.length > 0 && <div className="case-subworkflow-picker" aria-label="Reusable workflows in this case">
          <span>Select a reusable workflow step in the diagram, or open it here:</span>
          {workflow.mainDiagram.childProcesses.map((child) => <button type="button" className="secondary-button" key={child.processInstanceId}
            onClick={() => void showReusableWorkflow(child)} disabled={diagramLoading}>
            Open {childWorkflowLabel(child, workflow)}
          </button>)}
        </div>}
        {diagramLoading ? <p className="muted">Loading workflow diagram…</p> : <RuntimeViewer xml={workflow.diagram.bpmnXml}
          completed={workflow.diagram.completedActivityIds} active={workflow.diagram.activeActivityIds}
          childProcesses={showingMainDiagram ? workflow.mainDiagram.childProcesses : []}
          onChildProcessSelect={(child) => void showReusableWorkflow(child)} />}
        <p className="help">{showingMainDiagram
          ? 'The diagram is fixed and cannot be dragged. Select a reusable workflow step to view its diagram.'
          : 'This reusable workflow diagram is fixed and cannot be dragged. Use Back to main workflow to return.'}</p>
      </section>}
      {hasApprovals && workflow && <CaseApprovalProgress processInstanceId={item.workflow.workflowInstanceId} plan={workflow.approvalPlan} tasks={approvalTasks}
        events={workflow.approvalEvents} caseStatus={item.status} />}
      {actionableApprovals.length > 0 && <ApprovalTestPanel
          tasks={actionableApprovals}
          onChanged={load}
          onActionDenied={setDenial}
          title="Case approval"
          description="Approve or reject the tasks assigned to you."
          emptyMessage="This case is not currently waiting for an approval task."
          allowTestClaim={false}
          disabled={loading || recovery.stale || Boolean(error)}
          errorMessage={CASE_ACTION_ERROR}
        />}
      {generalTasks.length > 0 && <ApprovalTestPanel onActionDenied={setDenial} tasks={generalTasks} onChanged={load} title="Case tasks" description="Complete the work assigned by this workflow." allowTestClaim={false} disabled={loading || recovery.stale || Boolean(error)} errorMessage={CASE_ACTION_ERROR} />}
      {workflow && <section className="runtime-section case-process-section">
        <div className="section-heading"><div><h2>Current process timeline</h2><p>Plain-language milestones for this case, newest first.</p></div></div>
        <CaseProcessTimeline key={caseId} page={workflow.timeline} plan={workflow.approvalPlan} steps={workflow.timelineSteps} workflowNames={workflow.workflowNames} loading={timelineLoading} onLoadMore={loadEarlierTimeline} />
      </section>}
    </>}
  </main>
}

function savedWorkflowLabel(item: BusinessCase) {
  const version = item.workflow.workflowDefinitionVersion
  const suffix = version ? ' v' + version : ''
  return item.workflow.workflowDefinitionKey + suffix
}

function workflowLabel(workflow: WorkflowDisplay) {
  return `${workflow.name} v${workflow.process.workflowVersion}`
}

function childWorkflowLabel(child: ChildProcess, workflow: WorkflowView) {
  const known = workflow.current.find(({ process }) => process.processInstanceId === child.processInstanceId)
  const name = known?.name || workflowDisplayName(child.workflowKey)
  return `${name} v${child.workflowVersion}`
}

function humanize(value: string) {
  const normalized = value.replaceAll('_', ' ').replace(/([a-z])([A-Z])/g, '$1 $2').trim()
  return normalized ? normalized[0].toUpperCase() + normalized.slice(1) : 'Reusable workflow'
}

async function loadApprovalDecisionEvents(processId: string, first: PageResponse<ExecutionTimelineEvent>) {
  const pages = [first]
  for (let page = 1; page < first.totalPages; page += 1) {
    pages.push(await api.executionTimeline(processId, page, first.size, true))
  }
  return pages.flatMap((page) => page.items)
    .filter((event) => event.eventType === 'TASK_APPROVED' || event.eventType === 'TASK_REJECTED')
}

function caseBadge(status: BusinessCase['status']) {
  if (status === 'COMPLETED' || status === 'APPROVED') return 'published'
  if (status === 'REJECTED' || status === 'CANCELLED') return 'rejected'
  return 'draft'
}

async function loadTimelineSteps(events: ExecutionTimelineEvent[], existing: TimelineSteps): Promise<TimelineSteps> {
  const ids = [...new Set(events.map((event) => event.processInstanceId).filter((id): id is string => Boolean(id)))].filter((id) => !existing[id])
  const loaded = await Promise.all(ids.map(async (id) => {
    try { return [id, readTimelineSteps((await api.runtimeDiagram(id)).bpmnXml)] as const }
    catch { return [id, {}] as const }
  }))
  return { ...existing, ...Object.fromEntries(loaded) }
}
