import { cleanup, fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import { MemoryRouter, Route, Routes } from 'react-router-dom'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { configureWorkflowPlatformRuntime } from '../../../../flowable-shared-components/src/platform/runtime'
import { DecisionsPage } from './DecisionsPage'
import { PublicationReviewPage } from './PublicationReviewPage'
import { WorkflowsPage } from './WorkflowsPage'

const live = vi.hoisted(() => ({ changed: () => {} }))
vi.mock('../../../../flowable-shared-components/src/platform/live', () => ({
  followModuleChanges: async (_module: string, _scope: string, _signal: AbortSignal, changed: () => void) => { live.changed = changed },
}))

afterEach(() => {
  cleanup()
  configureWorkflowPlatformRuntime({})
})

describe.each([
  { kind: 'WORKFLOW', role: 'workflow', title: 'Workflows', endpoint: 'workflow-definitions', Page: WorkflowsPage },
  { kind: 'DECISION', role: 'decision', title: 'Decisions', endpoint: 'decision-definitions', Page: DecisionsPage },
] as const)('$title publication', ({ kind, role, title, endpoint, Page }) => {
  const root = `/workflow/${title.toLowerCase()}`
  const timestamp = '2026-11-24T01:00:00Z'
  const definition = (id: string, name: string, status = 'PUBLISHED') => ({
    id, name, status, key: id, workflowType: 'MAIN', latestPublishedVersion: 2,
  })
  const definitions = [
    definition('published', 'Published'),
    definition('waiting-first', 'Waiting first'),
    definition('waiting-second', 'Waiting second'),
    { ...definition('draft-first', 'Draft first', 'DRAFT'), latestPublishedVersion: undefined },
    definition('draft-second', 'Draft second', 'DRAFT'),
    definition('waiting-draft', 'Waiting draft', 'DRAFT'),
  ]
  const items = [
    { definitionId: 'waiting-second', definitionName: 'Waiting second', type: kind === 'WORKFLOW' ? 'MAIN' : kind, count: 2, latestSubmittedAt: timestamp },
    { definitionId: 'waiting-first', definitionName: 'Waiting first', type: kind === 'WORKFLOW' ? 'MAIN' : kind, count: 1, latestSubmittedAt: timestamp },
    { definitionId: 'waiting-draft', definitionName: 'Waiting draft', type: kind === 'WORKFLOW' ? 'MAIN' : kind, count: 1, latestSubmittedAt: timestamp },
    { definitionId: 'from-other-type', definitionName: 'Outside the catalogue', type: kind === 'WORKFLOW' ? 'REUSABLE' : kind, count: 3, latestSubmittedAt: '2026-11-24T04:00:00Z' },
  ]

  function open(path = root, roles = [`${role}-publisher`], publicationResponse: () => Response | Promise<Response> = () => Response.json({ items }),
    ownDrafts: object[] = [{ definitionId: 'waiting-first', baseVersion: 2, state: 'SUBMITTED' }]) {
    const get = vi.fn(async (url: string) => {
      const request = new URL(url, 'http://localhost')
      if (request.pathname.endsWith(`/authoring/${kind}/awaiting-publication`)) return publicationResponse()
      if (request.pathname.endsWith('/owned')) {
        return Response.json({ items: ownDrafts, size: 100, totalElements: ownDrafts.length })
      }
      if (request.pathname.endsWith(`/${endpoint}`)) return Response.json(definitions)
      throw new Error(`Unexpected request ${url}`)
    })
    configureWorkflowPlatformRuntime({ roles, fetcher: get, workflowApiBasePath: '/api/services/workflow-platform/api/v1' })
    render(<MemoryRouter initialEntries={[path]}><Routes>
      <Route path={root} element={<Page />} />
      <Route path={`${root}/review`} element={<PublicationReviewPage kind={kind} />} />
    </Routes></MemoryRouter>)
    return get
  }

  function rowNames(table: string) {
    return within(screen.getByRole('table', { name: table })).getAllByRole('row').slice(1)
      .map(row => within(row).getAllByRole('cell')[0].querySelector('strong')?.textContent)
  }

  it('adds counts and the filter, and preserves prior rank and input order inside both groups', async () => {
    open()
    await screen.findByRole('link', { name: 'Awaiting Publication (7)' })
    await waitFor(() => expect(rowNames(title)).toEqual(['Waiting draft', 'Waiting first', 'Waiting second', 'Draft first', 'Draft second', 'Published']))
    const awaitingRow = screen.getByText('Waiting second').closest('[role="row"]')!
    const row = within(awaitingRow as HTMLElement)
    const statusCell = row.getByRole('cell', { name: 'Awaiting publication' })
    expect(within(statusCell).getByText('Awaiting publication')).not.toHaveClass('badge')
    expect(row.getByRole('link', { name: 'Open' })).toHaveAttribute('href', `${root}/waiting-second/versions/2?from=${title.toLowerCase()}`)
    expect(row.getByRole('link', { name: 'Versions' })).toHaveAttribute('href', `${root}/waiting-second/versions`)
    expect(row.queryByRole('link', { name: 'Review drafts' })).toBeNull()
    const draftRow = within(screen.getByText('Waiting draft').closest('[role="row"]') as HTMLElement)
    expect(draftRow.getByRole('link', { name: 'Open' })).toHaveAttribute('href', `${root}/waiting-draft/versions/2?from=${title.toLowerCase()}`)
    fireEvent.change(screen.getByLabelText('Status'), { target: { value: 'Awaiting publication' } })
    fireEvent.click(screen.getByRole('button', { name: 'Search' }))
    expect(rowNames(title)).toEqual(['Waiting draft', 'Waiting first', 'Waiting second'])
  })

  it('shows one badge for a submitted personal draft even when the publisher list also includes it', async () => {
    open(root, [`${role}-editor`, `${role}-publisher`])
    const row = within((await screen.findByText('Waiting first')).closest('[role="row"]') as HTMLElement)
    expect(await row.findByRole('cell', { name: 'Awaiting publication' })).toBeInTheDocument()
    expect(row.queryByRole('link', { name: 'Review drafts' })).toBeNull()
    await row.findByRole('link', { name: 'Edit' })
    expect(row.getByRole('link', { name: 'Edit' })).toHaveAttribute('href', `${root}/waiting-first/edit`)
  })

  it('hides the heading action and makes no publication request for an editor with only the other publisher role', async () => {
    const get = open(`${root}/review`, [`${role}-editor`, kind === 'WORKFLOW' ? 'decision-publisher' : 'workflow-publisher'])
    expect(await screen.findByRole('heading', { name: title })).toBeInTheDocument()
    expect(await screen.findByText('Waiting first')).toBeInTheDocument()
    expect(screen.queryByRole('link', { name: /Review drafts/ })).toBeNull()
    expect(screen.queryByRole('link', { name: 'Awaiting Publication' })).toBeNull()
    expect(await screen.findByRole('option', { name: 'Awaiting publication' })).toBeInTheDocument()
    fireEvent.change(screen.getByLabelText('Status'), { target: { value: 'Awaiting publication' } })
    fireEvent.click(screen.getByRole('button', { name: 'Search' }))
    expect(rowNames(title)).toEqual(['Waiting first'])
    expect(get.mock.calls.some(([url]) => url.endsWith('/awaiting-publication'))).toBe(false)
  })

  it('lists the newest submissions first using C1 independently of the catalogue', async () => {
    const get = open(`${root}/review`)
    const outside = await screen.findByRole('link', { name: 'Review Outside the catalogue' })
    expect(screen.getByRole('heading', { name: 'Awaiting publication' })).toBeInTheDocument()
    expect(outside).toHaveAttribute('href', `${root}/from-other-type/edit?tab=publish`)
    expect(rowNames('Drafts waiting for publication')).toEqual(['Outside the catalogue', 'Waiting second', 'Waiting first', 'Waiting draft'])
    const row = within(outside.closest('[role="row"]') as HTMLElement)
    expect(row.getByText(kind === 'WORKFLOW' ? 'REUSABLE' : 'DECISION')).toBeInTheDocument()
    expect(row.getByRole('cell', { name: '3' })).toBeInTheDocument()
    expect(row.queryByRole('button', { name: /^Publish/ })).toBeNull()
    expect(row.getByRole('cell', { name: new Date(items[3].latestSubmittedAt).toLocaleString() })).toBeInTheDocument()
    expect(get.mock.calls.every(([url]) => url.endsWith('/awaiting-publication'))).toBe(true)
  })

  it('shows the successful empty state', async () => {
    open(`${root}/review`, undefined, () => Response.json({ items: [] }))
    expect(await screen.findByText('No drafts are waiting for publication.')).toBeInTheDocument()
  })

  it('offers only Review on a definition with a single submitted draft', async () => {
    open(`${root}/review`, undefined, () => Response.json({ items: [items[1]] }))
    const review = await screen.findByRole('link', { name: 'Review Waiting first' })
    expect(review).toHaveAttribute('href', `${root}/waiting-first/edit?tab=publish`)
    const row = within(review.closest('[role="row"]') as HTMLElement)
    expect(row.getAllByRole('link')).toEqual([review])
    expect(row.queryByRole('button')).toBeNull()
  })

  it('retains badges and sort while the failed header count still links to the list', async () => {
    let status = 200
    const respond = vi.fn(() => Response.json(status === 200 ? { items } : { message: 'Unavailable' }, { status }))
    open(root, undefined, respond)
    expect(await screen.findAllByRole('cell', { name: 'Awaiting publication' })).toHaveLength(3)
    status = 404
    live.changed()
    await waitFor(() => expect(respond).toHaveBeenCalledTimes(3), { timeout: 2500 })
    expect(screen.getAllByRole('cell', { name: 'Awaiting publication' })).toHaveLength(3)
    expect(await screen.findByRole('link', { name: 'Awaiting Publication' })).toHaveAttribute('href', `${root}/review`)
    expect(rowNames(title).slice(0, 3)).toEqual(['Waiting draft', 'Waiting first', 'Waiting second'])
    expect(screen.queryByRole('alert')).toBeNull()
  })

  it('keeps the awaiting filter loading and offers Retry until candidate data arrives', async () => {
    let finish!: (response: Response) => void
    const first = new Promise<Response>(resolve => { finish = resolve })
    let recovered = false
    const respond = vi.fn(async () => recovered ? Response.json({ items }) : Response.json({}, { status: 503 }))
      .mockImplementationOnce(() => first)
    open(root, undefined, respond)
    await screen.findByText('Waiting first')
    fireEvent.change(screen.getByLabelText('Status'), { target: { value: 'Awaiting publication' } })
    fireEvent.click(screen.getByRole('button', { name: 'Search' }))
    expect(screen.getByRole('status')).toHaveTextContent('Loading submitted drafts')
    expect(screen.queryByText(/match your search/)).toBeNull()
    finish(Response.json({}, { status: 503 }))
    const alert = await screen.findByRole('alert', {}, { timeout: 3000 })
    expect(alert).toHaveTextContent('Submitted drafts could not be loaded.')
    expect(screen.queryByText(/match your search/)).toBeNull()
    recovered = true
    fireEvent.click(within(alert).getByRole('button', { name: 'Retry' }))
    await waitFor(() => expect(rowNames(title)).toEqual(['Waiting draft', 'Waiting first', 'Waiting second']))
  })

  it.each([false, true])('offers Open for the relevant versions without edit access (publisher=%s)', async publisher => {
    open(root, publisher ? [`${role}-publisher`] : [])
    const published = within((await screen.findByText('Waiting draft')).closest('[role="row"]') as HTMLElement)
    expect(published.getByRole('link', { name: 'Open' })).toHaveAttribute('href', `${root}/waiting-draft/versions/2?from=${title.toLowerCase()}`)
    const draftOnly = within(screen.getByText('Draft first').closest('[role="row"]') as HTMLElement)
    if (publisher) {
      expect(draftOnly.getByRole('link', { name: 'Open' })).toHaveAttribute('href', `${root}/draft-first/edit?tab=publish`)
    } else {
      expect(draftOnly.queryByRole('link', { name: 'Open' })).toBeNull()
    }
  })

  it.skipIf(kind !== 'WORKFLOW')('keeps actionable personal states and their filters for an editor-publisher', async () => {
    open(root, [`${role}-editor`, `${role}-publisher`], undefined, [
      { definitionId: 'waiting-first', baseVersion: 2, state: 'SUBMITTED', needsReview: true },
      { definitionId: 'waiting-second', baseVersion: 1, state: 'SUBMITTED' },
    ])
    expect(await screen.findByRole('option', { name: 'Needs review' })).toBeInTheDocument()
    expect(screen.getByRole('option', { name: 'Outdated' })).toBeInTheDocument()
    fireEvent.change(screen.getByLabelText('Status'), { target: { value: 'Needs review' } })
    fireEvent.click(screen.getByRole('button', { name: 'Search' }))
    expect(rowNames(title)).toEqual(['Waiting first'])
    fireEvent.change(screen.getByLabelText('Status'), { target: { value: 'Outdated' } })
    fireEvent.click(screen.getByRole('button', { name: 'Search' }))
    expect(rowNames(title)).toEqual(['Waiting second'])
  })

  it('keeps the last review rows alongside the retry alert after a refresh fails', async () => {
    let status = 200
    open(`${root}/review`, undefined, () => Response.json(status === 200 ? { items } : {}, { status }))
    await screen.findByText('Outside the catalogue')
    status = 503
    live.changed()
    const alert = await screen.findByRole('alert', {}, { timeout: 2500 })
    expect(screen.getByText('Outside the catalogue')).toBeInTheDocument()
    status = 200
    fireEvent.click(within(alert).getByRole('button', { name: 'Retry' }))
    await waitFor(() => expect(screen.queryByRole('alert')).toBeNull())
  })

  it('puts unparseable dates last and renders null and unknown types with a neutral label', async () => {
    const malformed = [
      { ...items[0], type: null, latestSubmittedAt: 'invalid' },
      { ...items[3], type: 'NEW_TYPE' },
      items[1],
    ]
    open(`${root}/review`, undefined, () => Response.json({ items: malformed }))
    await screen.findByText('Waiting second')
    expect(rowNames('Drafts waiting for publication')).toEqual(['Outside the catalogue', 'Waiting first', 'Waiting second'])
    expect(screen.getAllByRole('cell', { name: 'Unknown type' })).toHaveLength(2)
    expect(screen.queryByText('Invalid Date')).toBeNull()
  })

})
