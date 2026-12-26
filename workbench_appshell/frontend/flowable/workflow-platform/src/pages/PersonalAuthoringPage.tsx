import { lazy, Suspense, useCallback, useEffect, useRef, useState } from 'react'
import { Link, useLocation, useNavigate, useParams } from 'react-router-dom'
import { QueryClient, QueryClientProvider, useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { api, authoringApi } from '../../../../flowable-shared-components/src/api/client'
import type { AuthoringKind, PersonalSnapshot, XmlExport } from '../../../../flowable-shared-components/src/api/authoringTypes'
import type { BpmnEditorHandle } from '../../../../flowable-shared-components/src/components/BpmnEditor'
import type { DmnEditorHandle } from '../../../../flowable-shared-components/src/components/DmnEditor'
import { DirectoryUserName } from '../../../../flowable-shared-components/src/components/DirectoryUserName'
import { followModuleChanges } from '../../../../flowable-shared-components/src/platform/live'
import { workflowWatch } from './workflowWatch'
import { workflowPlatformRuntime } from '../../../../flowable-shared-components/src/platform/runtime'
import { processExecutionPath } from './processNavigation'
import './personalAuthoring.css'
import { WorkflowBackLink } from '../components/WorkflowBackLink'
import { authoringContentKey } from './authoringContent'
import './dependencyReview.css'
import { AuthoringReasonDialog, type AuthoringReasonAction } from '../components/AuthoringReasonDialog'
import { AuthoringRestartDialog } from '../components/AuthoringRestartDialog'

const BpmnEditor = lazy(() => import('../../../../flowable-shared-components/src/components/BpmnEditor').then(module => ({ default: module.BpmnEditor })))
const DmnEditor = lazy(() => import('../../../../flowable-shared-components/src/components/DmnEditor').then(module => ({ default: module.DmnEditor })))
const BpmnReadOnlyViewer = lazy(() => import('../../../../flowable-shared-components/src/components/BpmnReadOnlyViewer').then(module => ({ default: module.BpmnReadOnlyViewer })))
const DmnReadOnlyViewer = lazy(() => import('../../../../flowable-shared-components/src/components/DmnReadOnlyViewer').then(module => ({ default: module.DmnReadOnlyViewer })))
const TestRunPanel = lazy(() => import('../../../../flowable-shared-components/src/components/TestRunPanel').then(module => ({ default: module.TestRunPanel })))

export function PersonalAuthoringPage({ kind }: { kind: AuthoringKind }) {
  const [client] = useState(() => new QueryClient({ defaultOptions: { queries: { retry: 1, refetchOnWindowFocus: false } } }))
  return <QueryClientProvider client={client}><AuthoringContent key={kind} kind={kind} /></QueryClientProvider>
}

function downloadXml(result: XmlExport) {
  const url = URL.createObjectURL(new Blob([result.content], { type: 'application/xml;charset=utf-8' }))
  const link = document.createElement('a'); link.href = url; link.download = result.filename
  document.body.append(link); link.click(); link.remove(); URL.revokeObjectURL(url)
}

function AuthoringContent({ kind }: { kind: AuthoringKind }) {
  const { id = '' } = useParams()
  const navigate = useNavigate()
  const location = useLocation()
  const client = useQueryClient()
  const bpmn = useRef<BpmnEditorHandle>(null)
  const dmn = useRef<DmnEditorHandle>(null)
  const canvasRoot = useRef<HTMLFieldSetElement>(null)
  // Only the initial editor document is local state. Background reads never reimport the live canvas.
  const [working, setWorking] = useState<PersonalSnapshot | null>(null)
  const [editorXml, setEditorXml] = useState('')
  const [liveXml, setLiveXml] = useState<string | null>(null)
  // The editor may normalize layout/defaults on import. Its first export is the
  // unchanged representation of editorXml, not an authored edit.
  const [importedXml, setImportedXml] = useState<string | null>(null)
  const onContentChange = useCallback((content: string | null) => {
    setLiveXml(content)
    if (content !== null) setImportedXml(initial => initial ?? content)
  }, [])
  const [generation, setGeneration] = useState(0)
  const urlTab = new URLSearchParams(location.search).get('tab') === 'publish' ? 'publish' : 'mine'
  const [requestedTab, setTab] = useState<'mine' | 'publish' | 'history'>(urlTab)
  const [openPersonalDraft, setOpenPersonalDraft] = useState(requestedTab === 'mine')
  useEffect(() => {
    setTab(urlTab)
    if (urlTab === 'mine') setOpenPersonalDraft(true)
  }, [location.search, urlTab])
  const [selected, setSelected] = useState<{ id: string; revision: number } | null>(null)
  const [candidatePage, setCandidatePage] = useState(0)
  const [historyPage, setHistoryPage] = useState(0)
  const [historyDraftId, setHistoryDraftId] = useState<string | null>(null)
  const [ownedPage, setOwnedPage] = useState(0)
  const [reasonAction, setReasonAction] = useState<AuthoringReasonAction | null>(null)
  const [restartTarget, setRestartTarget] = useState<{ revision: number; publishedVersion: number } | null>(null)
  const [message, setMessage] = useState('')
  const [error, setError] = useState('')
  const [showTestRun, setShowTestRun] = useState(false)
  const [previewTestKey, setPreviewTestKey] = useState<string | null>(null)
  const onEditorError = useCallback((text: string) => setError(text), [])
  const access = useQuery({ queryKey: ['authoring-access', kind], queryFn: ({ signal }) => authoringApi.access(kind, signal) })
  const tab = requestedTab === 'publish' && access.data && !access.data.publisher ? 'mine' : requestedTab
  const detail = useQuery({ queryKey: ['authoring-definition', kind, id], enabled: Boolean(access.data), queryFn: async () => kind === 'WORKFLOW' ? (await api.getWorkflow(id)).definition : (await api.getDecision(id)).definition })
  const mineKey = ['personal-draft', kind, id]
  const mine = useQuery({ queryKey: mineKey, enabled: Boolean(access.data?.editor), queryFn: ({ signal }) => authoringApi.mine(kind, id, signal), refetchInterval: working ? 60000 : false, refetchIntervalInBackground: false })
  const catalogue = useQuery({ queryKey: ['authoring-catalogue', kind], enabled: kind === 'WORKFLOW' && Boolean(access.data), queryFn: async () => {
    const [reusableVersions, decisionVersions, businessCalendars, notificationTemplates, notificationTemplateVersions] = await Promise.all([api.reusableVersions(), api.publishedDecisionVersions(), api.listBusinessCalendars(), api.listNotificationTemplates(), api.listNotificationTemplateVersions()])
    return { reusableVersions: reusableVersions.filter(v => v.workflowDefinitionId !== id), decisionVersions, businessCalendars: businessCalendars.filter(c => c.latestPublishedVersion), notificationTemplates, notificationTemplateVersions }
  } })
  const candidates = useQuery({ queryKey: ['publication-candidates', kind, id, candidatePage], enabled: Boolean(access.data?.publisher), queryFn: ({ signal }) => authoringApi.candidates(kind, id, candidatePage, signal) })
  const preview = useQuery({ queryKey: ['draft-preview', kind, id, selected?.id, selected?.revision], enabled: Boolean(selected), queryFn: ({ signal }) => authoringApi.preview(kind, id, selected!.id, selected!.revision, signal) })
  const historyId = historyDraftId ?? selected?.id ?? working?.draft?.id
  const history = useQuery({ queryKey: ['personal-history', kind, id, historyId, historyPage], enabled: tab === 'history' && Boolean(historyId), queryFn: ({ signal }) => authoringApi.history(kind, id, historyId!, historyPage, signal) })
  const owned = useQuery({ queryKey: ['owned-drafts', kind, id, ownedPage], enabled: Boolean(access.data?.editor), queryFn: ({ signal }) => authoringApi.owned(kind, ownedPage, false, signal, id) })
  // Initial form load only. Open is idempotent, including StrictMode and concurrent tabs.
  useEffect(() => {
    if (!access.data?.editor || !(openPersonalDraft || !access.data.publisher)) return
    let active = true
    void authoringApi.open(kind, id).then(async snapshot => {
      if (!active) return
      await client.cancelQueries({ queryKey: ['personal-draft', kind, id] })
      if (!active) return
      setImportedXml(null);setLiveXml(null);setWorking(snapshot);setEditorXml(snapshot.draft?.content ?? '')
      client.setQueryData(['personal-draft', kind, id], snapshot)
      if (kind === 'WORKFLOW') await workflowWatch(id, true)
    }).catch((failure: Error) => { if (active) setError(failure.message) })
    return () => { active = false }
  }, [access.data?.editor, access.data?.publisher, openPersonalDraft, client, kind, id])
  useEffect(() => {
    const lifetime = new AbortController()
    void followModuleChanges('workflow', 'kind=authoring', lifetime.signal, () => {
      void client.invalidateQueries({ queryKey: ['personal-draft', kind, id] })
      void client.invalidateQueries({ queryKey: ['publication-candidates', kind, id] })
      void client.invalidateQueries({ queryKey: ['authoring-definition', kind, id] })
      void client.invalidateQueries({ queryKey: ['authoring-catalogue', kind] })
      void client.invalidateQueries({ queryKey: ['draft-preview', kind, id] })
      void client.invalidateQueries({ queryKey: ['owned-drafts', kind] })
    })
    return () => lifetime.abort()
  }, [client, kind, id])

  function accept(snapshot: PersonalSnapshot, replaceCanvas = false) {
    setWorking(snapshot);client.setQueryData(mineKey, snapshot)
    if (replaceCanvas) { setImportedXml(null);setLiveXml(null);setEditorXml(snapshot.draft?.content ?? '');setGeneration(value => value + 1) }
  }
  const command = useMutation({ mutationFn: async (action: () => Promise<void>) => action(), onMutate: () => { setError('');setMessage('') },
    onError: (failure: Error) => setError(failure.message), onSettled: () => {
      void client.invalidateQueries({ queryKey: ['personal-draft', kind, id] });void client.invalidateQueries({ queryKey: ['publication-candidates', kind, id] });void client.invalidateQueries({ queryKey: ['personal-history', kind, id] });void client.invalidateQueries({ queryKey: ['owned-drafts', kind, id] })
    } })
  const run = (action: () => Promise<void>) => command.mutate(action)
  const draft = working?.draft
  const base = useQuery({ queryKey: ['authoring-base', kind, id, draft?.baseVersion], enabled: Boolean(draft && draft.baseVersion > 0 && access.data?.editor), queryFn: async () => {
    if (!draft) throw new Error('Open your draft first')
    return kind === 'WORKFLOW' ? (await api.workflowVersion(id, draft.baseVersion)).bpmnXml : (await api.decisionVersion(id, draft.baseVersion)).dmnXml
  } })
  const liveKey = liveXml === null ? null : authoringContentKey(liveXml, kind)
  function comparisonKey(content: string) {
    const key = authoringContentKey(content, kind)
    return importedXml !== null && key === authoringContentKey(editorXml, kind) ? authoringContentKey(importedXml, kind) : key
  }
  const unsaved = Boolean(draft && liveKey !== null && liveKey !== comparisonKey(draft.content))
  const submissionChanged = liveKey !== null && Boolean(draft && (draft.baseVersion === 0 || (typeof base.data === 'string' && liveKey !== comparisonKey(base.data))))
  const latest = mine.data?.draft?.id === draft?.id ? mine.data : working
  const latestPublished = Math.max(latest?.latestPublishedVersion ?? 0, detail.data?.latestPublishedVersion ?? 0)
  const outdated = Boolean(draft && (latest?.staleBase || draft.baseVersion < latestPublished))
  const changed = Boolean(draft && mine.data && (mine.data.draft?.id !== draft.id || mine.data.draft.revision !== draft.revision))
  const frozen = draft?.state === 'SUBMITTED'
  const blocked = command.isPending || changed || frozen || Boolean(mine.error) || importedXml === null
  const saveState = command.isPending ? 'Processing…' : changed ? 'Draft changed in another session' : mine.error ? 'Unable to confirm saved draft' : liveKey === null ? 'Checking changes…' : unsaved ? 'Unsaved changes' : `All changes saved · Draft R${draft?.revision}`
  useEffect(() => { if (canvasRoot.current) canvasRoot.current.inert = Boolean(blocked) }, [blocked, draft?.id, frozen, tab])
  const pendingUpdates = latest?.updates ?? []
  const showXmlExports = kind === 'WORKFLOW'
  const root = kind === 'WORKFLOW' ? '/workflow/workflows' : '/workflow/decisions'
  async function xml() { const editor = kind === 'WORKFLOW' ? bpmn.current : dmn.current;if (!editor) throw new Error('The designer is not ready');return editor.saveXml() }
  async function save() {
    if (!draft || !working) throw new Error('Open your draft first')
    const content = await xml()
    if (authoringContentKey(content, kind) === comparisonKey(draft.content)) {
      const current = await authoringApi.mine(kind, id)
      if (current.draft?.id !== draft.id || current.draft.revision !== draft.revision) throw new Error('Draft changed in another session; reload before continuing. Your canvas is preserved.')
      accept(current);return current
    }
    const result = await authoringApi.save(kind, id, content, draft.revision);accept(result);return result
  }
  function askReason(title: string, label: string, confirm: string, action: (reason: string) => Promise<void>) {
    setError('');setReasonAction({ title, label, confirm, action })
  }
  async function open() { accept(await authoringApi.open(kind, id), true);if (kind === 'WORKFLOW') await workflowWatch(id, true);setTab('mine');setMessage('Your personal draft is open. Other users have independent drafts.') }
  async function submit(auditNote: string) { if (!submissionChanged) throw new Error('Change the workflow before submitting for publication.');const saved = await save();accept(await authoringApi.action(kind, id, 'submit', saved.draft!.revision, auditNote));setMessage('Submitted for an independent publisher. This revision is now read-only.') }
  async function reviewUpdates(apply: boolean) {
    if (!draft || !latest) return
    if (kind === 'WORKFLOW') await catalogue.refetch({ throwOnError: true })
    const saved = await authoringApi.review(kind, id, await xml(), draft.revision, latest.reviewRevision, apply)
    if (!saved.draft) throw new Error('Could not confirm the saved draft. Reload before continuing.')
    accept(saved, true)
    setMessage(`${apply ? 'Updates applied' : 'Selected versions retained'} and saved to draft R${saved.draft.revision}. You can continue editing or submit for publication later.`)
  }
  async function validate() { await save();const result = await authoringApi.validate(kind, id);setMessage(result.valid ? 'Validation passed' : 'Validation needs attention');if (!result.valid) throw new Error(result.issues.join('; ')) }
  async function archive(auditNote: string) { if (!draft) return;const result = await authoringApi.action(kind, id, 'discard', draft.revision, auditNote);accept({ ...result, draft: null }, true);setMessage('Draft archived. Saved revisions remain in history.') }
  async function restartLatest() {
    if (!restartTarget) return
    const result = await authoringApi.restartLatest(kind, id, restartTarget.revision, restartTarget.publishedVersion)
    if (!result.draft || result.draft.id !== draft?.id || result.draft.baseVersion !== restartTarget.publishedVersion || result.staleBase) {
      throw new Error('Could not confirm the restarted draft. Your canvas is preserved. Reload before continuing.')
    }
    // Never replace the editor until the explicitly confirmed command succeeds.
    await client.cancelQueries({ queryKey: mineKey })
    accept(result, true);setRestartTarget(null)
    setMessage(`Draft started from published V${result.draft.baseVersion}. Previous saved revisions remain in draft history. Reapply any changes you still need.`)
    await client.invalidateQueries({ queryKey: ['authoring-definition', kind, id] })
    await client.invalidateQueries({ queryKey: ['draft-preview', kind, id] })
  }
  const visiblePreview = (tab === 'publish' || tab === 'history') ? preview.data : null
  const previewOutdated = Boolean(visiblePreview?.staleBase || visiblePreview?.draft && visiblePreview.draft.baseVersion < latestPublished)
  const ownPreview = Boolean(visiblePreview?.authors.includes(access.data?.id ?? ''))
  const catalogueProps = { reusableVersions: catalogue.data?.reusableVersions ?? [], decisionVersions: catalogue.data?.decisionVersions ?? [], businessCalendars: catalogue.data?.businessCalendars ?? [], notificationTemplates: catalogue.data?.notificationTemplates ?? [], notificationTemplateVersions: catalogue.data?.notificationTemplateVersions ?? [] }
  const canTestWorkflow = kind === 'WORKFLOW' && detail.data && 'workflowType' in detail.data && detail.data.workflowType === 'MAIN' && workflowPlatformRuntime().roles.includes('superadmin')
  const canTest = canTestWorkflow && latestPublished > 0
  const selectedTestKey = visiblePreview?.draft ? `${visiblePreview.draft.id}:${visiblePreview.draft.revision}:${visiblePreview.contentSha256}` : null
  const canTestPreview = canTestWorkflow && tab === 'publish' && access.data?.publisher && visiblePreview?.draft?.state === 'SUBMITTED'
  const viewer = (content: string) => <Suspense fallback={<p role="status">Loading read-only diagram…</p>}>{kind === 'WORKFLOW'
    ? <BpmnReadOnlyViewer xml={content} {...catalogueProps} onError={onEditorError} />
    : <DmnReadOnlyViewer xml={content} onError={onEditorError} />}</Suspense>

  return <main className="designer-page personal-authoring">
    <header className="designer-header"><div><WorkflowBackLink to={root}>← {kind === 'WORKFLOW' ? 'Workflows' : 'Decisions'}</WorkflowBackLink><h1>{detail.data?.name ?? 'Authoring'}</h1><p>Published {latestPublished || '—'}{draft && ` · My draft R${draft.revision} · ${outdated ? 'Outdated' : draft.state}`}</p></div>
      <div className="toolbar">{access.data?.editor && <button onClick={() => { setOpenPersonalDraft(true);setTab('mine') }}>My draft</button>}{access.data?.publisher && <button onClick={() => setTab('publish')}>Drafts for publication ({candidates.data?.totalElements ?? 0})</button>}{(historyId || Boolean(owned.data?.items.length)) && <button onClick={() => { setHistoryDraftId(selected?.id ?? draft?.id ?? owned.data?.items[0]?.draftId ?? null);setTab('history') }}>Draft history</button>}<Link to={`${root}/${id}/versions`}>Versions & audit</Link>
        {showXmlExports && latestPublished > 0 && <button disabled={command.isPending} onClick={() => run(async () => downloadXml(await authoringApi.exportPublished(kind, id, latestPublished)))}>Export published XML</button>}{canTest && tab === 'mine' && <button onClick={() => setShowTestRun(value => !value)}>{showTestRun ? 'Close test' : `Test run V${latestPublished}`}</button>}</div>
    </header>
    {(access.isPending || detail.isPending) && <p role="status">Loading authoring permissions and definition…</p>}
    {[access.error, detail.error, mine.error, candidates.error, preview.error, history.error, catalogue.error, base.error].filter(Boolean).map((e, i) => <p className="alert error" role="alert" key={i}>{e!.message}</p>)}
    {error && !reasonAction && !restartTarget && <p className="alert error" role="alert">{error}</p>}{message && <div className="alert success authoring-message" role="status"><span>{message}</span><button type="button" aria-label="Close message" title="Close message" onClick={() => setMessage('')}><span aria-hidden="true">×</span></button></div>}
    {tab === 'mine' && access.data?.editor && draft && pendingUpdates.length > 0 && <section className="dependency-review-banner" aria-label="Pending dependency updates"><strong>Needs review — dependency updates</strong><ul>{pendingUpdates.map(update => <li key={`${update.kind}-${update.elementId}-${update.dependencyId}`}><Link target="_blank" rel="noopener noreferrer" to={update.kind.startsWith('EMAIL_') ? `/workflow/email-templates?templateKey=${encodeURIComponent(update.name)}&version=${update.targetVersion}` : `/workflow/${update.kind === 'DMN' ? 'decisions' : 'workflows'}/${update.dependencyId}/versions/${update.targetVersion}`}>{update.name}</Link> · V{update.previousVersion} → V{update.targetVersion}</li>)}</ul><p>Both options save your draft and review choice. You can continue editing and submit for publication later.</p><button disabled={blocked} onClick={() => run(() => reviewUpdates(true))}>Apply updates and save draft</button><button disabled={blocked} onClick={() => run(() => reviewUpdates(false))}>Keep selected versions and save draft</button>{frozen && <p>This submitted revision is read-only. Archive this draft to start a new one.</p>}</section>}
    {showTestRun && canTest && tab === 'mine' && detail.data && <Suspense fallback={<p role="status">Loading test console…</p>}><TestRunPanel workflowKey={detail.data.key} workflowVersion={latestPublished} onCancel={() => setShowTestRun(false)} onStarted={process => navigate(processExecutionPath(process, location.pathname + location.search + location.hash))} /></Suspense>}
    {tab === 'mine' && access.data?.editor && <>
      {!draft && <section className="empty-state"><p>Open your personal draft to start or continue editing.</p><button className="primary-button" disabled={command.isPending} onClick={() => run(open)}>Edit</button></section>}
      {draft && <>
        {changed && <div className="alert" role="status">Your draft changed in another session. Your canvas is preserved. <button onClick={() => { if (window.confirm('Replace your unsaved canvas with the latest saved revision?')) run(open) }}>Reload saved draft</button></div>}
        {outdated && <section className="dependency-review-banner" aria-label="Outdated draft"><strong>Outdated</strong><p>A newer workflow version has been published. Update to the latest version to continue.</p>
          <button disabled={command.isPending || changed || Boolean(mine.error) || latestPublished <= draft.baseVersion} onClick={() => { setError('');setRestartTarget({ revision: draft.revision, publishedVersion: latestPublished }) }}>Start from latest published version</button></section>}
        <div className="toolbar draft-toolbar" role="toolbar" aria-label="Draft actions">{!frozen && <><span className="draft-save-state">{saveState}</span><button disabled={blocked || !unsaved} onClick={() => run(async () => { await save();setMessage('Draft saved') })}>Save draft</button><button disabled={blocked} onClick={() => run(validate)}>Validate</button><button className="primary-button" disabled={blocked || !submissionChanged || pendingUpdates.length > 0 || outdated} onClick={() => askReason('Submit for publication', 'Change reason', 'Submit for publication', submit)}>Submit for publication</button></>}<button disabled={command.isPending || changed} onClick={() => askReason('Archive draft — saved revisions remain in history', 'Archive reason', 'Archive draft', archive)}>Archive draft</button>{showXmlExports && <button disabled={command.isPending} onClick={() => run(async () => downloadXml(await authoringApi.exportDraft(kind, id, draft.id, draft.revision)))}>Export saved XML</button>}
          {!frozen && kind === 'WORKFLOW' && <div className="diagram-tools" role="group" aria-label="Diagram controls"><button disabled={blocked} onClick={() => bpmn.current?.undo()}>Undo</button><button disabled={blocked} onClick={() => bpmn.current?.redo()}>Redo</button><button aria-label="Zoom out" onClick={() => bpmn.current?.zoomOut()}>−</button><button aria-label="Zoom in" onClick={() => bpmn.current?.zoomIn()}>+</button><button onClick={() => bpmn.current?.fit()}>Fit</button></div>}
        </div>
        {frozen ? viewer(draft.content) : <fieldset ref={canvasRoot} disabled={Boolean(blocked)} className="personal-canvas" aria-label="Personal draft editor"><Suspense fallback={<p role="status">Loading designer…</p>}>{kind === 'WORKFLOW' ? <BpmnEditor key={`${draft.id}-${generation}`} ref={bpmn} xml={editorXml} disabled={blocked} {...catalogueProps} onContentChange={onContentChange} onError={onEditorError} /> : <DmnEditor key={`${draft.id}-${generation}`} ref={dmn} xml={editorXml} onContentChange={onContentChange} onError={onEditorError} />}</Suspense></fieldset>}
      </>}
    </>}
    {(tab === 'publish' || !access.data?.editor) && access.data?.publisher && <section aria-label="Drafts for publication">
      <h2>Drafts for publication</h2><p>Review the selected saved revision. You cannot publish a draft you own or authored.</p>
      <div className="authoring-table-scroll"><table><thead><tr><th>Owner</th><th>Revision</th><th>Based on</th><th>Change reason</th><th>Submitted</th><th>Status</th><th>Action</th></tr></thead><tbody>{candidates.data?.items.map(candidate => <tr key={candidate.id}><td><DirectoryUserName id={candidate.owner} /></td><td>R{candidate.revision}</td><td>V{candidate.baseVersion}</td><td className="publication-change-reason">{candidate.note?.trim() ? candidate.note : '—'}</td><td>{new Date(candidate.updatedAt).toLocaleString()}</td><td>{candidate.staleBase || candidate.baseVersion < latestPublished ? 'Outdated' : candidate.needsReview ? 'Needs dependency review' : 'Submitted'}</td><td><button onClick={() => { setSelected({ id: candidate.id, revision: candidate.revision });setTab('publish') }}>Review draft</button></td></tr>)}</tbody></table></div>
      {candidates.data?.totalElements === 0 && <p>No submitted drafts.</p>}<div className="toolbar"><button disabled={candidatePage === 0} onClick={() => setCandidatePage(p => p - 1)}>Previous drafts</button><button disabled={(candidatePage + 1) * 25 >= (candidates.data?.totalElements ?? 0)} onClick={() => setCandidatePage(p => p + 1)}>Next drafts</button><button onClick={() => void candidates.refetch()}>Refresh drafts</button></div>
    </section>}
    {tab === 'history' && <section aria-label="Draft revision history"><h2>Saved revision history</h2><p>Every saved revision remains available, including submitted and archived content.</p>
      {access.data?.editor && <><label>My saved drafts<select aria-label="My saved drafts" value={historyId ?? ''} onChange={event => { setHistoryDraftId(event.target.value);setHistoryPage(0);setSelected(null) }}><option value="">Select a draft</option>{historyId && !owned.data?.items.some(item => item.draftId === historyId) && <option value={historyId}>Selected draft {historyId}</option>}{owned.data?.items.map(item => <option key={item.draftId} value={item.draftId}>{item.staleBase ? 'Outdated' : item.state} · R{item.revision} · {item.draftId}</option>)}</select></label><button disabled={ownedPage === 0} onClick={() => setOwnedPage(page => page - 1)}>Newer saved drafts</button><button disabled={(ownedPage + 1) * 100 >= (owned.data?.totalElements ?? 0)} onClick={() => setOwnedPage(page => page + 1)}>Older saved drafts</button></>}
      <table><thead><tr><th>Revision</th><th>Action</th><th>Actor</th><th>Time</th><th>Note</th><th>Action</th></tr></thead><tbody>{history.data?.items.map(revision => <tr key={revision.revision}><td>R{revision.revision}</td><td>{revision.action}</td><td><DirectoryUserName id={revision.actor} /></td><td>{new Date(revision.occurredAt).toLocaleString()}</td><td>{revision.note}</td><td><button onClick={() => setSelected({ id: historyId!, revision: revision.revision })}>View revision</button></td></tr>)}</tbody></table><div className="toolbar"><button disabled={historyPage === 0} onClick={() => setHistoryPage(p => p - 1)}>Previous revisions</button><button disabled={(historyPage + 1) * 25 >= (history.data?.totalElements ?? 0)} onClick={() => setHistoryPage(p => p + 1)}>Next revisions</button></div></section>}
    {visiblePreview?.draft && <section aria-label="Read-only draft preview">
      <div className="authoring-preview-heading"><h2>Read-only preview · R{visiblePreview.draft.revision}</h2><div className="toolbar" role="toolbar" aria-label="Preview actions">{showXmlExports && <button disabled={command.isPending} onClick={() => run(async () => downloadXml(await authoringApi.exportDraft(kind, id, visiblePreview.draft!.id, visiblePreview.draft!.revision)))}>Export selected XML</button>}{canTestPreview && <button disabled={command.isPending} onClick={() => setPreviewTestKey(value => value === selectedTestKey ? null : selectedTestKey)}>{previewTestKey === selectedTestKey ? 'Close test' : `Test workflow R${visiblePreview.draft.revision}`}</button>}{tab === 'publish' && <button className="primary-button" disabled={command.isPending || ownPreview || previewOutdated || visiblePreview.updates.length > 0 || visiblePreview.draft.state !== 'SUBMITTED'} onClick={() => askReason('Publish selected revision', 'Publication reason', 'Publish selected revision', async reason => { const result = await authoringApi.publish(kind, id, visiblePreview, reason);setSelected(null);setMessage(`Published immutable version ${result.version}`);await client.invalidateQueries({ queryKey: ['authoring-definition', kind, id] }) })}>Publish selected revision</button>}</div></div>
      <p>Owner: <DirectoryUserName id={visiblePreview.draft.owner} /> · {visiblePreview.draft.note}</p><p>{visiblePreview.contentSha256}</p>
      {canTestPreview && previewTestKey === selectedTestKey && <Suspense fallback={<p role="status">Loading draft test console…</p>}><TestRunPanel key={selectedTestKey} draft={{ definitionId: id, id: visiblePreview.draft.id, revision: visiblePreview.draft.revision, contentSha256: visiblePreview.contentSha256 }} onCancel={() => setPreviewTestKey(null)} onStarted={process => navigate(processExecutionPath(process, location.pathname + location.search + location.hash))} /></Suspense>}
      {viewer(visiblePreview.draft.content)}
      {previewOutdated && tab === 'publish' && <p role="status">Outdated. The owner must start from the latest published version and submit a new revision.</p>}
      {ownPreview && <p role="status">Another publisher must publish this draft because you own or authored it.</p>}
    </section>}
    {reasonAction && <AuthoringReasonDialog action={reasonAction} pending={command.isPending} error={error} onCancel={() => setReasonAction(null)} onConfirm={reason => run(async () => { await reasonAction.action(reason);setReasonAction(null) })} />}
    {restartTarget && <AuthoringRestartDialog version={restartTarget.publishedVersion} pending={command.isPending} error={error} onCancel={() => { setRestartTarget(null);setError('') }} onConfirm={() => run(restartLatest)} />}
  </main>
}
