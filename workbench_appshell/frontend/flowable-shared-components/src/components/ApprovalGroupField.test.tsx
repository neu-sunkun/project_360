import { useState } from 'react'
import { cleanup, fireEvent, render, screen } from '@testing-library/react'
import { afterEach, expect, it, vi } from 'vitest'
import { ApprovalGroupField } from './ApprovalGroupField'
import { configureWorkflowPlatformRuntime } from '../platform/runtime'

afterEach(() => { cleanup(); configureWorkflowPlatformRuntime({}) })

const groupId = 'rbac-20000000-0000-4000-8000-000000000001'
function ThresholdEditor() {
  const [values, setValues] = useState({ approvalsRequired: '2', rejectionsRequired: '1' })
  return <ApprovalGroupField value={groupId} readOnly={false} onChange={vi.fn()}
    thresholds={{ approvals: values.approvalsRequired, rejections: values.rejectionsRequired,
      onChange: (field, value) => setValues(current => ({ ...current, [field]: value })) }} />
}

it('validates both thresholds against selected membership even outside the current catalogue page', async () => {
  configureWorkflowPlatformRuntime({ workflowApiBasePath: '/workflow', fetcher: async (url: string) => {
    if (url.endsWith('/approval-groups')) return new Response('[]')
    if (url.endsWith('/approval-groups/' + groupId)) return new Response(JSON.stringify({ id: groupId, name: 'Finance approvers', memberCount: 2 }))
    throw new Error('Unexpected fixture request')
  } })
  render(<ThresholdEditor />)
  await screen.findByText('Selected group: 2 members. Each threshold must be from 1 to 2.')
  const approvals = screen.getByRole('spinbutton', { name: 'Approvals required' })
  const rejections = screen.getByRole('spinbutton', { name: 'Rejections required' })
  expect(approvals).toHaveAttribute('max', '2')
  expect(approvals).toHaveAttribute('aria-invalid', 'false')
  for (const [input, label] of [[approvals, 'Approvals'], [rejections, 'Rejections']] as const) {
    fireEvent.change(input, { target: { value: '3' } })
    expect(input).toHaveAttribute('aria-invalid', 'true')
    expect(screen.getByText(`${label} required cannot exceed the selected group's 2 members.`)).toBeInTheDocument()
    fireEvent.change(input, { target: { value: '1' } })
    expect(input).toHaveAttribute('aria-invalid', 'false')
    fireEvent.change(input, { target: { value: '1.5' } })
    expect(input).toHaveAttribute('aria-invalid', 'true')
    fireEvent.change(input, { target: { value: '1' } })
  }
})

it.each(['local-approval-test', 'rbac-10000000-0000-4000-8000-000000000001'])(
  'preserves the saved reference %s while offering the local catalogue for changes', async saved => {
    const id = 'rbac-20000000-0000-4000-8000-000000000001'
    const fetcher = vi.fn(async (_url: string) => new Response(JSON.stringify([
      { id, name: 'Finance approvers', memberCount: 3, members: [] },
    ])))
    configureWorkflowPlatformRuntime({ fetcher, workflowApiBasePath: '/workflow' })
    const changed = vi.fn()
    render(<ApprovalGroupField value={saved} readOnly={false} onChange={changed} />)
    await screen.findByRole('option', { name: 'Finance approvers (3 members)' })
    expect(screen.getByRole('combobox', { name: 'Approval group' })).toHaveValue(saved)
    expect(screen.getByRole('option', { name: saved })).toHaveValue(saved)
    expect(screen.getByRole('textbox', { name: 'Search local approval groups' })).toBeInTheDocument()
    fireEvent.change(screen.getByRole('combobox'), { target: { value: id } })
    expect(changed).toHaveBeenCalledWith(id)
    expect(fetcher.mock.calls[0]?.[0]).toBe('/workflow/approval-groups')
  },
)

it('explains the empty local catalogue without clearing an existing reference', async () => {
  configureWorkflowPlatformRuntime({ fetcher: async () => new Response('[]'), workflowApiBasePath: '/workflow' })
  const changed = vi.fn()
  render(<ApprovalGroupField value="local-approval-test" readOnly={false} onChange={changed} />)
  expect(await screen.findByText('No active local approval groups match this search.')).toBeInTheDocument()
  expect(screen.getByText(/managed in Access Rights/)).toBeInTheDocument()
  expect(screen.getByRole('combobox')).toHaveValue('local-approval-test')
  expect(changed).not.toHaveBeenCalled()
})
