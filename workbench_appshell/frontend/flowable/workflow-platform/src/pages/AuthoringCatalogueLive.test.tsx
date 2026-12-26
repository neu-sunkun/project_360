import { act, cleanup, fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import { MemoryRouter } from 'react-router-dom'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { configureWorkflowPlatformRuntime, workflowPlatformRuntime } from '../../../../flowable-shared-components/src/platform/runtime'
import { WorkflowsPage } from './WorkflowsPage'
import { DecisionsPage } from './DecisionsPage'

const live = vi.hoisted(() => ({ subscriptions: [] as Array<{ signal: AbortSignal; changed(): void; scope: string }> }))
vi.mock('../../../../flowable-shared-components/src/platform/live', () => ({
  followModuleChanges: async (_source: string, scope: string, signal: AbortSignal, changed: () => void) => { live.subscriptions.push({ scope, signal, changed }) },
}))
const gateway = '/api/services/workflow-platform/api/v1'
type Row = { id: string; key: string; name: string; workflowType?: string; status: string; latestPublishedVersion?: number; latestDraftVersion?: number }
let workflows: Row[]
let reusable: Row[]
let decisions: Row[]
let ownWorkflows: object[]
let ownDecisions: object[]
let requests: Array<{ path: string; signal?: AbortSignal | null }>
let failCatalogue = false
let holdWorkflow: null | (() => Promise<void>) = null
beforeEach(() => {
  live.subscriptions = [];requests = [];failCatalogue = false;holdWorkflow = null
  workflows = [{ id: 'main', key: 'main', name: 'Example workflow', workflowType: 'MAIN', status: 'PUBLISHED', latestPublishedVersion: 1 }]
  reusable = [{ id: 'reusable', key: 'reusable', name: 'Reusable workflow', workflowType: 'REUSABLE', status: 'PUBLISHED', latestPublishedVersion: 1 }]
  decisions = [{ id: 'decision', key: 'decision', name: 'Example decision', status: 'PUBLISHED', latestPublishedVersion: 1 }]
  ownWorkflows = [];ownDecisions = []
  vi.spyOn(document, 'visibilityState', 'get').mockReturnValue('visible')
  configureWorkflowPlatformRuntime({ roles: ['workflow-editor', 'decision-editor'], workflowApiBasePath: gateway, fetcher: async (path, init) => {
    requests.push({ path, signal: init?.signal })
    if (!path.startsWith(gateway)) throw new Error('Catalogue bypassed Gateway')
    const route = path.slice(gateway.length)
    let data: unknown
    if (route.startsWith('/authoring/WORKFLOW/owned?')) data = { items: ownWorkflows, size: 100, totalElements: ownWorkflows.length }
    else if (route.startsWith('/authoring/DECISION/owned?')) data = { items: ownDecisions, size: 100, totalElements: ownDecisions.length }
    else if (route.endsWith('/awaiting-publication')) data = { items: [] }
    else {
      if (failCatalogue) return new Response(JSON.stringify({ message: 'Fixture catalogue unavailable' }), { status: 503 })
      if (route === '/workflow-definitions?type=MAIN') data = workflows
      else if (route === '/workflow-definitions?type=REUSABLE') data = reusable
      else if (route === '/decision-definitions') data = decisions
      else throw new Error(`Unexpected fixture request: ${route}`)
    }
    // Capture the old response before waiting, to model a read preceding publication.
    const body = JSON.stringify(data)
    if (route === '/workflow-definitions?type=MAIN' && holdWorkflow) {
      const hold = holdWorkflow;holdWorkflow = null;await hold()
    }
    return new Response(body, { headers: { 'Content-Type': 'application/json' } })
  } })
})
afterEach(() => { cleanup();vi.useRealTimers();vi.restoreAllMocks();configureWorkflowPlatformRuntime({}) })
function open(kind: 'WORKFLOW' | 'DECISION') { return render(<MemoryRouter>{kind === 'WORKFLOW' ? <WorkflowsPage /> : <DecisionsPage />}</MemoryRouter>) }
function row(name: string) { return screen.getByText(name).closest('[role="row"]')! as HTMLElement }
function changed() { act(() => live.subscriptions.at(-1)!.changed()) }
function mainReads() { return requests.filter(r => r.path.endsWith('/workflow-definitions?type=MAIN')).length }
function deferred() { let resolve!: () => void;const promise = new Promise<void>(done => { resolve = done });return { promise, resolve } }

it.each(['WORKFLOW', 'DECISION'] as const)('refreshes %s version and own submitted/outdated status without reloading the page', async kind => {
  open(kind)
  const name = kind === 'WORKFLOW' ? 'Example workflow' : 'Example decision'
  await screen.findByText(name)
  expect(live.subscriptions).toHaveLength(1)
  expect(live.subscriptions[0].scope).toBe('kind=authoring')
  const owner = [{ definitionId: kind === 'WORKFLOW' ? 'main' : 'decision', draftId: 'own', revision: 2, state: 'SUBMITTED', baseVersion: 1, needsReview: false }]
  if (kind === 'WORKFLOW') ownWorkflows = owner;else ownDecisions = owner
  changed()
  await waitFor(() => expect(within(row(name)).getByText('Awaiting publication')).not.toHaveClass('badge'))
  const rows = kind === 'WORKFLOW' ? workflows : decisions
  rows[0] = { ...rows[0], latestPublishedVersion: 2 }
  changed()
  await waitFor(() => expect(within(row(name)).getByText('Published 2')).toBeInTheDocument())
  expect(within(row(name)).getByText('Outdated')).toBeInTheDocument()
})

it('keeps applied and unfinished decision filters when publication removes the last matching status', async () => {
  decisions[0] = { ...decisions[0], status: 'DRAFT', latestDraftVersion: 1, latestPublishedVersion: undefined }
  open('DECISION');await screen.findByText('Example decision')
  fireEvent.change(screen.getByRole('searchbox', { name: 'Name' }), { target: { value: 'Example' } })
  fireEvent.change(screen.getByRole('combobox', { name: 'Status' }), { target: { value: 'DRAFT' } })
  fireEvent.click(screen.getByRole('button', { name: 'Search' }))
  decisions[0] = { ...decisions[0], status: 'PUBLISHED', latestDraftVersion: undefined, latestPublishedVersion: 1 }
  changed()
  await screen.findByText('No decisions match your search.')
  expect(screen.getByRole('combobox', { name: 'Status' })).toHaveValue('DRAFT')
  expect(screen.getByRole('searchbox', { name: 'Name' })).toHaveValue('Example')
  fireEvent.click(screen.getByRole('button', { name: 'Clear' }))
  await screen.findByText('Example decision')
})

it('preserves the workflow type and copy form while refreshing and ignores a late MAIN response', async () => {
  open('WORKFLOW');await screen.findByText('Example workflow')
  fireEvent.click(screen.getByRole('button', { name: 'Copy Example workflow' }))
  fireEvent.change(screen.getByRole('textbox', { name: 'New workflow name' }), { target: { value: 'My unsaved copy name' } })
  workflows[0] = { ...workflows[0], latestPublishedVersion: 2 };changed()
  await waitFor(() => expect(within(row('Example workflow')).getByText('Published 2')).toBeInTheDocument())
  expect(screen.getByRole('textbox', { name: 'New workflow name' })).toHaveValue('My unsaved copy name')
  fireEvent.click(screen.getByRole('button', { name: 'Cancel' }))
  const gate = deferred();holdWorkflow = () => gate.promise;changed()
  await waitFor(() => expect(mainReads()).toBe(3))
  fireEvent.click(screen.getByRole('button', { name: 'REUSABLE' }))
  await screen.findByText('Reusable workflow')
  await act(async () => gate.resolve())
  expect(screen.queryByText('Example workflow')).not.toBeInTheDocument()
  expect(screen.getByRole('button', { name: 'REUSABLE' })).toHaveClass('selected')
})

it('does not lose publication during an older in-flight read and coalesces repeated signals', async () => {
  const gate = deferred();holdWorkflow = () => gate.promise
  const view = open('WORKFLOW')
  await waitFor(() => expect(mainReads()).toBe(1))
  workflows[0] = { ...workflows[0], latestPublishedVersion: 2 }
  act(() => { for (let i = 0; i < 10; i++) live.subscriptions[0].changed() })
  await act(async () => gate.resolve())
  await screen.findByText('Published 2')
  expect(mainReads()).toBe(2)
  const subscription = live.subscriptions[0]
  view.unmount()
  expect(subscription.signal.aborted).toBe(true)
  const reads = requests.length
  act(() => subscription.changed())
  expect(requests).toHaveLength(reads)
})

it('defers hidden-tab refresh and catches up when the page becomes visible', async () => {
  open('WORKFLOW');await screen.findByText('Example workflow')
  vi.spyOn(document, 'visibilityState', 'get').mockReturnValue('hidden')
  const before = requests.length
  workflows[0] = { ...workflows[0], latestPublishedVersion: 2 };changed()
  expect(requests).toHaveLength(before)
  vi.spyOn(document, 'visibilityState', 'get').mockReturnValue('visible')
  fireEvent(document, new Event('visibilitychange'))
  await screen.findByText('Published 2')
})

it('retains loaded rows on refresh failure and recovers through Retry', async () => {
  open('DECISION');await screen.findByText('Example decision')
  failCatalogue = true;changed()
  await screen.findByRole('button', { name: 'Retry decision list' }, { timeout: 5000 })
  expect(screen.getByText('Example decision')).toBeInTheDocument()
  expect(screen.getByRole('alert')).toHaveTextContent('Showing the last loaded results.')
  failCatalogue = false;decisions[0] = { ...decisions[0], latestPublishedVersion: 2 }
  fireEvent.click(screen.getByRole('button', { name: 'Retry decision list' }))
  await screen.findByText('Published 2')
  expect(screen.queryByRole('button', { name: 'Retry decision list' })).not.toBeInTheDocument()
})

it('rechecks a visible catalogue after 60 seconds if no live signal arrives', async () => {
  vi.useFakeTimers({ toFake: ['setInterval', 'clearInterval'] })
  open('DECISION');await screen.findByText('Example decision')
  decisions[0] = { ...decisions[0], latestPublishedVersion: 2 }
  await act(async () => { await vi.advanceTimersByTimeAsync(60000) })
  await screen.findByText('Published 2')
})

it.each(['WORKFLOW', 'DECISION'] as const)('refreshes the %s publisher catalogue without querying editor-only personal drafts', async kind => {
  configureWorkflowPlatformRuntime({ ...workflowPlatformRuntime(), roles: [kind === 'WORKFLOW' ? 'workflow-publisher' : 'decision-publisher'] })
  open(kind)
  const name = kind === 'WORKFLOW' ? 'Example workflow' : 'Example decision'
  await screen.findByText(name)
  const rows = kind === 'WORKFLOW' ? workflows : decisions
  rows[0] = { ...rows[0], latestPublishedVersion: 2 };changed()
  await screen.findByText('Published 2')
  expect(requests.some(request => request.path.includes('/owned?'))).toBe(false)
})

it('uses authorized catalogue fallback without opening an authoring stream for a viewer without authoring roles', async () => {
  vi.useFakeTimers({ toFake: ['setInterval', 'clearInterval'] })
  configureWorkflowPlatformRuntime({ ...workflowPlatformRuntime(), roles: ['superadmin'] })
  open('DECISION');await screen.findByText('Example decision')
  expect(live.subscriptions).toHaveLength(0)
  expect(requests.some(request => request.path.includes('/owned?'))).toBe(false)
  decisions[0] = { ...decisions[0], latestPublishedVersion: 2 }
  await act(async () => { await vi.advanceTimersByTimeAsync(60000) })
  await screen.findByText('Published 2')
})

it('preserves a status selection not yet applied when live updates remove it from the list', async () => {
  decisions[0] = { ...decisions[0], status: 'DRAFT', latestDraftVersion: 1, latestPublishedVersion: undefined }
  open('DECISION');await screen.findByText('Example decision')
  fireEvent.change(screen.getByRole('combobox', { name: 'Status' }), { target: { value: 'DRAFT' } })
  decisions[0] = { ...decisions[0], status: 'PUBLISHED', latestDraftVersion: undefined, latestPublishedVersion: 1 };changed()
  await screen.findByText('Published 1')
  expect(screen.getByRole('combobox', { name: 'Status' })).toHaveValue('DRAFT')
  fireEvent.click(screen.getByRole('button', { name: 'Search' }))
  await screen.findByText('No decisions match your search.')
})
