import { useCallback, useEffect, useRef, useState } from 'react'
import { Link, useLocation, useNavigate, useParams } from 'react-router-dom'
import { processExecutionPath } from './processNavigation'
import { api } from '../../../../flowable-shared-components/src/api/client'
import type { BusinessCalendarSummary, NotificationTemplateSummary, NotificationTemplateVersion, PublishedDecisionVersion, ReusableVersion, ValidationIssue, WorkflowDetail, WorkflowVersion } from '../../../../flowable-shared-components/src/api/types'
import { validateDiagram } from '../../../../flowable-shared-components/src/bpmn/validateDiagram'
import { BpmnEditor, type BpmnEditorHandle } from '../../../../flowable-shared-components/src/components/BpmnEditor'
import { BpmnReadOnlyViewer } from '../../../../flowable-shared-components/src/components/BpmnReadOnlyViewer'
import { TestRunPanel } from '../../../../flowable-shared-components/src/components/TestRunPanel'
import { QueryClient, QueryClientProvider, useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { workflowWatch } from './workflowWatch'
import { followModuleChanges } from '../../../../flowable-shared-components/src/platform/live'
import './dependencyReview.css'

export function DesignerPage() {
  const [client] = useState(() => new QueryClient({ defaultOptions: { queries: { retry: 1 } } }))
  return <QueryClientProvider client={client}><DesignerContent /></QueryClientProvider>
}

function DesignerContent() {
  const { id = '' } = useParams()
  const navigate = useNavigate()
  const location = useLocation()
  const editorRef = useRef<BpmnEditorHandle>(null)
  const [detail, setDetail] = useState<WorkflowDetail | null>(null)
  const [draft, setDraft] = useState<WorkflowVersion | null>(null)
  // A save updates draft metadata, but must not re-import the already edited canvas.
  const [editorXml, setEditorXml] = useState('')
  const [published, setPublished] = useState<WorkflowVersion | null>(null)
  const [reusableVersions, setReusableVersions] = useState<ReusableVersion[]>([])
  const [decisionVersions, setDecisionVersions] = useState<PublishedDecisionVersion[]>([])
  const [businessCalendars, setBusinessCalendars] = useState<BusinessCalendarSummary[]>([])
  const [notificationTemplates, setNotificationTemplates] = useState<NotificationTemplateSummary[]>([])
  const [notificationTemplateVersions, setNotificationTemplateVersions] = useState<NotificationTemplateVersion[]>([])
  const [issues, setIssues] = useState<ValidationIssue[]>([])
  const [message, setMessage] = useState('')
  const [error, setError] = useState('')
  const [busy, setBusy] = useState(false)
  const [draftConflict, setDraftConflict] = useState(false)
  const [editorGeneration, setEditorGeneration] = useState(0)
  const [showTestRun, setShowTestRun] = useState(false)
  const queryClient = useQueryClient()
  const reviewKey = ['dependency-review', id] as const
  const review = useQuery({ queryKey: reviewKey,
    queryFn: ({ signal }) => api.dependencyReview(id, signal), enabled: Boolean(detail),
    refetchInterval: draft && !busy ? 60000 : false, refetchIntervalInBackground: false,
  })
  // Background reads detect changes without replacing the author's live canvas.
  const draftChanged = Boolean(draft && (draftConflict || review.data && (
    !review.data.draft || review.data.draft.id !== draft.id || review.data.draft.lockVersion > draft.lockVersion
  )))
  const watch = useQuery({ queryKey: ['workflow-watch', id], queryFn: ({ signal }) => workflowWatch(id, undefined, signal), enabled: Boolean(detail) })
  useEffect(() => {
    const lifetime = new AbortController()
    void followModuleChanges('workflow', '', lifetime.signal, () => { void queryClient.invalidateQueries({ queryKey: ['dependency-review', id] }) })
    return () => lifetime.abort()
  }, [id, queryClient])
  const changeWatch = useMutation({ mutationFn: (watching: boolean) => workflowWatch(id, watching),
    onSuccess: (value) => queryClient.setQueryData(['workflow-watch', id], value),
  })

  const onEditorError = useCallback((value: string) => setError(value), [])

  useEffect(() => {
    let active = true
    Promise.all([api.getWorkflow(id), api.versions(id), api.reusableVersions(), api.publishedDecisionVersions(), api.openWorkflowDraft(id)])
      .then(([workflow, workflowVersions, versions, decisions, opened]) => {
        if (!active) return
        setDetail(workflow)
        setDraft(opened.draft ?? null)
        setEditorXml(opened.draft?.bpmnXml ?? '')
        queryClient.setQueryData(['dependency-review', id], opened)
        setPublished(workflowVersions
          .filter((version) => version.status === 'PUBLISHED')
          .sort((left, right) => right.version - left.version)[0] ?? null)
        setReusableVersions(versions.filter((version) => version.workflowDefinitionId !== id))
        setDecisionVersions(decisions)
      })
      .catch((reason: Error) => { if (active) setError(reason.message) })
    api.listBusinessCalendars()
      .then((calendars) => setBusinessCalendars(calendars.filter((calendar) => calendar.latestPublishedVersion)))
      .catch(() => setBusinessCalendars([]))
    Promise.all([api.listNotificationTemplates(), api.listNotificationTemplateVersions()])
      .then(([templates, versions]) => {
        setNotificationTemplates(templates)
        setNotificationTemplateVersions(versions)
      })
      .catch(() => {
        setNotificationTemplates([])
        setNotificationTemplateVersions([])
      })
    return () => { active = false }
  }, [id, queryClient])

  async function xml() {
    if (!editorRef.current) throw new Error('The BPMN designer is not ready')
    return editorRef.current.saveXml()
  }

  async function save(showMessage = true) {
    if (!draft) throw new Error('No editable draft')
    const saved = await api.saveDraft(id, await xml(), draft.lockVersion)
    setDraft(saved)
    setIssues([])
    if (showMessage) setMessage(`Draft version ${saved.version} saved`)
    return saved
  }

  async function run(action: () => Promise<void>) {
    setBusy(true); setError(''); setMessage('')
    try { await action() } catch (reason) {
      if (reason instanceof Error && 'code' in reason && ['DRAFT_CONCURRENTLY_MODIFIED', 'WORKFLOW_DRAFT_NOT_FOUND'].includes(String(reason.code))) {
        setDraftConflict(true)
      } else setError(reason instanceof Error ? reason.message : 'Operation failed')
    }
    finally { setBusy(false); void review.refetch() }
  }

  async function refreshWorkflow() {
    // Discard local edits only after every latest-version read succeeds.
    await queryClient.cancelQueries({ queryKey: reviewKey })
    const [workflow, workflowVersions, reusables, decisions, opened, templates, templateVersions] = await Promise.all([
      api.getWorkflow(id), api.versions(id), api.reusableVersions(), api.publishedDecisionVersions(), api.openWorkflowDraft(id),
      api.listNotificationTemplates(), api.listNotificationTemplateVersions(),
    ])
    setDetail(workflow)
    setPublished(workflowVersions.filter(version => version.status === 'PUBLISHED')
      .sort((left, right) => right.version - left.version)[0] ?? null)
    setDraft(opened.draft ?? null)
    setEditorXml(opened.draft?.bpmnXml ?? '')
    setEditorGeneration(value => value + 1)
    setReusableVersions(reusables.filter(version => version.workflowDefinitionId !== id))
    setDecisionVersions(decisions)
    setNotificationTemplates(templates)
    setNotificationTemplateVersions(templateVersions)
    queryClient.setQueryData(reviewKey, opened)
    setDraftConflict(false)
    setIssues([])
    setShowTestRun(false)
  }

  async function validate() {
    const bpmnXml = await xml()
    const clientIssues = await validateDiagram(bpmnXml)
    if (clientIssues.length > 0) {
      setIssues(clientIssues)
      setMessage('Client validation found issues')
      return
    }
    await save(false)
    const result = await api.validate(id)
    setIssues(result.issues)
    setMessage(result.valid ? 'Frontend, application and Flowable validation passed' : 'Backend validation found issues')
  }

  async function publish() {
    const bpmnXml = await xml()
    const clientIssues = await validateDiagram(bpmnXml)
    if (clientIssues.length > 0) {
      setIssues(clientIssues)
      setMessage('Resolve validation issues before publishing')
      return
    }
    const saved = await save(false)
    const latestReview = await api.dependencyReview(id)
    queryClient.setQueryData(reviewKey, latestReview)
    if (latestReview.updates.length) throw new Error('Review the dependency updates before publishing.')
    const result = await api.publish(id, saved.lockVersion, latestReview.revision)
    setMessage(`Published immutable version ${result.version}`)
    setDraft(null)
    setTimeout(() => navigate(`/workflow/workflows/${id}/versions`), 700)
  }

  async function createDraft() {
    await api.createDraft(id)
    const opened = await api.openWorkflowDraft(id)
    const created = opened.draft
    if (!created) throw new Error('No editable draft is available')
    queryClient.setQueryData(reviewKey, opened)
    setDraft(created)
    setEditorXml(created.bpmnXml)
    setIssues([])
    setMessage(`Editing draft version ${created.version}; published versions remain unchanged until you publish`)
  }

  async function reviewUpdates(applyUpdates: boolean) {
    if (!draft || !review.data) return
    // Refresh catalogue before changing the live editor. A failed read leaves all local work in place.
    const [reusables, decisions] = await Promise.all([api.reusableVersions(), api.publishedDecisionVersions()])
    const emailCatalogue = applyUpdates && review.data.updates.some(update => update.kind.startsWith('EMAIL_'))
      ? await Promise.all([api.listNotificationTemplates(), api.listNotificationTemplateVersions()]) : null
    const result = await api.reviewDependencies(id, await xml(), draft.lockVersion, review.data.revision, applyUpdates)
    if (!result.draft) throw new Error('The draft is no longer editable')
    setDraft(result.draft)
    setEditorXml(result.draft.bpmnXml)
    queryClient.setQueryData(reviewKey, result)
    setReusableVersions(reusables.filter(version => version.workflowDefinitionId !== id))
    setDecisionVersions(decisions)
    if (emailCatalogue) {
      setNotificationTemplates(emailCatalogue[0])
      setNotificationTemplateVersions(emailCatalogue[1])
    }
    setIssues([])
    setMessage(applyUpdates ? 'Dependency updates applied. Validate the draft before publishing.' : 'Selected versions retained for this draft. Newer publications will require review again.')
  }

  if (!detail) return <main className="page"><div className="loading">Loading workflow…</div>{error && <div className="alert error">{error}</div>}</main>

  return (
    <main className="designer-page">
      <header className="designer-header">
        <div><Link to="/workflow/workflows" className="back-link">← Workflows</Link><div className="designer-title"><h1>{detail.definition.name}</h1><span className={`badge ${detail.definition.workflowType.toLowerCase()}`}>{detail.definition.workflowType}</span>{published && <span>Published {published.version}</span>}{draft && <span>Draft {draft.version}</span>}</div></div>
        <div className="toolbar">
          <button type="button" className="link-button" aria-pressed={watch.data?.watching ?? false}
            disabled={!watch.data || changeWatch.isPending} onClick={() => changeWatch.mutate(!watch.data?.watching)}>
            {watch.data?.watching ? 'Watching workflow' : 'Watch this workflow'}
          </button>
          {draft && <><button type="button" disabled={busy || draftChanged} className='link-button' onClick={() => editorRef.current?.undo()}>Undo</button>
          <button type="button" disabled={busy || draftChanged} className='link-button' onClick={() => editorRef.current?.redo()}>Redo</button>
          <button className='link-button' onClick={() => editorRef.current?.zoomOut()}>−</button>
          <button className='link-button' onClick={() => editorRef.current?.zoomIn()}>+</button>
          <button className='link-button' onClick={() => editorRef.current?.fit()}>Fit</button>
          <button className='link-button' onClick={() => run(async () => { await save() })} disabled={busy || draftChanged}>Save draft</button>
          <button className='link-button' onClick={() => run(validate)} disabled={busy || draftChanged}>Validate</button>
          <button className="primary-button" onClick={() => run(publish)} disabled={busy || draftChanged || review.isPending || review.isError || Boolean(review.data?.updates.length)}>Publish</button></>}
          {published && detail.definition.workflowType === 'MAIN' && <button className='link-button' onClick={() => setShowTestRun((visible) => !visible)}>{showTestRun ? 'Close test' : `Test run v${published.version}`}</button>}
        </div>
      </header>
      {draftChanged && !busy && <div className="alert workflow-update-notice" role="status">
        This workflow has changed in another session. Click <button type="button" onClick={() => run(refreshWorkflow)}>Refresh</button> to load the latest workflow.
        <p>Your unsaved changes are preserved until you refresh. Refresh replaces them with the latest saved version.</p>
      </div>}
      {(watch.error || changeWatch.error) && <div className="alert error" role="alert">{(changeWatch.error ?? watch.error)?.message}</div>}
      {watch.data?.watching && <div className="workflow-watch-note">You’ll receive personal inbox alerts when this workflow needs dependency review.</div>}
      {draft && review.isError && <div className="alert error" role="alert">Dependency updates could not be checked. Your editor content is preserved. <button type="button" onClick={() => void review.refetch()}>Retry</button></div>}
      {draft && !draftChanged && Boolean(review.data?.updates.length) && <section className="dependency-review-banner" aria-label="Pending dependency updates" role="status">
        <strong>Needs review — dependency updates</strong>
        <p>Review these published versions before publishing this draft. Your canvas changes are included when you apply or keep selected versions.</p>
        <ul>{review.data!.updates.map(update => <li key={`${update.kind}-${update.elementId}-${update.dependencyId}`}>
          <Link to={update.kind.startsWith('EMAIL_') ? `/workflow/email-templates?templateKey=${encodeURIComponent(update.name)}&version=${update.targetVersion}` : update.kind === 'DMN' ? `/workflow/decisions/${update.dependencyId}/versions/${update.targetVersion}` : `/workflow/workflows/${update.dependencyId}/versions/${update.targetVersion}`} target="_blank" rel="noopener noreferrer">{update.name}</Link>
          {' '}({update.kind.startsWith('EMAIL_') ? update.kind === 'EMAIL_FINAL' ? 'Final reminder email template' : 'Email template' : update.kind === 'DMN' ? 'Decision' : 'Reusable workflow'}) · v{update.previousVersion} → v{update.targetVersion}
        </li>)}</ul>
        {review.data!.updates.some(update => update.kind.startsWith('EMAIL_')) && <p>Review the email content and template value mappings before validating and publishing. Published workflows and running instances keep their selected versions.</p>}
        <div className="dependency-review-actions"><button type="button" disabled={busy} onClick={() => run(() => reviewUpdates(true))}>Apply updates and mark reviewed</button>
          <button type="button" disabled={busy} onClick={() => run(() => reviewUpdates(false))}>Keep selected versions for this draft</button></div>
      </section>}
      {showTestRun && published && detail.definition.workflowType === 'MAIN' && <TestRunPanel workflowKey={detail.definition.key} workflowVersion={published.version} onCancel={() => setShowTestRun(false)} onStarted={(processInstanceId) => navigate(processExecutionPath(processInstanceId, location.pathname + location.search + location.hash))} />}
      {message && <div className="alert success">{message}</div>}
      {error && <div className="alert error">{error}</div>}
      {issues.length > 0 && <div className="validation-drawer"><strong>Validation</strong><ul>{issues.map((issue, index) => <li key={`${issue.code}-${index}`}><code>{issue.code}</code> {issue.message}{issue.elementId && <span> · {issue.elementId}</span>}</li>)}</ul></div>}
      {draft ? (
        <BpmnEditor key={`${draft.id}-${editorGeneration}`} ref={editorRef} disabled={busy || draftChanged} xml={editorXml} reusableVersions={reusableVersions} decisionVersions={decisionVersions} businessCalendars={businessCalendars} notificationTemplates={notificationTemplates} notificationTemplateVersions={notificationTemplateVersions} onError={onEditorError} />
      ) : published ? (
        <section className="bpmn-readonly-shell">
          <div className="readonly-banner"><div><strong>Viewing published version {published.version}</strong><span>Inspect the current workflow without changing it. Edit creates a versioned working copy automatically.</span></div><button className="primary-button" onClick={() => run(createDraft)} disabled={busy}>Edit workflow</button></div>
          <BpmnReadOnlyViewer key={published.id} xml={published.bpmnXml} reusableVersions={reusableVersions} decisionVersions={decisionVersions} businessCalendars={businessCalendars} notificationTemplates={notificationTemplates} notificationTemplateVersions={notificationTemplateVersions} onError={onEditorError} />
        </section>
      ) : <div className="empty-state large"><h2>No workflow version</h2><p>No draft or published version is available.</p></div>}
    </main>
  )
}
