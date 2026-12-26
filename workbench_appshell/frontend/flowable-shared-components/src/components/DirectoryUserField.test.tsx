import { useState } from 'react'
import { act, cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { configureWorkflowPlatformRuntime } from '../platform/runtime'
import { DirectoryUserField } from './DirectoryUserField'

const id = 'entra-11111111-1111-1111-1111-111111111111-22222222-2222-2222-2222-222222222222'
const otherId = 'entra-11111111-1111-1111-1111-111111111111-33333333-3333-3333-3333-333333333333'
const user = { id, name: 'Directory Approver', email: 'approver@example.test', enabled: true }
const fetcher = vi.fn<(input: string, init?: RequestInit) => Promise<Response>>()
const response = (body: unknown, status = 200) => new Response(JSON.stringify(body), {
  status, headers: { 'Content-Type': 'application/json' },
})

beforeEach(() => {
  fetcher.mockReset()
  configureWorkflowPlatformRuntime({ fetcher, workflowApiBasePath: '/api/v1' })
})
afterEach(() => { cleanup(); configureWorkflowPlatformRuntime({}) })

function Field({ initial = '' }: { initial?: string }) {
  const [value, setValue] = useState(initial)
  return <DirectoryUserField label="Assignee" value={value} placeholder="${approverUser}" readOnly={false}
    onChange={setValue} onSelect={selected => setValue(selected.id)} />
}

it('shows the picker name immediately even if the subsequent directory lookup fails', async () => {
  fetcher.mockImplementation(async path => path.includes('/users?')
    ? response({ provider: 'entra', page: 0, size: 10, totalElements: 1, items: [user] })
    : response({ code: 'DIRECTORY_UNAVAILABLE', message: 'Directory unavailable' }, 503))
  render(<Field />)
  fireEvent.click(screen.getByRole('button', { name: 'Browse users for Assignee' }))
  fireEvent.click(await screen.findByRole('button', { name: 'Select Directory Approver' }))
  expect(screen.getByRole('textbox', { name: 'Assignee' })).toHaveValue(user.name)
  await waitFor(() => expect(fetcher).toHaveBeenCalledTimes(2))
  expect(screen.getByRole('textbox', { name: 'Assignee' })).toHaveValue(user.name)
  expect(screen.getByRole('textbox', { name: 'Assignee' })).toHaveAttribute('title', id)
})

it('clears a fixed selection before entering an expression, without saving the display name', async () => {
  fetcher.mockResolvedValue(response(user))
  render(<Field initial={id} />)
  const field = screen.getByRole('textbox', { name: 'Assignee' })
  await waitFor(() => expect(field).toHaveValue(user.name))
  expect(field).toHaveAttribute('readonly')
  fireEvent.change(field, { target: { value: 'Another display name' } })
  expect(field).toHaveAttribute('title', id)
  const clear = screen.getByRole('button', { name: 'Clear selection for Assignee' })
  expect(clear).toHaveAttribute('type', 'button')
  fireEvent.click(clear)
  expect(field).toHaveValue('')
  expect(field).toHaveFocus()
  expect(field).not.toHaveAttribute('readonly')
  fireEvent.change(field, { target: { value: '${approverUser}' } })
  expect(field).toHaveValue('${approverUser}')
  expect(field).not.toHaveAttribute('title')
  expect(fetcher).toHaveBeenCalledTimes(1)
})

it('ignores a late lookup after the stored assignee changes', async () => {
  let finishOld!: (value: Response) => void
  fetcher.mockImplementation(path => path.endsWith(id)
    ? new Promise(resolve => { finishOld = resolve })
    : Promise.resolve(response({ ...user, id: otherId, name: 'Replacement Approver' })))
  const onChange = vi.fn()
  const props = { label: 'Assignee', placeholder: '${approverUser}', readOnly: false, onChange, onSelect: vi.fn() }
  const view = render(<DirectoryUserField {...props} value={id} />)
  await waitFor(() => expect(fetcher).toHaveBeenCalledTimes(1))
  view.rerender(<DirectoryUserField {...props} value={otherId} />)
  await waitFor(() => expect(screen.getByRole('textbox', { name: 'Assignee' })).toHaveValue('Replacement Approver'))
  await act(async () => finishOld(response(user)))
  expect(screen.getByRole('textbox', { name: 'Assignee' })).toHaveValue('Replacement Approver')
  expect(screen.getByRole('textbox', { name: 'Assignee' })).toHaveAttribute('title', otherId)
  expect(onChange).not.toHaveBeenCalled()
})

it('retains the saved identity and allows replacement when its directory name is unavailable', async () => {
  fetcher.mockResolvedValue(response({ code: 'DIRECTORY_USER_UNAVAILABLE', message: 'User unavailable' }, 404))
  const onChange = vi.fn()
  render(<DirectoryUserField label="Assignee" value={id} placeholder="${approverUser}" readOnly={false}
    onChange={onChange} onSelect={vi.fn()} />)
  await waitFor(() => expect(screen.getByRole('textbox', { name: 'Assignee' })).toHaveValue(id))
  expect(screen.getByRole('button', { name: 'Browse users for Assignee' })).toBeEnabled()
  expect(screen.getByRole('button', { name: 'Clear selection for Assignee' })).toBeEnabled()
  expect(screen.queryByText('User unavailable')).not.toBeInTheDocument()
  expect(onChange).not.toHaveBeenCalled()
})

it.each(['${approverUser}', 'local-alice', 'approver@example.test'])('keeps %s editable without a directory lookup', value => {
  render(<Field initial={value} />)
  const field = screen.getByRole('textbox', { name: 'Assignee' })
  expect(field).toHaveValue(value)
  expect(field).not.toHaveAttribute('readonly')
  expect(screen.queryByRole('button', { name: 'Clear selection for Assignee' })).not.toBeInTheDocument()
  expect(fetcher).not.toHaveBeenCalled()
})
