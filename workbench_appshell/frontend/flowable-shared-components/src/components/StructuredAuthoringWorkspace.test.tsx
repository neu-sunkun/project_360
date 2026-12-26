import { StrictMode } from 'react'
import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react'
import { afterEach, expect, it, vi } from 'vitest'
import { structuredAuthoringApi } from '../api/structuredAuthoring'
import { StructuredAuthoringWorkspace } from './StructuredAuthoringWorkspace'

afterEach(cleanup)

const directory = vi.hoisted(() => ({ getDirectoryUser: vi.fn() }))
vi.mock('../api/client', () => ({ api: directory }))
const entraOwner = 'entra-11111111-1111-1111-1111-111111111111-22222222-2222-2222-2222-222222222222'
const base = '/services/workflow-platform-cases/api/v1/configuration-authoring'
const content = { name: 'My saved personal content' }
const snapshot = {
  draft: { id: 'mine', resourceKey: 'CONTRACT', owner: 'editor-a', revision: 4, baseVersion: 2,
    state: 'DRAFT', note: '', updatedAt: '2026-11-11T00:00:00Z', publishedVersion: null,
    latestPublishedVersion: 2, staleBase: false },
  content, contentSha256: 'content-hash', latestPublishedVersion: 2, contributors: ['editor-a'],
  canPublish: false, staleBase: false,
}
const response = (value: unknown, status = 200) => new Response(JSON.stringify(value), { status })
const page = { items: [], page: 0, size: 25, totalPages: 0, totalElements: 0 }

function setup(options: { open?: boolean; editor?: boolean; failure?: number; create?: boolean; stale?: boolean; changed?: boolean; paging?: boolean; entra?: boolean } = {}) {
  const owner = options.entra ? entraOwner : snapshot.draft.owner
  const draftSnapshot = { ...snapshot, draft: { ...snapshot.draft, owner } }
  let failures = options.failure ? 1 : 0
  let remoteRevision = 4
  const selected = options.stale ? { ...snapshot, staleBase: true, latestPublishedVersion: 3,
    draft: { ...draftSnapshot.draft, staleBase: true, latestPublishedVersion: 3 } } : draftSnapshot
  const fetcher = vi.fn(async (url: string, init?: RequestInit) => {
    if (url === base + '/access') return response({ domain: 'CASE_CONFIGURATION', actor: owner, editor: options.editor ?? true, publisher: true })
    if (url.includes('/mine?') && options.entra) return response({ ...page, items: [draftSnapshot.draft], totalPages: 1, totalElements: 1 })
    if (url.includes('/mine?') && options.paging) return response({ ...page, totalPages: 2, totalElements: 26,
      page: url.includes('page=1') ? 1 : 0, items: url.includes('page=1') ? [] : [{ ...snapshot.draft, revision: remoteRevision }] })
    if (url.includes('/mine?') && options.changed) return response({ ...page,
      items: [{ ...snapshot.draft, revision: 5 }], totalPages: 1, totalElements: 1 })
    if (url.includes('/mine?') || url.includes('/candidates?')) return response(page)
    if (url === base + '/drafts' && init?.method === 'POST') {
      expect(JSON.parse(String(init.body))).toEqual(options.create
        ? { resourceKey: 'CONTRACT', content: { name: '' } } : { resourceKey: 'CONTRACT' })
      if (failures-- > 0) return response({ message: 'Authoring access denied' }, options.failure)
      return response(selected)
    }
    if (url.includes('/drafts/mine/revisions?')) return response({ ...page, items: [
      { id: 'mine', revision: 1, baseVersion: 2, state: 'DRAFT', action: 'CREATED', actor: owner, contentSha256: 'old-hash' },
    ], totalPages: 1, totalElements: 1 })
    if (url.endsWith('/drafts/mine/revisions/1')) return response({ ...snapshot,
      draft: { ...snapshot.draft, revision: 1 }, content: { name: 'Old saved revision' } })
    throw new Error('Unexpected request ' + url)
  })
  const api = structuredAuthoringApi<typeof content>('CASE_CONFIGURATION', () => ({ base, fetcher }))
  const element = <StrictMode><StructuredAuthoringWorkspace api={api} title="Case configuration"
    resourceLabel="Request type code" resourcePattern="[A-Z0-9_]{2,40}"
    initialResourceKey="CONTRACT" openOnMount={options.open ?? true} startWithNew={options.create}
    newContent={() => ({ name: '' })} onClose={() => {}}
    editor={({ content: value, onChange, readOnly }) => <label>Name<input value={value.name} readOnly={readOnly}
      onChange={event => onChange({ name: event.target.value })} /></label>} /></StrictMode>
  return { ...render(element), fetcher, element, advanceHead: () => { remoteRevision = 5 } }
}

it('opens the owner draft immediately once in StrictMode and preserves edits across rerenders', async () => {
  const { fetcher, rerender, element } = setup()
  const name = await screen.findByLabelText('Name')
  expect(name).toHaveValue('My saved personal content')
  expect(name).not.toHaveAttribute('readonly')
  expect(screen.queryByRole('button', { name: 'Open personal draft' })).not.toBeInTheDocument()
  expect(screen.queryByLabelText('Request type code')).not.toBeInTheDocument()
  expect(screen.getByRole('heading', { name: 'CONTRACT · R4' })).toBeInTheDocument()
  fireEvent.change(name, { target: { value: 'Unsaved local content' } })
  rerender(element)
  expect(name).toHaveValue('Unsaved local content')
  expect(fetcher.mock.calls.filter(([, init]) => init?.method === 'POST')).toHaveLength(1)
})

