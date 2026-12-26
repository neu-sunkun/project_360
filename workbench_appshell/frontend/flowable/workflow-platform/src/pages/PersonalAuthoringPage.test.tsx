import { cleanup, fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import { Link, MemoryRouter, Route, Routes } from 'react-router-dom'
import { afterAll, afterEach, beforeAll, beforeEach, expect, it, vi } from 'vitest'
import { configureWorkflowPlatformRuntime, workflowPlatformRuntime } from '../../../../flowable-shared-components/src/platform/runtime'
import type { AuthoringKind, PersonalSnapshot } from '../../../../flowable-shared-components/src/api/authoringTypes'
import { PersonalAuthoringPage } from './PersonalAuthoringPage'
import { WorkflowNavigation } from '../components/WorkflowBackLink'

const live = vi.hoisted(() => ({ changed: () => {}, scope: '', normalizeImport: false }))
vi.mock('../../../../flowable-shared-components/src/platform/live', () => ({ followModuleChanges: async (_module: string, scope: string, _signal: AbortSignal, changed: () => void) => { live.changed = changed;live.scope = scope } }))
vi.mock('../../../../flowable-shared-components/src/components/BpmnEditor', async () => {
  const React = await import('react')
  return { BpmnEditor: React.forwardRef(function Editor({ xml, onContentChange }: { xml: string; onContentChange?(xml: string | null): void }, ref) {
    const [text, setText] = React.useState(live.normalizeImport ? xml.replace('<published />', '<published normalized="true" />') : xml)
    React.useEffect(() => onContentChange?.(text), [text, onContentChange])
    React.useImperativeHandle(ref, () => ({ saveXml: async () => text }), [text])
    return <textarea aria-label="Live BPMN canvas" value={text} onChange={event => setText(event.target.value)} />
  }) }
})
vi.mock('../../../../flowable-shared-components/src/components/DmnEditor', async () => {
  const React = await import('react')
  return { DmnEditor: React.forwardRef(function Editor({ xml, onContentChange }: { xml: string; onContentChange?(xml: string | null): void }, ref) {
    const [text, setText] = React.useState(live.normalizeImport ? xml.replace('<published />', '<published normalized="true" />') : xml)
    React.useEffect(() => onContentChange?.(text), [text, onContentChange])
    React.useImperativeHandle(ref, () => ({ saveXml: async () => text }), [text])
    return <textarea aria-label="Live DMN canvas" value={text} onChange={event => setText(event.target.value)} />
  }) }
})
vi.mock('../../../../flowable-shared-components/src/components/BpmnReadOnlyViewer', () => ({ BpmnReadOnlyViewer: ({ xml }: { xml: string }) => <div aria-label="Read-only BPMN">{xml}</div> }))
vi.mock('../../../../flowable-shared-components/src/components/DmnReadOnlyViewer', () => ({ DmnReadOnlyViewer: ({ xml }: { xml: string }) => <div aria-label="Read-only DMN">{xml}</div> }))

const gateway = '/api/services/workflow-platform/api/v1'
const casesGateway = '/api/services/workflow-platform-cases/api/v1'
let snapshot: PersonalSnapshot
let publisherOnly = false
let currentActor = 'alice'
let failSave = false
let failRestart = false
let latestPublished = 1
let previousSnapshot: PersonalSnapshot | null = null
let kind: AuthoringKind = 'WORKFLOW'
let requests: Array<{ path: string; method: string; body: Record<string, unknown> }>

// jsdom does not implement the browser's native modal dialog methods.
beforeAll(() => {
  Object.defineProperty(HTMLDialogElement.prototype, 'showModal', { configurable: true, writable: true, value() { this.open = true } })
  Object.defineProperty(HTMLDialogElement.prototype, 'close', { configurable: true, writable: true, value() { this.open = false } })
})
afterAll(() => {
  Reflect.deleteProperty(HTMLDialogElement.prototype, 'showModal')
  Reflect.deleteProperty(HTMLDialogElement.prototype, 'close')
})

beforeEach(() => {
  requests = [];publisherOnly = false;currentActor = 'alice';failSave = false;failRestart = false;latestPublished = 1;previousSnapshot = null;kind = 'WORKFLOW';live.normalizeImport = false
  snapshot = { draft: { id: 'draft-one', kind, definitionId: 'one', owner: 'alice', baseVersion: 1, content: '<saved />', revision: 1, state: 'DRAFT', note: '', publishedVersion: null, createdAt: '2026-11-02T01:00:00Z', updatedAt: '2026-11-02T01:00:00Z' }, reviewRevision: 1, updates: [], staleBase: false, contentSha256: 'a'.repeat(64), authors: ['alice'] }
  configureWorkflowPlatformRuntime({ workflowApiBasePath: gateway, caseApiBasePath: casesGateway, roles: ['superadmin'], fetcher: async (url, init) => {
    const method = init?.method ?? 'GET'
    const body = JSON.parse(String(init?.body ?? '{}'))
    requests.push({ path: url, method, body })
    if (!url.startsWith(gateway) && !url.startsWith(casesGateway) && !url.startsWith('/notifications/workflow-watches/')) throw new Error('Frontend bypassed the gateway')
    let data: unknown = []
    if (url.includes('/authoring/access?kind=')) data = { id: currentActor, editor: !publisherOnly, publisher: true, kind }
    else if (url.includes('/owned?')) data = { items: [{ definitionId: 'one', draftId: 'draft-one', revision: snapshot.draft!.revision, state: snapshot.draft!.state }], size: 100, totalElements: 1 }
    else if (url.includes('/workflow-watches/')) data = { watching: true }
    else if (url.endsWith('/workflow-definitions/one') || url.endsWith('/decision-definitions/one')) data = { definition: { id: 'one', key: 'test', name: 'Example', workflowType: 'MAIN', latestPublishedVersion: latestPublished } }
    else if (/\/versions\/1$/.test(url)) data = { bpmnXml: '<published />', dmnXml: '<published />' }
    else if (/\/versions\/2$/.test(url)) data = { bpmnXml: '<latest-published />', dmnXml: '<latest-published />' }
    else if (url.endsWith('/test-runs')) data = { processInstanceId: 'review-process' }
    else if (url.endsWith('/mine/validate')) data = { valid: true, issues: [] }
    else if (url.endsWith('/mine/open') || url.endsWith('/mine') && method === 'GET') data = snapshot
    else if (url.endsWith('/mine') && method === 'PUT') {
      if (failSave) return new Response(JSON.stringify({ code: 'PERSONAL_DRAFT_CHANGED', message: 'Another session saved this draft' }), { status: 409 })
      snapshot = { ...snapshot, draft: { ...snapshot.draft!, content: String(body.content), revision: snapshot.draft!.revision + 1 } };data = snapshot
    } else if (url.endsWith('/mine/restart-latest')) {
      if (failRestart) return new Response(JSON.stringify({ code: 'PERSONAL_DRAFT_CHANGED', message: 'Published version changed again. Your draft is preserved' }), { status: 409 })
      previousSnapshot = snapshot
      snapshot = { ...snapshot, latestPublishedVersion: latestPublished, staleBase: false, updates: [], draft: { ...snapshot.draft!, content: '<latest-published />', baseVersion: latestPublished, state: 'DRAFT', revision: snapshot.draft!.revision + 1 } };data = snapshot
    } else if (url.endsWith('/mine/submit')) {
      snapshot = { ...snapshot, draft: { ...snapshot.draft!, state: 'SUBMITTED', revision: snapshot.draft!.revision + 1 } };data = snapshot
    } else if (url.endsWith('/mine/review')) {
      snapshot = { ...snapshot, draft: { ...snapshot.draft!, content: String(body.content), revision: snapshot.draft!.revision + 1 }, updates: [] };data = snapshot
    } else if (url.includes('/drafts?page=')) data = { items: [{ id: snapshot.draft!.id, owner: snapshot.draft!.owner, revision: snapshot.draft!.revision, baseVersion: 1, staleBase: snapshot.staleBase, state: 'SUBMITTED', note: snapshot.draft!.note, updatedAt: snapshot.draft!.updatedAt }], totalElements: 1, size: 25 }
    else if (url.endsWith('/preview')) data = previousSnapshot && url.includes(`/revisions/${previousSnapshot.draft!.revision}/`) ? previousSnapshot : snapshot
    else if (url.endsWith('/publish')) data = { version: 2 }
    else if (url.includes('/history?')) data = { items: previousSnapshot ? [{ revision: previousSnapshot.draft!.revision, action: 'SAVED', actor: 'alice', occurredAt: previousSnapshot.draft!.updatedAt, note: 'Previous saved changes' }] : [], totalElements: previousSnapshot ? 1 : 0, size: 25 }
    else if (url.endsWith('/export')) data = { filename: 'test.xml', content: snapshot.draft!.content, contentSha256: snapshot.contentSha256 }
    return new Response(JSON.stringify(data), { status: 200, headers: { 'Content-Type': 'application/json' } })
  } })
  vi.spyOn(window, 'confirm').mockReturnValue(true)
  vi.spyOn(HTMLDialogElement.prototype, 'showModal').mockImplementation(function (this: HTMLDialogElement) { this.open = true })
  vi.spyOn(HTMLDialogElement.prototype, 'close').mockImplementation(function (this: HTMLDialogElement) { this.open = false })
})
afterEach(() => { cleanup();vi.restoreAllMocks();configureWorkflowPlatformRuntime({}) })
function open(search = '') {
  const path = kind === 'WORKFLOW' ? '/workflow/workflows/one/edit' : '/workflow/decisions/one/edit'
  render(<MemoryRouter initialEntries={[path + search]}><Routes><Route path="/workflow/:collection/:id/edit" element={<PersonalAuthoringPage kind={kind} />} /><Route path="/workflow/processes/:id" element={<p>Test execution opened</p>} /></Routes></MemoryRouter>)
}

it('opens the publication tab directly for an editor-publisher without opening a personal draft', async () => {
  open('?tab=publish')
  expect(await screen.findByRole('region', { name: 'Drafts for publication' })).toBeInTheDocument()
  expect(await screen.findByRole('button', { name: 'Review draft' })).toBeInTheDocument()
  expect(requests.some(({ path }) => path.endsWith('/mine/open'))).toBe(false)
  fireEvent.click(screen.getByRole('button', { name: 'My draft' }))
  await waitFor(() => expect(requests.some(({ path }) => path.endsWith('/mine/open'))).toBe(true))
})

it('follows publication query changes on the same edit route without reopening the personal draft', async () => {
  const path = '/workflow/workflows/one/edit'
  render(<MemoryRouter initialEntries={[path]}>
    <Link to={`${path}?tab=publish`}>Review from URL</Link>
    <Link to={path}>Edit from URL</Link>
    <Routes><Route path="/workflow/workflows/:id/edit" element={<PersonalAuthoringPage kind="WORKFLOW" />} /></Routes>
  </MemoryRouter>)
  await screen.findByRole('textbox', { name: 'Live BPMN canvas' })
  fireEvent.click(screen.getByRole('link', { name: 'Review from URL' }))
  expect(await screen.findByRole('region', { name: 'Drafts for publication' })).toBeInTheDocument()
  fireEvent.click(screen.getByRole('link', { name: 'Edit from URL' }))
  expect(await screen.findByRole('textbox', { name: 'Live BPMN canvas' })).toBeInTheDocument()
  expect(requests.filter(({ path }) => path.endsWith('/mine/open'))).toHaveLength(1)
})

function confirmReason(action: string, label: string, reason: string) {
  fireEvent.click(screen.getByRole('button', { name: action }))
  const dialog = screen.getByRole('dialog')
  fireEvent.change(within(dialog).getByRole('textbox', { name: label }), { target: { value: reason } })
  fireEvent.click(within(dialog).getByRole('button', { name: action }))
}

it('does not reuse an old workflow access response for decision authoring', async () => {
  kind = 'DECISION';snapshot.draft!.kind = kind
  const runtime = workflowPlatformRuntime()
  configureWorkflowPlatformRuntime({ ...runtime, fetcher: (url, init) => url.includes('/authoring/access?kind=DECISION')
    ? Promise.resolve(new Response(JSON.stringify({ id: 'alice', editor: true, publisher: true }), { headers: { 'Content-Type': 'application/json' } }))
    : runtime.fetcher(url, init) })
  open()
  await screen.findByText('Decision authoring permissions are unavailable. Contact your administrator.', {}, { timeout: 5000 })
  expect(requests.some(request => request.path.includes('/mine/open'))).toBe(false)
  expect(screen.queryByRole('textbox', { name: 'Live DMN canvas' })).not.toBeInTheDocument()
})

it.each(['WORKFLOW', 'DECISION'] as const)('returns the personal %s editor to the published page it came from', async value => {
  kind = value
  snapshot.draft!.kind = value
  const collection = value === 'WORKFLOW' ? 'workflows' : 'decisions'
  const root = `/workflow/${collection}/one`
  const source = `${root}/versions/1?from=${collection}`
  render(<MemoryRouter initialEntries={[source]}><WorkflowNavigation><Routes>
    <Route path="/workflow/:collection/:id/versions/:version" element={<Link to={`${root}/edit`}>Open personal editor</Link>} />
    <Route path="/workflow/:collection/:id/edit" element={<PersonalAuthoringPage kind={value} />} />
  </Routes></WorkflowNavigation></MemoryRouter>)
  fireEvent.click(screen.getByRole('link', { name: 'Open personal editor' }))
  await screen.findByRole('textbox', { name: value === 'WORKFLOW' ? 'Live BPMN canvas' : 'Live DMN canvas' })
  const backName = value === 'WORKFLOW' ? '← Workflow version' : '← Decision version'
  expect(screen.getByRole('link', { name: backName })).toHaveAttribute('href', source)
  fireEvent.click(screen.getByRole('link', { name: backName }))
  expect(screen.getByRole('link', { name: 'Open personal editor' })).toBeInTheDocument()
})

it.each([true, false])('preserves live edits and can close the dependency confirmation after apply=%s', async apply => {
  open();const canvas = await screen.findByRole('textbox', { name: 'Live BPMN canvas' })
  expect(live.scope).toBe('kind=authoring')
  fireEvent.change(canvas, { target: { value: '<my-unsaved-mappings />' } })
  snapshot = { ...snapshot, reviewRevision: 2, updates: [{ elementId: 'call', kind: 'REUSABLE', dependencyId: 'child', name: 'Reusable approval', previousVersion: 1, targetVersion: 2 }] }
  live.changed()
  await screen.findByText('Needs review — dependency updates')
  const notice = screen.getByRole('region', { name: 'Pending dependency updates' })
  const toolbar = screen.getByRole('toolbar', { name: 'Draft actions' })
  expect(notice.compareDocumentPosition(toolbar) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy()
  expect(canvas).toHaveValue('<my-unsaved-mappings />')
  fireEvent.click(screen.getByRole('button', { name: apply ? 'Apply updates and save draft' : 'Keep selected versions and save draft' }))
  await waitFor(() => expect(requests.some(r => r.path.endsWith('/mine/review') && r.body.content === '<my-unsaved-mappings />' && r.body.reviewRevision === 2)).toBe(true))
  expect(requests.some(r => r.path === '/notifications/workflow-watches/one' && r.method === 'PUT')).toBe(true)
  const confirmation = `${apply ? 'Updates applied' : 'Selected versions retained'} and saved to draft R2. You can continue editing or submit for publication later.`
  await screen.findByText(confirmation)
  await screen.findByText('All changes saved · Draft R2')
  expect(screen.getByRole('button', { name: 'Save draft' })).toBeDisabled()
  const requestsBeforeClose = requests.length
  const closeMessage = screen.getByRole('button', { name: 'Close message' })
  expect(closeMessage).toHaveTextContent('×')
  fireEvent.click(closeMessage)
  expect(screen.queryByText(confirmation)).not.toBeInTheDocument()
  expect(screen.getByRole('textbox', { name: 'Live BPMN canvas' })).toHaveValue('<my-unsaved-mappings />')
  expect(requests).toHaveLength(requestsBeforeClose)
})

it('shows publisher-only read-only previews and publishes the exact selected hash and revision through gateway', async () => {
  publisherOnly = true;currentActor = 'independent-publisher'
  snapshot.draft!.state = 'SUBMITTED'
  snapshot.draft!.note = 'Updated approval thresholds.\nKept contract routing.'
  open()
  await screen.findByRole('columnheader', { name: 'Change reason' })
  expect(await screen.findByRole('cell', { name: /Updated approval thresholds/ })).toHaveTextContent('Kept contract routing.')
  fireEvent.click(await screen.findByRole('button', { name: 'Review draft' }))
  expect(await screen.findByLabelText('Read-only BPMN')).toHaveTextContent('<saved />')
  expect(screen.queryByRole('textbox', { name: 'Live BPMN canvas' })).not.toBeInTheDocument()
  expect(requests.some(r => r.path.endsWith('/mine/open'))).toBe(false)
  confirmReason('Publish selected revision', 'Publication reason', 'Independent review completed')
  await waitFor(() => expect(requests.find(r => r.path.endsWith('/publish'))?.body).toEqual({ revision: 1, contentSha256: 'a'.repeat(64), baseVersion: 1, note: 'Independent review completed' }))
})

it('disables self-publication even for a user who has both roles', async () => {
  snapshot.draft!.state = 'SUBMITTED'
  open();fireEvent.click(await screen.findByRole('button', { name: /Drafts for publication/ }))
  fireEvent.click(await screen.findByRole('button', { name: 'Review draft' }))
  expect(await screen.findByRole('button', { name: 'Publish selected revision' })).toBeDisabled()
  expect(screen.getByRole('status')).toHaveTextContent('Another publisher must publish this draft')
})

it('does not submit or replace the canvas after a stale-save failure', async () => {
  failSave = true;open()
  const canvas = await screen.findByRole('textbox', { name: 'Live BPMN canvas' })
  fireEvent.change(canvas, { target: { value: '<unsaved />' } })
  confirmReason('Submit for publication', 'Change reason', 'Ready')
  await screen.findByText('Another session saved this draft')
  expect(within(screen.getByRole('dialog')).getByRole('textbox', { name: 'Change reason' })).toHaveValue('Ready')
  expect(canvas).toHaveValue('<unsaved />')
  expect(requests.some(r => r.path.endsWith('/mine/submit'))).toBe(false)
})

it('uses the same personal-draft submission and read-only lifecycle for DMN decisions', async () => {
  kind = 'DECISION';snapshot.draft!.kind = kind
  open();await screen.findByRole('textbox', { name: 'Live DMN canvas' })
  confirmReason('Submit for publication', 'Change reason', 'Decision ready for review')
  expect(await screen.findByLabelText('Read-only DMN')).toHaveTextContent('<saved />')
  expect(screen.queryByRole('textbox', { name: 'Live DMN canvas' })).not.toBeInTheDocument()
  expect(requests.some(r => r.path === `${gateway}/authoring/DECISION/one/mine/submit`)).toBe(true)
})

it('keeps Fit beside draft actions and saves without prompting for a reason', async () => {
  open();const canvas = await screen.findByRole('textbox', { name: 'Live BPMN canvas' })
  fireEvent.change(canvas, { target: { value: '<edited />' } })
  const toolbar = screen.getByRole('toolbar', { name: 'Draft actions' })
  expect(within(toolbar).getByRole('button', { name: 'Fit' })).toBeInTheDocument()
  expect(screen.queryByRole('textbox', { name: 'Change reason' })).not.toBeInTheDocument()
  fireEvent.click(within(toolbar).getByRole('button', { name: 'Save draft' }))
  await screen.findByText('Draft saved')
  expect(requests.some(r => r.path.endsWith('/mine') && r.method === 'PUT')).toBe(true)
})

it.each(['WORKFLOW', 'DECISION'] as const)('disables unchanged %s actions, detects edits and undo, and allows submission after saving', async value => {
  kind = value;snapshot.draft!.kind = value;snapshot.draft!.content = '<published />'
  open()
  const canvas = await screen.findByRole('textbox', { name: value === 'WORKFLOW' ? 'Live BPMN canvas' : 'Live DMN canvas' })
  const save = screen.getByRole('button', { name: 'Save draft' })
  const submit = screen.getByRole('button', { name: 'Submit for publication' })
  expect(save).toBeDisabled();expect(submit).toBeDisabled()
  expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
  expect(save).toBeDisabled();expect(submit).toBeDisabled()
  fireEvent.click(save);fireEvent.click(submit)
  expect(requests.some(r => r.method === 'PUT' && r.path.endsWith('/mine'))).toBe(false)
  expect(requests.some(r => r.path.endsWith('/mine/submit'))).toBe(false)
  fireEvent.change(canvas, { target: { value: '<edited />' } })
  await waitFor(() => { expect(save).toBeEnabled();expect(submit).toBeEnabled() })
  // Undoing back to the starting content removes both kinds of change.
  fireEvent.change(canvas, { target: { value: '<published />' } })
  expect(save).toBeDisabled();expect(submit).toBeDisabled()
  fireEvent.change(canvas, { target: { value: '<edited />' } })
  fireEvent.click(save)
  await screen.findByText('Draft saved')
  await waitFor(() => { expect(save).toBeDisabled();expect(submit).toBeEnabled() })
  expect(canvas).toHaveValue('<edited />')
  confirmReason('Submit for publication', 'Change reason', 'Ready for review')
  await screen.findByText('Submitted for an independent publisher. This revision is now read-only.')
  expect(requests.filter(r => r.method === 'PUT' && r.path.endsWith('/mine'))).toHaveLength(1)
  expect(requests.find(r => r.path.endsWith('/mine/submit'))?.body.revision).toBe(2)
})

it('allows submission of an already saved change when the editor is reopened', async () => {
  open();await screen.findByRole('textbox', { name: 'Live BPMN canvas' })
  await waitFor(() => expect(screen.getByRole('button', { name: 'Submit for publication' })).toBeEnabled())
  expect(screen.getByRole('button', { name: 'Save draft' })).toBeDisabled()
})

it('validates an unchanged saved draft without creating a duplicate revision', async () => {
  open();await screen.findByRole('textbox', { name: 'Live BPMN canvas' })
  fireEvent.click(screen.getByRole('button', { name: 'Validate' }))
  await screen.findByText('Validation passed')
  expect(requests.some(r => r.method === 'PUT' && r.path.endsWith('/mine'))).toBe(false)
})

it('retains the canvas when another session changes an otherwise unchanged saved draft', async () => {
  open();const canvas = await screen.findByRole('textbox', { name: 'Live BPMN canvas' })
  snapshot = { ...snapshot, draft: { ...snapshot.draft!, revision: 2, content: '<another-session />' } }
  fireEvent.click(screen.getByRole('button', { name: 'Validate' }))
  await screen.findByText('Draft changed in another session; reload before continuing. Your canvas is preserved.')
  expect(canvas).toHaveValue('<saved />')
  expect(requests.some(r => r.path.endsWith('/mine/validate'))).toBe(false)
})

it.each(['WORKFLOW', 'DECISION'] as const)('does not count %s editor import normalization as an edit', async value => {
  kind = value;snapshot.draft!.kind = value;snapshot.draft!.content = '<published />';live.normalizeImport = true
  open()
  const canvas = await screen.findByRole('textbox', { name: value === 'WORKFLOW' ? 'Live BPMN canvas' : 'Live DMN canvas' })
  expect(canvas).toHaveValue('<published normalized="true" />')
  const save = screen.getByRole('button', { name: 'Save draft' })
  const submit = screen.getByRole('button', { name: 'Submit for publication' })
  await waitFor(() => expect(screen.getByRole('button', { name: 'Validate' })).toBeEnabled())
  expect(save).toBeDisabled();expect(submit).toBeDisabled()
  fireEvent.click(screen.getByRole('button', { name: 'Validate' }))
  await screen.findByText('Validation passed')
  expect(requests.some(r => r.method === 'PUT' && r.path.endsWith('/mine'))).toBe(false)
  fireEvent.change(canvas, { target: { value: '<published normalized="true" name="edited" />' } })
  await waitFor(() => { expect(save).toBeEnabled();expect(submit).toBeEnabled() })
  fireEvent.click(save)
  await screen.findByText('Draft saved')
  await waitFor(() => { expect(save).toBeDisabled();expect(submit).toBeEnabled() })
  fireEvent.change(canvas, { target: { value: '<published normalized="true" />' } })
  expect(submit).toBeDisabled()
  expect(save).toBeEnabled()
})

it('prompts for a required reason only after Submit and cancels without saving or submitting', async () => {
  open();const canvas = await screen.findByRole('textbox', { name: 'Live BPMN canvas' })
  expect(screen.queryByRole('textbox', { name: 'Change reason' })).not.toBeInTheDocument()
  fireEvent.change(canvas, { target: { value: '<unsaved />' } })
  fireEvent.click(screen.getByRole('button', { name: 'Submit for publication' }))
  const dialog = screen.getByRole('dialog', { name: 'Submit for publication' })
  const reason = within(dialog).getByRole('textbox', { name: 'Change reason' })
  expect(reason).toBeRequired();expect(reason).toHaveAttribute('maxLength', '500')
  const submit = within(dialog).getByRole('button', { name: 'Submit for publication' })
  expect(submit).toBeDisabled()
  fireEvent.change(reason, { target: { value: '   ' } });expect(submit).toBeDisabled()
  fireEvent.click(within(dialog).getByRole('button', { name: 'Cancel' }))
  expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
  expect(canvas).toHaveValue('<unsaved />')
  expect(requests.some(r => r.method === 'PUT' && r.path.endsWith('/mine') || r.path.endsWith('/mine/submit'))).toBe(false)
})

it('requests an action-specific audit reason for archiving instead of showing Change reason on the page', async () => {
  open();await screen.findByRole('textbox', { name: 'Live BPMN canvas' })
  fireEvent.click(screen.getByRole('button', { name: 'Archive draft' }))
  const dialog = screen.getByRole('dialog', { name: 'Archive draft — saved revisions remain in history' })
  expect(within(dialog).getByRole('textbox', { name: 'Archive reason' })).toBeRequired()
  expect(screen.queryByRole('textbox', { name: 'Change reason' })).not.toBeInTheDocument()
  fireEvent.click(within(dialog).getByRole('button', { name: 'Cancel' }))
  expect(requests.some(r => r.path.endsWith('/mine/discard'))).toBe(false)
})

it('tests the exact reviewed revision through Gateway and keeps its actions above the preview', async () => {
  publisherOnly = true;currentActor = 'independent-publisher';snapshot.draft!.state = 'SUBMITTED'
  open();fireEvent.click(await screen.findByRole('button', { name: 'Review draft' }))
  const section = await screen.findByRole('region', { name: 'Read-only draft preview' })
  const actions = within(section).getByRole('toolbar', { name: 'Preview actions' })
  const diagram = await within(section).findByLabelText('Read-only BPMN')
  expect(actions.compareDocumentPosition(diagram) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy()
  expect(within(actions).getByRole('button', { name: 'Export selected XML' })).toBeInTheDocument()
  expect(within(actions).getByRole('button', { name: 'Publish selected revision' })).toBeInTheDocument()
  fireEvent.click(within(actions).getByRole('button', { name: 'Test workflow R1' }))
  await screen.findByText('Test submitted draft R1')
  fireEvent.change(screen.getByRole('textbox', { name: 'Workflow variables (JSON)' }), { target: { value: '{"amount":1500}' } })
  fireEvent.click(screen.getByRole('button', { name: 'Start test run' }))
  await screen.findByText('Test execution opened')
  expect(requests.find(r => r.path.endsWith('/drafts/draft-one/revisions/1/test-runs'))?.body)
    .toEqual({ contentSha256: 'a'.repeat(64), variables: { amount: 1500 } })
  expect(requests.some(r => r.method === 'POST' && r.path.endsWith('/process-instances'))).toBe(false)
})

it('keeps the existing superadmin test gate for publishers and removes the Withdraw control', async () => {
  configureWorkflowPlatformRuntime({ ...workflowPlatformRuntime(), roles: [] })
  snapshot.draft!.state = 'SUBMITTED'
  open();await screen.findByLabelText('Read-only BPMN')
  expect(screen.queryByRole('button', { name: 'Withdraw submission' })).not.toBeInTheDocument()
  fireEvent.click(screen.getByRole('button', { name: /Drafts for publication/ }))
  fireEvent.click(await screen.findByRole('button', { name: 'Review draft' }))
  await screen.findByRole('toolbar', { name: 'Preview actions' })
  expect(screen.queryByRole('button', { name: /Test workflow/ })).not.toBeInTheDocument()
})

it('hides an open published-version test console when switching to draft review', async () => {
  snapshot.draft!.state = 'SUBMITTED'
  open();fireEvent.click(await screen.findByRole('button', { name: 'Test run V1' }))
  await screen.findByText('Test published version 1')
  fireEvent.click(screen.getByRole('button', { name: /Drafts for publication/ }))
  fireEvent.click(await screen.findByRole('button', { name: 'Review draft' }))
  await screen.findByRole('toolbar', { name: 'Preview actions' })
  expect(screen.queryByText('Test published version 1')).not.toBeInTheDocument()
  expect(screen.getByRole('button', { name: 'Test workflow R1' })).toBeInTheDocument()
})

it.each(['WORKFLOW', 'DECISION'] as const)('preserves the live %s canvas on publication and replaces it only after confirmation', async value => {
  kind = value;snapshot.draft!.kind = value
  open()
  const canvasName = value === 'WORKFLOW' ? 'Live BPMN canvas' : 'Live DMN canvas'
  const canvas = await screen.findByRole('textbox', { name: canvasName })
  fireEvent.change(canvas, { target: { value: '<my-unsaved-changes />' } })
  latestPublished = 2;snapshot = { ...snapshot, latestPublishedVersion: 2, staleBase: true }
  live.changed()
  const notice = await screen.findByRole('region', { name: 'Outdated draft' })
  expect(notice).toHaveTextContent('A newer workflow version has been published. Update to the latest version to continue.')
  expect(screen.getByRole('button', { name: 'Submit for publication' })).toBeDisabled()
  expect(canvas).toHaveValue('<my-unsaved-changes />')
  expect(screen.queryByRole('button', { name: /Acknowledge/ })).not.toBeInTheDocument()
  fireEvent.click(within(notice).getByRole('button', { name: 'Start from latest published version' }))
  let dialog = screen.getByRole('dialog')
  expect(dialog).toHaveTextContent('This replaces your current draft content with published V2.')
  expect(dialog).toHaveTextContent('Unsaved edits will be lost.')
  fireEvent.click(within(dialog).getByRole('button', { name: 'Cancel' }))
  expect(canvas).toHaveValue('<my-unsaved-changes />')
  expect(requests.some(r => r.path.endsWith('/restart-latest'))).toBe(false)
  fireEvent.click(within(notice).getByRole('button', { name: 'Start from latest published version' }))
  dialog = screen.getByRole('dialog')
  fireEvent.click(within(dialog).getByRole('button', { name: 'Start from latest published version' }))
  await waitFor(() => expect(screen.getByRole('textbox', { name: canvasName })).toHaveValue('<latest-published />'))
  expect(requests.find(r => r.path.endsWith('/restart-latest'))?.body).toEqual({ revision: 1, publishedVersion: 2 })
  expect(requests.some(r => r.path.endsWith('/rebase') || r.path.endsWith('/mine') && r.method === 'PUT')).toBe(false)
  expect(screen.queryByRole('region', { name: 'Outdated draft' })).not.toBeInTheDocument()
  expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
  fireEvent.click(screen.getByRole('button', { name: 'Draft history' }))
  fireEvent.click(await screen.findByRole('button', { name: 'View revision' }))
  expect(await screen.findByLabelText(value === 'WORKFLOW' ? 'Read-only BPMN' : 'Read-only DMN')).toHaveTextContent('<saved />')
}, 15000)

it('allows an outdated submitted draft to restart and keeps the canvas on a failed restart', async () => {
  snapshot.draft!.state = 'SUBMITTED';snapshot.staleBase = true;latestPublished = 2
  open();await screen.findByLabelText('Read-only BPMN')
  const restart = await screen.findByRole('button', { name: 'Start from latest published version' })
  expect(restart).toBeEnabled()
  failRestart = true
  fireEvent.click(restart)
  fireEvent.click(within(screen.getByRole('dialog')).getByRole('button', { name: 'Start from latest published version' }))
  await screen.findByText('Published version changed again. Your draft is preserved')
  expect(screen.getByLabelText('Read-only BPMN')).toHaveTextContent('<saved />')
  expect(screen.getByRole('dialog')).toBeInTheDocument()
  expect(requests.some(r => r.path.endsWith('/rebase') || r.path.endsWith('/mine/withdraw'))).toBe(false)
  fireEvent.click(within(screen.getByRole('dialog')).getByRole('button', { name: 'Cancel' }))
  failRestart = false
  fireEvent.click(restart)
  fireEvent.click(within(screen.getByRole('dialog')).getByRole('button', { name: 'Start from latest published version' }))
  await waitFor(() => expect(screen.getByRole('textbox', { name: 'Live BPMN canvas' })).toHaveValue('<latest-published />'))
})

it('labels an outdated submission and blocks its publication', async () => {
  publisherOnly = true;currentActor = 'independent-publisher';snapshot.draft!.state = 'SUBMITTED';snapshot.staleBase = true;latestPublished = 2
  open()
  await screen.findByRole('cell', { name: 'Outdated' })
  fireEvent.click(screen.getByRole('button', { name: 'Review draft' }))
  expect(await screen.findByRole('button', { name: 'Publish selected revision' })).toBeDisabled()
  expect(screen.getByText('Outdated. The owner must start from the latest published version and submit a new revision.')).toBeInTheDocument()
  expect(screen.queryByRole('button', { name: 'Start from latest published version' })).not.toBeInTheDocument()
})
