import { act, cleanup, render, screen, waitFor } from '@testing-library/react'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { CaseDataTable } from './CaseDataTable'
import { DirectoryUserName, DirectoryUserNames } from './DirectoryUserName'

const api = vi.hoisted(() => ({ getDirectoryUser: vi.fn() }))
vi.mock('../api/client', () => ({ api }))
const tenant = '11111111-1111-1111-1111-111111111111'
const userId = (index: number) => `entra-${tenant}-22222222-2222-2222-2222-${String(index).padStart(12, '0')}`
afterEach(cleanup)
beforeEach(() => { api.getDirectoryUser.mockReset() })

describe('directory user names in read-only views', () => {
  it('resolves duplicate, nested and array identities without changing stored values', async () => {
    api.getDirectoryUser.mockImplementation(async (id: string) => ({ id, name: id === userId(1) ? 'Tan Sin Hao' : 'Manager Two' }))
    const data = { approvedBy: userId(1), approver1: userId(1), nested: { approver2: userId(2) }, users: [userId(1)], amount: 2000 }
    render(<CaseDataTable data={data} caption="Process variables" />)
    await waitFor(() => expect(screen.getAllByText('Tan Sin Hao')).toHaveLength(3))
    expect(screen.getByText('Manager Two')).toBeInTheDocument()
    expect(screen.queryByText(userId(1))).not.toBeInTheDocument()
    expect(screen.getByText('2,000')).toBeInTheDocument()
    expect(api.getDirectoryUser).toHaveBeenCalledTimes(2)
    expect(data.approvedBy).toBe(userId(1))
    expect(screen.getAllByTitle(userId(1))).toHaveLength(3)
  })

  it('keeps the view readable when a user is unavailable', async () => {
    api.getDirectoryUser.mockRejectedValue(new Error('Directory unavailable'))
    render(<CaseDataTable data={{ approver: userId(1), status: 'Completed' }} />)
    expect(await screen.findByText(userId(1))).toBeInTheDocument()
    expect(screen.getByText('Completed')).toBeInTheDocument()
    expect(screen.queryByText('Directory unavailable')).not.toBeInTheDocument()
    expect(screen.getByTitle(userId(1))).toHaveTextContent(userId(1))
  })

  it('does not replace a new identity with a late response for the previous identity', async () => {
    let finishOld!: (value: { name: string }) => void
    api.getDirectoryUser.mockImplementation(id => id === userId(1)
      ? new Promise(resolve => { finishOld = resolve }) : Promise.resolve({ name: 'New Approver' }))
    const result = render(<DirectoryUserNames><DirectoryUserName id={userId(1)} /></DirectoryUserNames>)
    await waitFor(() => expect(api.getDirectoryUser).toHaveBeenCalledTimes(1))
    result.rerender(<DirectoryUserNames><DirectoryUserName id={userId(2)} /></DirectoryUserNames>)
    expect(await screen.findByText('New Approver')).toBeInTheDocument()
    await act(async () => finishOld({ name: 'Previous Approver' }))
    expect(screen.queryByText('Previous Approver')).not.toBeInTheDocument()
    expect(screen.getByText('New Approver')).toBeInTheDocument()
  })

  it('looks up only valid Entra identity values and retains existing local labels', () => {
    render(<DirectoryUserNames><DirectoryUserName id="local-alice" /><CaseDataTable
      data={{ note: 'entra-some-text', email: 'user@example.test', user: '11111111-1111-1111-1111-111111111111' }} /></DirectoryUserNames>)
    expect(screen.getByText('Alice Tan')).toBeInTheDocument()
    expect(screen.getByText('entra-some-text')).toBeInTheDocument()
    expect(api.getDirectoryUser).not.toHaveBeenCalled()
  })

  it('bounds directory requests and cancels queued lookups when the view closes', async () => {
    const finishes: Array<(value: { name: string }) => void> = []
    api.getDirectoryUser.mockImplementation(() => new Promise(resolve => finishes.push(resolve)))
    const result = render(<CaseDataTable data={Object.fromEntries(Array.from({ length: 10 }, (_, index) => [`approver${index}`, userId(index)]))} />)
    await waitFor(() => expect(api.getDirectoryUser).toHaveBeenCalledTimes(5))
    result.unmount()
    await act(async () => finishes.forEach(finish => finish({ name: 'Approver' })))
    expect(api.getDirectoryUser).toHaveBeenCalledTimes(5)
  })
})