it.each(['Draft Editor', entraOwner.slice(-36), null])('shows a display name or an unknown-user label for draft owners and revision actors (%s)', async name => {
  directory.getDirectoryUser.mockReset()
  if (name === null) directory.getDirectoryUser.mockRejectedValue(new Error('Directory unavailable'))
  else directory.getDirectoryUser.mockResolvedValue({ id: entraOwner, name })
  setup({ entra: true })
  await screen.findByLabelText('Name')
  fireEvent.click(screen.getByRole('button', { name: 'Draft history' }))
  await waitFor(() => expect(screen.getAllByText(name === 'Draft Editor' ? name : 'Unknown user')).toHaveLength(2))
  expect(screen.queryByText(entraOwner, { exact: false })).not.toBeInTheDocument()
  expect(screen.queryByTitle(entraOwner)).not.toBeInTheDocument()
  expect(directory.getDirectoryUser).toHaveBeenCalledTimes(1)
})

it.each([401, 403])('shows a failed initial open (%s) and waits for explicit retry', async status => {
  const { fetcher } = setup({ failure: status })
  expect(await screen.findByRole('alert')).toHaveTextContent('Authoring access denied')
  expect(screen.queryByLabelText('Name')).not.toBeInTheDocument()
  expect(fetcher.mock.calls.filter(([, init]) => init?.method === 'POST')).toHaveLength(1)
  fireEvent.click(screen.getByRole('button', { name: 'Retry opening personal draft' }))
  expect(await screen.findByLabelText('Name')).toHaveValue('My saved personal content')
  expect(fetcher.mock.calls.filter(([, init]) => init?.method === 'POST')).toHaveLength(2)
})

it.each([{ open: false }, { editor: false }])('does not create drafts without an explicit editor entry (%j)', async options => {
  const { fetcher } = setup(options)
  await screen.findByText('No submitted drafts.')
  await waitFor(() => expect(screen.queryByText('Checking authoring permissions…')).not.toBeInTheDocument())
  expect(fetcher.mock.calls.some(([, init]) => init?.method === 'POST')).toBe(false)
  expect(screen.queryByLabelText('Name')).not.toBeInTheDocument()
  expect(screen.queryByRole('button', { name: 'Open personal draft' })).not.toBeInTheDocument()
  expect(screen.queryByLabelText('Request type code')).not.toBeInTheDocument()
})

it('keeps key entry only for Create and removes it after creating a draft', async () => {
  const { fetcher } = setup({ create: true })
  const create = await screen.findByRole('button', { name: 'Create personal draft' })
  expect(screen.getByLabelText('Request type code')).toHaveValue('CONTRACT')
  expect(fetcher.mock.calls.some(([, init]) => init?.method === 'POST')).toBe(false)
  fireEvent.submit(create.closest('form')!)
  expect(await screen.findByLabelText('Name')).toHaveValue('My saved personal content')
  expect(screen.queryByLabelText('Request type code')).not.toBeInTheDocument()
  expect(screen.queryByRole('button', { name: 'Create personal draft' })).not.toBeInTheDocument()
  expect(screen.queryByRole('button', { name: 'Open personal draft' })).not.toBeInTheDocument()
})

it('shows an outdated personal draft read-only until explicitly starting from latest publication', async () => {
  setup({ stale: true })
  expect(await screen.findByLabelText('Name')).toHaveAttribute('readonly')
  expect(screen.queryByRole('button', { name: 'Save draft' })).not.toBeInTheDocument()
  expect(screen.queryByRole('button', { name: 'Submit for publication' })).not.toBeInTheDocument()
  expect(screen.getByRole('button', { name: 'Start from latest published version' })).toBeInTheDocument()
})

it('keeps historical saved revisions read-only without a manual draft-fork form', async () => {
  setup()
  await screen.findByLabelText('Name')
  fireEvent.click(screen.getByRole('button', { name: 'Draft history' }))
  fireEvent.click(await screen.findByRole('button', { name: 'View revision R1' }))
  await waitFor(() => expect(screen.getByLabelText('Name')).toHaveValue('Old saved revision'))
  expect(screen.getByLabelText('Name')).toHaveAttribute('readonly')
  expect(screen.queryByRole('button', { name: 'Save draft' })).not.toBeInTheDocument()
  expect(screen.queryByRole('button', { name: 'Open personal draft' })).not.toBeInTheDocument()
})

it('locks an older draft revision when a newer saved revision already exists', async () => {
  setup({ changed: true })
  expect(await screen.findByLabelText('Name')).toHaveAttribute('readonly')
  expect(screen.getByRole('alert')).toHaveTextContent('A newer draft revision exists.')
  expect(screen.queryByRole('button', { name: 'Save draft' })).not.toBeInTheDocument()
  expect(screen.queryByRole('button', { name: 'Submit for publication' })).not.toBeInTheDocument()
})

it('retains the read-only lock for a known superseded revision when paging away from its row', async () => {
  const { advanceHead } = setup({ paging: true })
  const name = await screen.findByLabelText('Name')
  expect(name).not.toHaveAttribute('readonly')
  advanceHead()
  fireEvent.click(screen.getByRole('button', { name: 'Refresh drafts' }))
  await waitFor(() => expect(name).toHaveAttribute('readonly'))
  fireEvent.click(screen.getByRole('button', { name: 'Next page of my drafts' }))
  await screen.findByText('No drafts on this page.')
  expect(name).toHaveAttribute('readonly')
  expect(screen.queryByRole('button', { name: 'Save draft' })).not.toBeInTheDocument()
})
