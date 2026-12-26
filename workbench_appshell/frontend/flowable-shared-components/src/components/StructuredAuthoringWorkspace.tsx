import { useCallback, useEffect, useRef, useState, type ReactNode } from 'react'
import { QueryClient, QueryClientProvider, useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import type { StructuredAccess, StructuredApi, StructuredDraft, StructuredPage, StructuredSnapshot } from '../api/structuredAuthoring'
import { DirectoryUserName, DirectoryUserNames } from './DirectoryUserName'
import './structuredAuthoring.css'

function Provider({ children }: { children: ReactNode }) {
  const [client] = useState(() => new QueryClient({ defaultOptions: { queries: { retry: false, refetchOnWindowFocus: false } } }))
  return <QueryClientProvider client={client}>{children}</QueryClientProvider>
}

export function StructuredAuthoringPermissions<T>({ api, children }: { api: StructuredApi<T>; children(access: StructuredAccess | undefined): ReactNode }) {
  return <Provider><PermissionsContent api={api}>{children}</PermissionsContent></Provider>
}
function PermissionsContent<T>({ api, children }: { api: StructuredApi<T>; children(access: StructuredAccess | undefined): ReactNode }) {
  const access = useStructuredAuthoringAccess(api)
  return <>{access.error && <p className="structured-error" role="alert">{access.error.message} Published configurations remain read-only.</p>}{children(access.data)}</>
}

export function useStructuredAuthoringAccess<T>(api: StructuredApi<T>) {
  return useQuery({ queryKey: ['structured-access', api.cacheKey()], queryFn: ({ signal }) => api.access(signal) })
}

interface EditorProps<T> { content: T; onChange(content: T): void; readOnly: boolean }
const stateLabels: Record<StructuredDraft['state'], string> = {
  DRAFT: 'Draft', SUBMITTED: 'Submitted', PUBLISHED: 'Published', DISCARDED: 'Archived',
}

function revisionStatus(draft: StructuredDraft) {
  if (draft.state === 'PUBLISHED') return draft.publishedVersion ? `Published as V${draft.publishedVersion}` : 'Published'
  const base = draft.baseVersion ? `Based on V${draft.baseVersion}` : 'No published base'
  return `${stateLabels[draft.state]} · ${base}`
}

export function StructuredPagination<T>({ label, page, data, busy, onPage }: {
  label: string; page: number; data?: StructuredPage<T>; busy: boolean; onPage(page: number): void
}) {
  if (page === 0 && (data?.totalPages ?? 0) <= 1) return null
  return <nav className="structured-pagination" aria-label={`${label} pagination`}>
    <span aria-live="polite">Page {page + 1}{data ? ` of ${Math.max(data.totalPages, page + 1)}` : ''}</span>
    <div className="structured-actions">
      <button type="button" className="structured-control link-button" aria-label={`Previous page of ${label}`} disabled={busy || page === 0} onClick={() => onPage(page - 1)}>Previous</button>
      <button type="button" className="structured-control link-button" aria-label={`Next page of ${label}`} disabled={busy || !data || page + 1 >= data.totalPages} onClick={() => onPage(page + 1)}>Next</button>
    </div>
  </nav>
}

export function StructuredTableLabel({ children }: { children: string }) {
  return <span className="structured-mobile-label" aria-hidden="true">{children}</span>
}

function draftAction(draft: StructuredDraft, review: boolean) {
  if (review || draft.state === 'SUBMITTED') return 'Review'
  return draft.staleBase || draft.state !== 'DRAFT' ? 'View' : 'Open'
}

function DraftTable({ label, resourceLabel, drafts, busy, review = false, onSelect, renderUserName }: {
  label: string; resourceLabel: string; drafts?: StructuredDraft[]; busy: boolean; review?: boolean; onSelect(draft: StructuredDraft): void
  renderUserName(id: string): ReactNode
}) {
  if (!drafts?.length) return null
  return <div className="structured-table-frame">
    <table className="structured-table" aria-label={label} role="table">
      <thead role="rowgroup"><tr role="row"><th role="columnheader" scope="col">{resourceLabel}</th><th role="columnheader" scope="col">Revision</th><th role="columnheader" scope="col">Status</th><th role="columnheader" scope="col">Action</th></tr></thead>
      <tbody role="rowgroup">{drafts.map(draft => <tr key={draft.id} role="row">
        <th role="rowheader" scope="row"><strong>{draft.resourceKey}</strong><small>Owner: {renderUserName(draft.owner)}</small></th>
        <td role="cell"><StructuredTableLabel>Revision</StructuredTableLabel>R{draft.revision}</td>
        <td role="cell"><StructuredTableLabel>Status</StructuredTableLabel>{draft.staleBase ? 'Outdated' : stateLabels[draft.state]}</td>
        <td role="cell"><button type="button" className="structured-control link-button" disabled={busy}
          aria-label={`${draftAction(draft, review)} ${draft.resourceKey} R${draft.revision}`}
          onClick={() => onSelect(draft)}>{draftAction(draft, review)}</button></td>
      </tr>)}</tbody>
    </table>
  </div>
}

interface Props<T> {
  api: StructuredApi<T>; title: string; resourceLabel: string; resourcePattern: string
  normalizeKey?(value: string): string
  initialResourceKey?: string; startWithNew?: boolean; openOnMount?: boolean; initialReviewDraftId?: string
  newContent(resourceKey: string): T; editor(props: EditorProps<T>): ReactNode; onClose(): void
  backLabel?: string
  renderUserName?(id: string): ReactNode
}
export function StructuredAuthoringWorkspace<T>(props: Props<T>) {
  return <Provider><DirectoryUserNames><Workspace {...props} /></DirectoryUserNames></Provider>
}

function Workspace<T>({ api, title, resourceLabel, resourcePattern, normalizeKey, initialResourceKey = '',
  startWithNew = false, openOnMount = false, initialReviewDraftId, newContent, editor, onClose, backLabel = 'Back to catalogue',
  renderUserName = id => <DirectoryUserName id={id} hideId /> }: Props<T>) {
  const cache = useQueryClient()
  const key = api.cacheKey()
  const access = useStructuredAuthoringAccess(api)
  const [minePage, setMinePage] = useState(0)
  const mine = useQuery({ queryKey: ['structured-mine', key, minePage], enabled: Boolean(access.data?.editor), queryFn: ({ signal }) => api.mine(minePage, signal) })
  const [candidatePage, setCandidatePage] = useState(0)
  const candidates = useQuery({ queryKey: ['structured-candidates', key, candidatePage], enabled: Boolean(access.data?.publisher), queryFn: ({ signal }) => api.candidates(candidatePage, signal) })
  // These are the explicitly selected form's initial server values and its local edits.
  // Background query invalidations never replace the user's working content.
  const [working, setWorking] = useState<StructuredSnapshot<T> | null>(null)
  const [content, setContent] = useState<T | null>(null)
  const [mode, setMode] = useState<'current' | 'review' | 'history'>('current')
  const [resourceKey, setResourceKey] = useState(initialResourceKey)
  const [reason, setReason] = useState('')
  const [message, setMessage] = useState('')
  const [error, setError] = useState('')
  const initialOpenStarted = useRef(false)
  const initialReview = useQuery({
    queryKey: ['structured-selected', key, initialReviewDraftId, 'current'],
    enabled: Boolean(initialReviewDraftId && access.data?.publisher),
    queryFn: ({ signal }) => api.get(initialReviewDraftId!, signal),
  })
  const observedDraftHead = useRef<{ id: string; revision: number; publishedVersion: number } | null>(null)
  const [historyPage, setHistoryPage] = useState(0)
  const [historyOpen, setHistoryOpen] = useState(false)
  const [confirmAction, setConfirmAction] = useState<'submit' | 'publish' | 'archive' | 'restart' | null>(null)
  const dialogRef = useRef<HTMLDialogElement>(null)
  const history = useQuery({ queryKey: ['structured-history', key, working?.draft.id, historyPage], enabled: historyOpen && Boolean(working), queryFn: ({ signal }) => api.history(working!.draft.id, historyPage, signal) })
  const historical = mode !== 'current'
  const ownedStatus = mine.data?.items.find(draft => draft.id === working?.draft.id)
  const candidateStatus = candidates.data?.items.find(draft => draft.id === working?.draft.id)
  const observedHead = observedDraftHead.current?.id === working?.draft.id ? observedDraftHead.current : null
  const latestPublishedVersion = Math.max(working?.latestPublishedVersion ?? 0, ownedStatus?.latestPublishedVersion ?? 0,
    candidateStatus?.latestPublishedVersion ?? 0, observedHead?.publishedVersion ?? 0)
  const latestDraftRevision = Math.max(working?.draft.revision ?? 0, ownedStatus?.revision ?? 0,
    candidateStatus?.revision ?? 0, observedHead?.revision ?? 0)
  const draftChanged = Boolean(working && !historical && latestDraftRevision > working.draft.revision)
  const dirty = Boolean(working && content && JSON.stringify(content) !== JSON.stringify(working.content))
  const stale = Boolean(working && (working.staleBase || working.draft.staleBase
    || (['DRAFT', 'SUBMITTED'].includes(working.draft.state) && latestPublishedVersion > working.draft.baseVersion)))
  const editable = Boolean(working && !historical && !stale && !draftChanged && access.data?.editor
    && working.draft.owner === access.data.actor && working.draft.state === 'DRAFT')
  const apply = useCallback((snapshot: StructuredSnapshot<T>, nextMode: typeof mode = 'current') => {
    setWorking(snapshot)
    setContent(snapshot.content)
    setMode(nextMode)
    setResourceKey(snapshot.draft.resourceKey)
    setReason('')
    setError('')
  }, [])
  const mutation = useMutation({ mutationFn: async (run: () => Promise<void>) => run(), onError: reason => setError(reason instanceof Error ? reason.message : 'Authoring request failed. Your edits are preserved.') })
  const opening = useMutation({
    mutationFn: (requestedKey: string) => api.open(requestedKey),
    onSuccess: async snapshot => { apply(snapshot); await refreshLists() },
    onError: reason => setError(reason instanceof Error ? reason.message : 'Could not open your personal draft.'),
  })
  const openInitialDraft = opening.mutate
  const busy = mutation.isPending || opening.isPending || initialReview.isLoading
  const owner = Boolean(working && access.data?.editor && working.draft.owner === access.data.actor)
  const publishable = Boolean(working && mode === 'review' && access.data?.publisher && working.canPublish && !stale
    && working.draft.state === 'SUBMITTED' && working.draft.owner !== access.data.actor && !working.contributors.includes(access.data.actor))

  useEffect(() => {
    if (!initialReview.data || initialOpenStarted.current) return
    initialOpenStarted.current = true
    apply(initialReview.data, 'review')
    setHistoryPage(0)
  }, [initialReview.data, apply])
  useEffect(() => {
    // Remember observed concurrency evidence even when its catalogue row leaves
    // the current page. This never replaces the user's working content.
    if (working) observedDraftHead.current = { id: working.draft.id, revision: latestDraftRevision,
      publishedVersion: latestPublishedVersion }
  }, [working, latestDraftRevision, latestPublishedVersion])

  async function refreshLists() {
    await Promise.all([cache.invalidateQueries({ queryKey: ['structured-mine', key] }), cache.invalidateQueries({ queryKey: ['structured-candidates', key] }), cache.invalidateQueries({ queryKey: ['structured-history', key] })])
  }
  function run(action: () => Promise<void>) { setError(''); setMessage(''); mutation.mutate(action) }
  function canLeave() { return !dirty || window.confirm('Leave without saving your latest changes? Earlier saved revisions remain in history.') }
  function select(id: string, revision?: number, nextMode: typeof mode = 'current') {
    if (!canLeave()) return
    run(async () => {
      const snapshot = await cache.fetchQuery({ queryKey: ['structured-selected', key, id, revision ?? 'current'], staleTime: 0,
        queryFn: ({ signal }) => revision === undefined ? api.get(id, signal) : api.revision(id, revision, signal) })
      apply(snapshot, nextMode); setHistoryPage(0)
    })
  }
  useEffect(() => {
    if (!dirty) return
    const warn = (event: BeforeUnloadEvent) => { event.preventDefault(); event.returnValue = '' }
    window.addEventListener('beforeunload', warn)
    return () => window.removeEventListener('beforeunload', warn)
  }, [dirty])
  useEffect(() => {
    const dialog = dialogRef.current
    if (confirmAction && dialog && !dialog.open) dialog.showModal()
    else if (!confirmAction && dialog?.open) dialog.close()
  }, [confirmAction])
  useEffect(() => {
    // Edit is an explicit entry action. The server creates or resumes only this owner's
    // draft; the guard prevents effect replay from issuing duplicate commands.
    if (initialReviewDraftId || !openOnMount || startWithNew || !initialResourceKey || !access.data?.editor || initialOpenStarted.current) return
    initialOpenStarted.current = true
    openInitialDraft(initialResourceKey)
  }, [initialReviewDraftId, openOnMount, startWithNew, initialResourceKey, access.data?.editor, openInitialDraft])

  function save() {
    if (!working || !content || !editable) return
    run(async () => { apply(await api.save(working.draft.id, working.draft.revision, content)); setMessage('Personal draft saved. Published configuration is unchanged.'); await refreshLists() })
  }
  function validate() {
    if (!working || dirty) return
    run(async () => { const result = await api.validate(working.draft.id, working.draft.revision); if (result.valid) setMessage('Saved revision is valid.'); else setError(result.errors.join('\n') || 'Saved revision is invalid.') })
  }
  function confirm() {
    const action = confirmAction
    if (!working || !action || (action !== 'restart' && !reason.trim())) return
    setConfirmAction(null)
    run(async () => {
      const snapshot = action === 'restart' ? await api.restart(working.draft.id, working.draft.revision, latestPublishedVersion)
        : action === 'publish' ? await api.publish(working, reason.trim())
          : await api.action(working.draft.id, action, working.draft.revision, reason.trim())
      apply(snapshot); setMessage(action === 'publish' ? `Published V${snapshot.draft.publishedVersion}.` : action === 'submit' ? 'Submitted saved revision for independent publication.' : action === 'restart' ? 'Draft restarted from the latest published configuration. Earlier revisions remain in history.' : 'Draft archived. Saved history is retained.')
      await refreshLists()
    })
  }

  return <section className="structured-authoring" aria-label={`${title} authoring`}>
    <header className="structured-heading">
      <div>
        <div className="eyebrow">Administration</div>
        <h1>{title} authoring</h1>
        <p>Editors save and submit drafts. An independent publisher reviews and publishes the submitted revision.</p>
      </div>
      <button type="button" className="structured-control link-button" onClick={() => { if (canLeave()) onClose() }} disabled={busy}>{backLabel}</button>
    </header>
    {access.isPending && <p role="status">Checking authoring permissions…</p>}
    {access.error && <p role="alert" className="structured-error">{access.error.message}</p>}
    {message && <p role="status" className="structured-success">{message}</p>}
    {error && <p role="alert" className="structured-error">{error}</p>}
    {opening.isPending && <p role="status">Opening your personal draft…</p>}
    {initialReview.isLoading && <p role="status">Loading submitted draft…</p>}
    {initialReview.error && !working && <p role="alert" className="structured-error">{initialReview.error.message} <button type="button" onClick={() => void initialReview.refetch()}>Retry</button></p>}
    {opening.isError && !working && <button type="button" className="structured-control link-button" disabled={busy}
      onClick={() => { setError(''); openInitialDraft(initialResourceKey) }}>Retry opening personal draft</button>}
    {access.data && <>
      <div className="structured-catalogues">
        {access.data.editor && <section className="card structured-panel"><h2>My drafts</h2>
          {startWithNew && !working && <><form className="structured-open" onSubmit={event => {
            event.preventDefault()
            const requestedKey = resourceKey.trim()
            if (!requestedKey || !canLeave()) return
            run(async () => {
              apply(await api.open(requestedKey, newContent(requestedKey)))
              await refreshLists()
            })
          }}>
            <label>{resourceLabel}<input value={resourceKey} onChange={event => setResourceKey(normalizeKey?.(event.target.value) ?? event.target.value)} required pattern={resourcePattern} maxLength={100} disabled={busy} /></label>
            <button type="submit" className="structured-control primary-button" disabled={busy}>Create personal draft</button>
          </form>
          <p className="structured-help">Enter a new {resourceLabel.toLowerCase()} to create a draft. Use Edit in the catalogue to start from the latest published version.</p></>}
          {mine.isPending && <p role="status">Loading personal drafts…</p>}
          {mine.error && <p role="alert">{mine.error.message}</p>}
          <DraftTable label="My drafts" resourceLabel={resourceLabel} drafts={mine.data?.items} busy={busy} renderUserName={renderUserName} onSelect={draft => select(draft.id)} />
          {mine.data?.items.length === 0 && <p className="structured-empty">{minePage ? 'No drafts on this page.' : 'No personal drafts.'}</p>}
          <StructuredPagination label="my drafts" page={minePage} data={mine.data} busy={busy} onPage={setMinePage} />
        </section>}
        {access.data.publisher && <section className="card structured-panel"><h2>Drafts for publication</h2><p className="structured-help">Only submitted revisions are available for review.</p>
          {candidates.isPending && <p role="status">Loading submitted drafts…</p>}
          {candidates.error && <p role="alert">{candidates.error.message}</p>}
          <DraftTable label="Drafts for publication" resourceLabel={resourceLabel} drafts={candidates.data?.items} busy={busy} review renderUserName={renderUserName} onSelect={draft => select(draft.id, draft.revision, 'review')} />
          {candidates.data?.items.length === 0 && <p className="structured-empty">{candidatePage ? 'No drafts on this page.' : 'No submitted drafts.'}</p>}
          <StructuredPagination label="submitted drafts" page={candidatePage} data={candidates.data} busy={busy} onPage={setCandidatePage} />
        </section>}
      </div>
      {(access.data.editor || access.data.publisher) && <button type="button" className="structured-control link-button" disabled={busy} onClick={() => { void refreshLists() }}>Refresh drafts</button>}
      {!access.data.editor && !access.data.publisher && <p>Editor or Publisher access is required for authoring.</p>}
      {working && content && <section className="structured-selection">
        <div className="structured-heading">
          <div>
            <h2>{working.draft.resourceKey} · R{working.draft.revision}</h2>
            <p>{historical ? 'Saved revision · Read-only' : editable ? 'Your personal draft' : 'Read-only'} · {revisionStatus(working.draft)}</p>
          </div>
          <button type="button" className="structured-control link-button" aria-expanded={historyOpen} disabled={busy} onClick={() => setHistoryOpen(open => !open)}>{historyOpen ? 'Hide draft history' : 'Draft history'}</button>
        </div>
        {working.draft.note && <p>Change reason: {working.draft.note}</p>}
        {draftChanged && <p role="alert" className="structured-warning">A newer draft revision exists. Copy any unsaved changes before reopening the latest revision.</p>}
        {stale && <p role="alert" className="structured-warning">A newer configuration has been published. Start from the latest published version before submitting or publishing. Your saved work is retained in history.</p>}
        {working.draft.state === 'SUBMITTED' && <p role="status">This submitted revision is read-only and ready for review.</p>}
        <fieldset className="structured-editor-lock" disabled={busy}>{editor({ content, onChange: setContent, readOnly: !editable })}</fieldset>
        <div className="structured-actions">
          {editable && <><button type="button" className={dirty ? 'structured-control primary-button' : 'structured-control link-button'} disabled={busy || !dirty || draftChanged} onClick={save}>Save draft</button><button type="button" className="structured-control link-button" disabled={busy || dirty || draftChanged} onClick={validate}>Validate saved revision</button><button type="button" className={dirty ? 'structured-control link-button' : 'structured-control primary-button'} disabled={busy || dirty || stale || draftChanged} onClick={() => { setReason(''); setConfirmAction('submit') }}>Submit for publication</button></>}
          {publishable && <button type="button" className="structured-control primary-button" disabled={busy} onClick={() => { setReason(''); setConfirmAction('publish') }}>Publish selected revision</button>}
          {access.data.publisher && working.draft.state === 'SUBMITTED' && (working.draft.owner === access.data.actor || working.contributors.includes(access.data.actor)) && <p>An independent Publisher must publish this revision. Owners and contributors cannot publish their own work.</p>}
          {owner && !historical && ['DRAFT', 'SUBMITTED'].includes(working.draft.state) && <><button type="button" className="structured-control link-button" disabled={busy || dirty || draftChanged} onClick={() => { setReason(''); setConfirmAction('archive') }}>Archive draft</button>{stale && <button type="button" className="structured-control link-button" disabled={busy || latestPublishedVersion < 1 || draftChanged} onClick={() => setConfirmAction('restart')}>Start from latest published version</button>}</>}
          {historical && owner && <button type="button" className="structured-control link-button" disabled={busy} onClick={() => select(working.draft.id)}>Return to current draft</button>}
        </div>
        {dirty && <p role="status">Unsaved changes. Save before validating or submitting.</p>}
        {historyOpen && <section className="card structured-panel structured-history">
          <h3>Draft history</h3>
          {history.isPending && <p role="status">Loading saved revisions…</p>}
          {history.error && <p role="alert">{history.error.message}</p>}
          {history.data?.items.length === 0 && <p className="structured-empty">No saved revisions on this page.</p>}
          {Boolean(history.data?.items.length) && <div className="structured-table-frame">
            <table className="structured-table" aria-label="Draft history" role="table">
              <thead role="rowgroup"><tr role="row"><th role="columnheader" scope="col">Revision</th><th role="columnheader" scope="col">Event</th><th role="columnheader" scope="col">Actor</th><th role="columnheader" scope="col">Action</th></tr></thead>
              <tbody role="rowgroup">{history.data?.items.map(revision => <tr key={revision.revision} role="row">
                <th role="rowheader" scope="row">R{revision.revision}</th>
                <td role="cell"><StructuredTableLabel>Event</StructuredTableLabel>{revision.action.charAt(0) + revision.action.slice(1).toLowerCase().replaceAll('_', ' ')}</td>
                <td role="cell"><StructuredTableLabel>Actor</StructuredTableLabel>{renderUserName(revision.actor)}</td>
                <td role="cell"><button type="button" className="structured-control link-button" disabled={busy} aria-label={`View revision R${revision.revision}`} onClick={() => select(working.draft.id, revision.revision, 'history')}>View revision</button></td>
              </tr>)}</tbody>
            </table>
          </div>}
          <StructuredPagination label="draft history" page={historyPage} data={history.data} busy={busy} onPage={setHistoryPage} />
        </section>}
      </section>}
    </>}
    <dialog ref={dialogRef} className="structured-confirm" aria-labelledby="structured-confirm-title" onCancel={() => setConfirmAction(null)}>
      <form onSubmit={event => { event.preventDefault(); confirm() }}><h2 id="structured-confirm-title">{confirmAction === 'restart' ? 'Start from latest published version?' : confirmAction === 'publish' ? 'Publish selected revision?' : confirmAction === 'archive' ? 'Archive personal draft?' : 'Submit saved revision?'}</h2>
        <p>{confirmAction === 'restart' ? 'This replaces your current content with the latest published configuration. Unsaved changes will be lost. Earlier saved revisions remain read-only in history; reapply wanted changes manually.' : confirmAction === 'publish' ? 'Publish only the exact saved revision shown in the preview. It becomes available to new operations.' : confirmAction === 'archive' ? 'The draft leaves active authoring. Its saved history is retained.' : 'The saved revision becomes read-only and available to independent Publishers.'}</p>
        {confirmAction !== 'restart' && <label>Change reason<textarea required maxLength={500} value={reason} onChange={event => setReason(event.target.value)} /></label>}
        <div className="structured-actions"><button type="button" className="structured-control link-button" onClick={() => setConfirmAction(null)}>Cancel</button><button type="submit" className="structured-control primary-button" disabled={busy || confirmAction !== 'restart' && !reason.trim()}>Confirm {confirmAction === 'restart' ? 'restart' : confirmAction}</button></div>
      </form>
    </dialog>
  </section>
}

