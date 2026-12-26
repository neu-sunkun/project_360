import { act, cleanup, fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { afterEach, expect, it, vi } from 'vitest'
import { structuredAuthoringApi, type StructuredDraft } from '../api/structuredAuthoring'
import { StructuredAuthoringPermissions } from './StructuredAuthoringWorkspace'
import { StructuredAwaitingPublication, useStructuredAwaitingCount } from './StructuredAwaitingPublication'

afterEach(cleanup)

const draft: StructuredDraft = {
  id: 'first', resourceKey: 'CONTRACT', owner: 'editor', state: 'SUBMITTED', revision: 2, baseVersion: 1,
  latestPublishedVersion: 1, staleBase: false, publishedVersion: null, note: '', updatedAt: '2026-11-25T01:00:00Z',
}

function open(items = [draft]) {
  const api = structuredAuthoringApi('CASE_CONFIGURATION', () => ({ base: '/authoring', fetcher: async () => { throw new Error('Unexpected request') } }))
  vi.spyOn(api, 'access').mockResolvedValue({ domain: 'CASE_CONFIGURATION', actor: 'publisher', editor: true, publisher: true })
  const candidates = vi.spyOn(api, 'candidates').mockImplementation(async (page = 0) => ({
    items, page, size: 25, totalElements: items.length, totalPages: items.length ? 1 : 0,
  }))
  const review = vi.fn()
  render(<StructuredAuthoringPermissions api={api}>{() =>
    <StructuredAwaitingPublication api={api} resourceLabel="Request type" onReview={review} onBack={vi.fn()}
      renderUserName={owner => owner === 'editor' ? 'Directory editor' : 'Directory publisher'} />
  }</StructuredAuthoringPermissions>)
  return { candidates, review }
}

it('lists submitted drafts with directory names and only offers Review', async () => {
  const { review } = open([draft,
    { ...draft, id: 'own', resourceKey: 'OWN', owner: 'publisher' },
    { ...draft, id: 'stale', resourceKey: 'STALE', staleBase: true },
  ])
  const rows = await screen.findAllByRole('row')
  expect(within(rows[1]).getByText('Directory editor')).toBeInTheDocument()
  expect(within(rows[1]).getByText(new Date(draft.updatedAt).toLocaleString())).toHaveAttribute('datetime', draft.updatedAt)
  expect(within(rows[2]).getByText('Directory publisher')).toBeInTheDocument()
  expect(within(rows[1]).getAllByRole('button')).toEqual([within(rows[1]).getByRole('button', { name: 'Review CONTRACT' })])
  expect(screen.queryByRole('button', { name: /^Publish/ })).toBeNull()
  fireEvent.click(within(rows[2]).getByRole('button', { name: 'Review OWN' }))
  expect(review).toHaveBeenCalledWith(expect.objectContaining({ id: 'own' }))
})

it('displays a dash for missing and invalid submission timestamps', async () => {
  const { candidates } = open()
  const missing = { ...draft, resourceKey: 'MISSING' }
  Reflect.deleteProperty(missing, 'updatedAt')
  candidates.mockResolvedValue({ items: [missing, { ...draft, id: 'wrong', resourceKey: 'INVALID', updatedAt: 'bad-date' }],
    page: 0, size: 25, totalElements: 2, totalPages: 1 })
  expect(await screen.findAllByText('—')).toHaveLength(2)
  expect(screen.queryByText('Invalid Date')).toBeNull()
})

it('offers Retry on a candidates error and renders the empty state after retry', async () => {
  const { candidates } = open([])
  candidates.mockRejectedValueOnce(new Error('Unavailable'))
  fireEvent.click(await screen.findByRole('button', { name: 'Retry' }))
  expect(await screen.findByText('No drafts are waiting for publication.')).toBeInTheDocument()
})

it('retains later-page keys on refresh and treats them as unknown after a failed page', async () => {
  const api = structuredAuthoringApi('CASE_CONFIGURATION', () => ({ base: '/authoring', fetcher: async () => { throw new Error('Unexpected request') } }))
  vi.spyOn(api, 'access').mockResolvedValue({ domain: 'CASE_CONFIGURATION', actor: 'publisher', editor: false, publisher: true })
  let failRefresh!: (error: Error) => void
  const refresh = new Promise<never>((_, reject) => { failRefresh = reject })
  const first = { items: [draft], page: 0, size: 25, totalElements: 26, totalPages: 2 }
  const second = { ...first, page: 1, items: [{ ...draft, resourceKey: 'LATER' }] }
  const laterPage = vi.fn<() => Promise<typeof second>>().mockResolvedValueOnce(second).mockImplementationOnce(() => refresh)
  vi.spyOn(api, 'candidates').mockImplementation(async page => page === 1 ? laterPage() : first)
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } })
  function CatalogueStatus() {
    const { total, keys } = useStructuredAwaitingCount(api)
    return <output>{total ?? '…'}: {keys ? [...keys].join(', ') : 'Unknown'}</output>
  }
  render(<QueryClientProvider client={client}><CatalogueStatus /></QueryClientProvider>)
  expect(await screen.findByText('26: CONTRACT, LATER')).toBeInTheDocument()
  await act(async () => {
    await client.invalidateQueries({ queryKey: ['structured-candidates', api.cacheKey(), 0] })
  })
  await waitFor(() => expect(laterPage).toHaveBeenCalledTimes(2))
  expect(screen.getByText('26: CONTRACT, LATER')).toBeInTheDocument()
  await act(async () => { failRefresh(new Error('Page unavailable')) })
  expect(await screen.findByText('26: Unknown')).toBeInTheDocument()
})
