import { act, fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { expect, it, vi } from 'vitest'
import { App } from './App'
import { createApi, type Period } from './api'

const person = { id: 'fixture-self', name: 'Fixture Self', department: 'Fixture Department' }
const period = (index: number): Period => ({ id: `fixture-${index}`, ownerId: 'fixture-other', ownerName: `Person ${String(index).padStart(2, '0')}`, fromDate: '2026-10-23', toDate: '2026-10-25', status: 'ACTIVE', revision: 1, cancelled: false, covers: [] })
function setup(read: (params: URLSearchParams, signal?: AbortSignal) => Promise<unknown>) {
  const request = vi.fn(async (config: Record<string, unknown>) => {
    const path = new URL(String(config.url), 'http://fixture.invalid')
    if (path.pathname.endsWith('/metadata')) return { data: { profile: person, supervisor: false, eligible: false, groups: [], timezone: 'Asia/Singapore' } }
    if (path.pathname.endsWith('/department-periods')) return { data: await read(path.searchParams, config.signal as AbortSignal) }
    if (path.pathname.endsWith('/changes')) throw new Error('Fixture feed unavailable')
    throw new Error(`Unexpected request: ${path.pathname}`)
  })
  const cache = new QueryClient({ defaultOptions: { queries: { retry: false }, mutations: { retry: false } } })
  render(<QueryClientProvider client={cache}><App api={createApi({ request }, new AbortController().signal)} pathname="/my/availability/supervisor" navigate={vi.fn()} /></QueryClientProvider>)
  return request
}

it('requests only 25 records per page and renders the next server page in a table', async () => {
  const read = vi.fn(async (params: URLSearchParams) => ({ items: params.get('page') === '1' ? [period(25)] : Array.from({ length: 25 }, (_, index) => period(index)), totalElements: 26, page: Number(params.get('page')), size: 25 }))
  setup(read)
  const table = await screen.findByRole('table')
  expect(screen.getByRole('button', { name: 'Department availability' })).toHaveAttribute('aria-current', 'page')
  expect(screen.queryByRole('button', { name: 'Covering others' })).not.toBeInTheDocument()
  expect(screen.queryByRole('button', { name: 'Edit' })).not.toBeInTheDocument()
  expect(screen.queryByRole('button', { name: 'Cancel' })).not.toBeInTheDocument()
  expect(screen.queryByRole('button', { name: 'Add New unavailable period' })).not.toBeInTheDocument()
  expect(within(table).getAllByRole('row')).toHaveLength(26)
  expect(read.mock.calls[0][0].get('size')).toBe('25')
  fireEvent.click(screen.getByRole('button', { name: 'Next page' }))
  await screen.findByRole('cell', { name: 'Person 25' })
  expect(within(screen.getByRole('table')).getAllByRole('row')).toHaveLength(2)
  expect(screen.getByText('26 records · Page 2 of 2')).toBeInTheDocument()
  expect(screen.getByRole('button', { name: 'Next page' })).toBeDisabled()
})

it('applies name, dates and status together, resets paging and clears filters', async () => {
  const read = vi.fn(async (_params: URLSearchParams) => ({ items: [period(1)], totalElements: 51, page: 0, size: 25 }))
  setup(read); await screen.findByRole('table')
  fireEvent.click(screen.getByRole('button', { name: 'Next page' }))
  await waitFor(() => expect(read.mock.calls.at(-1)![0].get('page')).toBe('1'))
  const beforeTyping = read.mock.calls.length
  fireEvent.change(screen.getByLabelText('Person name'), { target: { value: 'Person' } })
  fireEvent.change(screen.getByLabelText('Period from'), { target: { value: '2026-10-20' } })
  fireEvent.change(screen.getByLabelText('Period to'), { target: { value: '2026-10-31' } })
  fireEvent.change(screen.getByLabelText('Status'), { target: { value: 'ENDED' } })
  expect(read).toHaveBeenCalledTimes(beforeTyping)
  fireEvent.click(screen.getByRole('button', { name: 'Search periods' }))
  await waitFor(() => expect(Object.fromEntries(read.mock.calls.at(-1)![0])).toEqual({ search: 'Person', fromDate: '2026-10-20', toDate: '2026-10-31', status: 'ENDED', page: '0', size: '25' }))
  fireEvent.click(screen.getByRole('button', { name: 'Clear filters' }))
  await waitFor(() => expect(Object.fromEntries(read.mock.calls.at(-1)![0])).toEqual({ page: '0', size: '25' }))
  expect(screen.getByLabelText('Person name')).toHaveValue('')
})

it('shows loading before a successful empty response and uses the exact empty message', async () => {
  let finish!: (value: unknown) => void
  setup(() => new Promise(resolve => { finish = resolve }))
  await screen.findByText('Loading periods…')
  expect(screen.queryByText('No records found')).not.toBeInTheDocument()
  await act(async () => finish({ items: [], totalElements: 0, page: 0, size: 25 }))
  expect(await screen.findByText('No records found')).toBeInTheDocument()
})

it('does not turn an unavailable department endpoint into an empty result or personal-list fallback', async () => {
  const requests = setup(async () => { throw { response: { status: 404, data: { message: 'Department view unavailable' } } } })
  expect(await screen.findByRole('alert')).toHaveTextContent('Department view unavailable')
  expect(screen.queryByText('No records found')).not.toBeInTheDocument()
  expect(requests.mock.calls.some(([config]) => String(config.url).includes('/periods?'))).toBe(false)
})

it('validates the range before sending another request', async () => {
  const read = vi.fn(async () => ({ items: [], totalElements: 0, page: 0, size: 25 }))
  setup(read); await screen.findByText('No records found')
  fireEvent.change(screen.getByLabelText('Period from'), { target: { value: '2026-10-25' } })
  fireEvent.change(screen.getByLabelText('Period to'), { target: { value: '2026-10-20' } })
  expect(screen.getByRole('alert')).toHaveTextContent('Period From must be on or before To.')
  expect(screen.getByRole('button', { name: 'Search periods' })).toBeDisabled()
  expect(read).toHaveBeenCalledTimes(1)
})

it('shows unverified department denial to an ordinary user without a personal or global fallback', async () => {
  const requests = setup(async () => { throw { response: { status: 403, data: { message: 'A verified department is required to view colleagues\' unavailable periods' } } } })
  expect(await screen.findByRole('alert')).toHaveTextContent('A verified department is required')
  expect(screen.queryByText('No records found')).not.toBeInTheDocument()
  expect(screen.getByRole('button', { name: 'Department availability' })).toBeInTheDocument()
  expect(screen.queryByText('Supervisor access is required.')).not.toBeInTheDocument()
  expect(requests.mock.calls.some(([config]) => String(config.url).includes('/periods?'))).toBe(false)
})
