import { DirectoryUserName } from '../../../../flowable-shared-components/src/components/DirectoryUserName'
import { useCallback, useEffect, useState } from 'react'
import { Link, useParams, useSearchParams } from 'react-router-dom'
import { api } from '../../../../flowable-shared-components/src/api/client'
import type { BusinessCalendarSummary, PublishedDecisionVersion, ReusableVersion, WorkflowDetail, WorkflowVersion } from '../../../../flowable-shared-components/src/api/types'
import { BpmnReadOnlyViewer } from '../../../../flowable-shared-components/src/components/BpmnReadOnlyViewer'
import { PublishedXmlExport } from '../components/PublishedXmlExport'
import { WorkflowBackLink } from '../components/WorkflowBackLink'
import { workflowPlatformRuntime } from '../../../../flowable-shared-components/src/platform/runtime'

export function WorkflowVersionPage() {
  const roles = workflowPlatformRuntime().roles
  const { id = '', version = '' } = useParams()
  const versionNumber = Number(version)
  const [search] = useSearchParams()
  const processInstanceId = search.get('processInstanceId')
  const fromWorkflows = search.get('from') === 'workflows'
  const [detail, setDetail] = useState<WorkflowDetail>()
  const [item, setItem] = useState<WorkflowVersion>()
  const [reusableVersions, setReusableVersions] = useState<ReusableVersion[]>([])
  const [decisionVersions, setDecisionVersions] = useState<PublishedDecisionVersion[]>([])
  const [businessCalendars, setBusinessCalendars] = useState<BusinessCalendarSummary[]>([])
  const [error, setError] = useState('')
  const [contextXml, setContextXml] = useState('')
  const onViewerError = useCallback((message: string) => setError(message), [])

  useEffect(() => {
    if (!Number.isInteger(versionNumber) || versionNumber < 1) { setError('Invalid workflow version'); return }
    Promise.all([api.getWorkflow(id), api.workflowVersion(id, versionNumber), api.reusableVersions(), api.publishedDecisionVersions()])
      .then(([workflow, selected, reusable, decisions]) => {
        if (selected.status !== 'PUBLISHED') throw new Error('Only published workflow versions can be viewed as historical snapshots')
        setDetail(workflow); setItem(selected)
        setReusableVersions(reusable.filter((candidate) => candidate.workflowDefinitionId !== id))
        setDecisionVersions(decisions)
      })
      .catch((reason: Error) => setError(reason.message))
    api.listBusinessCalendars()
      .then((calendars) => setBusinessCalendars(calendars.filter((calendar) => calendar.latestPublishedVersion)))
      .catch(() => setBusinessCalendars([]))
  }, [id, versionNumber])

  useEffect(() => {
    let current = true
    setContextXml('')
    if (processInstanceId) Promise.all([api.getProcess(processInstanceId), api.runtimeDiagram(processInstanceId)])
      .then(([process, diagram]) => {
        if (process.workflowDefinitionId !== id || process.workflowVersion !== versionNumber)
          throw new Error('This execution does not match the selected workflow version')
        if (current) setContextXml(diagram.bpmnXml)
      }).catch((reason: Error) => { if (current) setError(reason.message) })
    return () => { current = false }
  }, [id, versionNumber, processInstanceId])

  if (!detail || !item) return <main className="page"><div className="loading">Loading workflow version…</div>{error && <div className="alert error">{error}</div>}</main>

  return <main className="designer-page">
    <header className="designer-header">
      <div><WorkflowBackLink to={fromWorkflows ? '/workflow/workflows' : `/workflow/workflows/${id}/versions`} className="back-link">{fromWorkflows ? '← Workflows' : '← Version history'}</WorkflowBackLink><div className="designer-title"><h1>{detail.definition.name}</h1><span className="badge published">Published {item.version}</span></div></div>
      <div className="toolbar">{roles.includes('workflow-editor') && <Link className="primary-button" to={`/workflow/workflows/${id}/edit`}>Edit</Link>}<PublishedXmlExport kind="WORKFLOW" id={id} version={item.version} /></div>
    </header>
    {error && <div className="alert error">{error}</div>}
    <section className="bpmn-readonly-shell">
      <div className="readonly-banner"><div><strong>Historical workflow version {item.version}</strong><span>This immutable snapshot is read-only. Editing the current workflow creates or opens a separate draft.</span></div><span className="readonly-version-date">Published {item.publishedAt ? new Date(item.publishedAt).toLocaleString() : '—'} by <DirectoryUserName id={item.publishedBy || 'unknown'} /></span></div>
      {processInstanceId && <p className="help">Configuration for this execution, including supplied reusable overrides.</p>}
      {(!processInstanceId || contextXml) && <BpmnReadOnlyViewer key={item.id} xml={contextXml || item.bpmnXml} reusableVersions={reusableVersions} decisionVersions={decisionVersions} businessCalendars={businessCalendars} onError={onViewerError} />}
    </section>
  </main>
}
