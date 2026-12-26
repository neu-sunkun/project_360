import { act, cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react'
import { afterEach, expect, it, vi } from 'vitest'
import { DirectoryUserPicker } from './DirectoryUserPicker'
const api = vi.hoisted(() => ({ listDirectoryUsers: vi.fn() }))
vi.mock('../api/client', () => ({ api }))
afterEach(() => { cleanup(); vi.useRealTimers(); vi.resetAllMocks() })
it('uses the Cases directory message while retaining an accessible alert', async () => {
  api.listDirectoryUsers.mockRejectedValue(new Error('Graph 403: private tenant configuration'))
  render(<DirectoryUserPicker onSelect={vi.fn()} onClose={vi.fn()}
    errorMessage="We couldn't load the list of users. Please contact support if the issue continues." />)
  expect(await screen.findByRole('alert')).toHaveTextContent("We couldn't load the list of users.")
  expect(screen.queryByText(/Graph 403|private tenant configuration/)).not.toBeInTheDocument()
})

it('searches and pages on the server and does not submit the enclosing assignment form', async () => {
  api.listDirectoryUsers.mockImplementation(async (_search, page) => ({
    provider: 'local', page, size: 10, totalElements: 11,
    items: [{ id: 'local-bob', name: 'Bob Lim', email: 'bob@example.com', enabled: true }],
  }))
  const submit = vi.fn(event => event.preventDefault())
  const select = vi.fn()
  render(<form onSubmit={submit}><DirectoryUserPicker onSelect={select} onClose={vi.fn()} /></form>)
  await screen.findByText('Bob Lim')
  fireEvent.change(screen.getByRole('textbox', { name: 'Search users' }), { target: { value: 'Bob' } })
  fireEvent.click(screen.getByRole('button', { name: 'Search' }))
  await waitFor(() => expect(api.listDirectoryUsers).toHaveBeenCalledWith('Bob', 0, 10))
  fireEvent.click(screen.getByRole('button', { name: 'Next' }))
  await waitFor(() => expect(api.listDirectoryUsers).toHaveBeenCalledWith('Bob', 1, 10))
  fireEvent.click(await screen.findByText('Bob Lim'))
  expect(select).toHaveBeenCalledWith(expect.objectContaining({ id: 'local-bob', email: 'bob@example.com' }))
  fireEvent.click(screen.getByText('bob@example.com'))
  expect(select).toHaveBeenCalledTimes(2)
  expect(screen.getByRole('button', { name: 'Select Bob Lim' })).toHaveAttribute('type', 'button')
  expect(submit).not.toHaveBeenCalled()
})
it('shows directory failures and supports closing by keyboard', async () => {
  api.listDirectoryUsers.mockRejectedValue(new Error('The user directory is not configured'))
  const close = vi.fn()
  render(<DirectoryUserPicker onSelect={vi.fn()} onClose={close} />)
  expect(await screen.findByRole('alert')).toHaveTextContent('not configured')
  api.listDirectoryUsers.mockResolvedValue({ provider: 'entra', items: [], page: 0, size: 10, totalElements: 0 })
  fireEvent.click(screen.getByRole('button', { name: 'Search' }))
  await screen.findByText('No matching users.')
  expect(screen.queryByRole('alert')).not.toBeInTheDocument()
  fireEvent.keyDown(screen.getByRole('textbox'), { key: 'Escape' })
  expect(close).toHaveBeenCalledOnce()
})

it('uses Entra continuation rather than counts and resets cursors for a new search', async () => {
  api.listDirectoryUsers.mockImplementation(async (_search, page) => ({ provider: 'entra', page, size: 10,
    totalElements: 1, nextCursor: page === 0 ? 'opaque-continuation' : null,
    items: [{ id: 'entra-user', name: page === 0 ? 'Alice' : 'Bob', email: 'person@example.com', enabled: true }] }))
  render(<DirectoryUserPicker onSelect={vi.fn()} onClose={vi.fn()} />)
  await screen.findByText('Alice')
  expect(screen.getByText(/Microsoft Entra directory/)).toBeInTheDocument()
  expect(screen.queryByText(/Local test directory/)).not.toBeInTheDocument()
  fireEvent.click(screen.getByRole('button', { name: 'Next' }))
  await screen.findByText('Bob')
  expect(api.listDirectoryUsers).toHaveBeenLastCalledWith('', 1, 10, 'opaque-continuation')
  expect(screen.getByRole('button', { name: 'Next' })).toBeDisabled()
  fireEvent.click(screen.getByRole('button', { name: 'Previous' }))
  await screen.findByText('Alice')
  expect(api.listDirectoryUsers).toHaveBeenLastCalledWith('', 0, 10)
  fireEvent.change(screen.getByRole('textbox'), { target: { value: 'New search' } })
  fireEvent.keyDown(screen.getByRole('textbox'), { key: 'Enter' })
  await waitFor(() => expect(api.listDirectoryUsers).toHaveBeenLastCalledWith('New search', 0, 10))
})

it('automatically searches after typing pauses and resets the page and continuation', async () => {
  api.listDirectoryUsers.mockImplementation(async (search, page) => ({ provider: 'entra', page, size: 10,
    totalElements: 11, nextCursor: page === 0 ? 'old-cursor' : null,
    items: [{ id: 'entra-tan', name: search ? 'Tan Sin Hao' : 'Initial user', email: 'sinhao@example.com', enabled: true }] }))
  const select = vi.fn()
  render(<DirectoryUserPicker onSelect={select} onClose={vi.fn()} />)
  await screen.findByText('Initial user')
  fireEvent.click(screen.getByRole('button', { name: 'Next' }))
  await waitFor(() => expect(api.listDirectoryUsers).toHaveBeenLastCalledWith('', 1, 10, 'old-cursor'))
  vi.useFakeTimers()
  const previousCalls = api.listDirectoryUsers.mock.calls.length
  fireEvent.change(screen.getByRole('textbox'), { target: { value: 'sin' } })
  await act(() => vi.advanceTimersByTimeAsync(200))
  fireEvent.change(screen.getByRole('textbox'), { target: { value: 'sin hao' } })
  await act(() => vi.advanceTimersByTimeAsync(299))
  expect(api.listDirectoryUsers).toHaveBeenCalledTimes(previousCalls)
  await act(() => vi.advanceTimersByTimeAsync(1))
  expect(api.listDirectoryUsers).toHaveBeenLastCalledWith('sin hao', 0, 10)
  expect(screen.getByText('Tan Sin Hao')).toBeInTheDocument()
  expect(screen.getByText('sinhao@example.com')).toBeInTheDocument()
  expect(select).not.toHaveBeenCalled()
  fireEvent.click(screen.getByRole('button', { name: 'Select Tan Sin Hao' }))
  expect(select).toHaveBeenCalledWith(expect.objectContaining({ id: 'entra-tan', email: 'sinhao@example.com' }))
  fireEvent.change(screen.getByRole('textbox'), { target: { value: '' } })
  await act(() => vi.advanceTimersByTimeAsync(300))
  expect(api.listDirectoryUsers).toHaveBeenLastCalledWith('', 0, 10)
})

it('ignores an older response when the name changes during a request', async () => {
  let resolveOld!: (value: unknown) => void
  const response = (name: string) => ({ provider: 'entra', page: 0, size: 10, totalElements: 1,
    items: [{ id: name, name, email: 'person@example.com', enabled: true }] })
  api.listDirectoryUsers.mockImplementation((search: string) => search === 'sin'
    ? new Promise(resolve => { resolveOld = resolve }) : Promise.resolve(response(search || 'Initial user')))
  render(<DirectoryUserPicker onSelect={vi.fn()} onClose={vi.fn()} />)
  await screen.findByText('Initial user')
  vi.useFakeTimers()
  fireEvent.change(screen.getByRole('textbox'), { target: { value: 'sin' } })
  await act(() => vi.advanceTimersByTimeAsync(300))
  fireEvent.change(screen.getByRole('textbox'), { target: { value: 'sin hao' } })
  await act(async () => resolveOld(response('Stale user')))
  expect(screen.queryByText('Stale user')).not.toBeInTheDocument()
  await act(() => vi.advanceTimersByTimeAsync(300))
  expect(screen.getByText('sin hao')).toBeInTheDocument()
})

it('retains Next for a candidate page with no ordered name matches', async () => {
  api.listDirectoryUsers.mockImplementation(async (_search, page) => ({ provider: 'entra', page, size: 10,
    totalElements: 11, nextCursor: page === 0 ? 'more-candidates' : null,
    items: page === 0 ? [] : [{ id: 'entra-tan', name: 'Tan Sin Hao', email: 'sinhao@example.com', enabled: true }] }))
  render(<DirectoryUserPicker onSelect={vi.fn()} onClose={vi.fn()} />)
  expect(await screen.findByText('No matching users on this page. Use Next to check more results.')).toBeInTheDocument()
  expect(screen.getByRole('button', { name: 'Next' })).toBeEnabled()
  fireEvent.click(screen.getByRole('button', { name: 'Next' }))
  expect(await screen.findByText('Tan Sin Hao')).toBeInTheDocument()
  expect(api.listDirectoryUsers).toHaveBeenLastCalledWith('', 1, 10, 'more-candidates')
})
