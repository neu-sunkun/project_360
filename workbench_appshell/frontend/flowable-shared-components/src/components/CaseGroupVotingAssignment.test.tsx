import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { CaseTaskAssignee } from './CaseTaskAssignee'
import { configureWorkflowPlatformRuntime } from '../platform/runtime'
import type { WorkflowTask } from '../api/types'

const groups = [
  { id: 'local-original', name: 'Original approval group', members: ['one', 'creator'] },
  { id: 'local-replacement', name: 'Replacement approval group', members: ['one', 'two', 'creator'] },
]
const task: WorkflowTask = {
  id: 'paused-task', name: 'Finance approval', taskDefinitionKey: 'finance', processInstanceId: 'process',
  processDefinitionId: 'definition', candidateGroups: [], priority: 50, createdAt: '', completionAction: 'APPROVAL',
  groupVoting: { stageId: 'stage', status: 'BLOCKED', approvalsRequired: 2, rejectionsRequired: 1,
    approvals: 0, rejections: 0, groupId: 'local-original', groupName: 'Original approval group',
    blockedReason: 'Insufficient eligible voters', canVote: false, canChangeGroup: true },
}
let result: { status: number; message?: string; code?: string }
const fetcher = vi.fn(async (url: string, init?: RequestInit) => {
  if (url.endsWith('/approval-groups')) return new Response(JSON.stringify(groups))
  if (url.endsWith('/approval-group') && init?.method === 'PUT') {
    if (result.status === 204) return new Response(null, { status: 204 })
    return new Response(JSON.stringify(result), { status: result.status })
  }
  throw new Error(`Unexpected fixture request: ${url}`)
})
beforeEach(() => {
  result = { status: 204 }
  fetcher.mockClear()
  configureWorkflowPlatformRuntime({ fetcher, workflowApiBasePath: '/workflow' })
})
afterEach(() => { cleanup(); configureWorkflowPlatformRuntime({}); vi.restoreAllMocks() })

async function edit() {
  fireEvent.click(screen.getByRole('button', { name: 'Change approval group' }))
  await screen.findByRole('option', { name: 'Replacement approval group (3 members)' })
  fireEvent.change(screen.getByRole('combobox', { name: 'Approval group' }), { target: { value: 'local-replacement' } })
  fireEvent.change(screen.getByRole('textbox', { name: 'Reason for changing the group' }), { target: { value: '  Correct eligible membership  ' } })
}
describe('paused approval-group recovery', () => {
  it('retains a saved group outside local choices until the user explicitly selects a replacement', async () => {
    const existing = 'rbac-10000000-0000-4000-8000-000000000001'
    const changed = vi.fn()
    render(<CaseTaskAssignee task={{ ...task, groupVoting: { ...task.groupVoting!, groupId: existing, groupName: 'Saved Entra group' } }} onChanged={changed} />)
    fireEvent.click(screen.getByRole('button', { name: 'Change approval group' }))
    await screen.findByRole('option', { name: 'Replacement approval group (3 members)' })
    expect(screen.getByRole('searchbox', { name: 'Search local approval groups' })).toBeInTheDocument()
    expect(screen.getByRole('combobox')).toHaveValue(existing)
    expect(screen.getByRole('option', { name: 'Saved Entra group (current selection)' })).toBeDisabled()
    expect(screen.getByRole('button', { name: 'Change group and resume voting' })).toBeDisabled()
    expect(changed).not.toHaveBeenCalled()
  })
  it('shows the saved group and paused reason instead of an unselected individual assignee', () => {
    render(<CaseTaskAssignee task={task} onChanged={vi.fn()} />)
    expect(screen.getByText('Approval group - Original approval group')).toBeInTheDocument()
    expect(screen.getByRole('status')).toHaveTextContent('Insufficient eligible voters')
    expect(screen.queryByRole('combobox')).not.toBeInTheDocument()
    expect(screen.queryByText('Not selected')).not.toBeInTheDocument()
    expect(fetcher).not.toHaveBeenCalled()
  })
  it.each([false, undefined])('requires the explicit server capability: %s', canChangeGroup => {
    render(<CaseTaskAssignee task={{ ...task, groupVoting: { ...task.groupVoting!, canChangeGroup } }} onChanged={vi.fn()} />)
    expect(screen.queryByRole('button', { name: 'Change approval group' })).not.toBeInTheDocument()
    expect(fetcher).not.toHaveBeenCalled()
  })
  it('does not expose group replacement for an active voting stage', () => {
    render(<CaseTaskAssignee task={{ ...task, groupVoting: { ...task.groupVoting!, status: 'PENDING' } }} onChanged={vi.fn()} />)
    expect(screen.queryByRole('button')).not.toBeInTheDocument()
  })
  it('loads groups on demand and submits the stage, selected group and trimmed audit reason', async () => {
    const changed = vi.fn()
    render(<CaseTaskAssignee task={task} onChanged={changed} />)
    fireEvent.click(screen.getByRole('button', { name: 'Change approval group' }))
    await screen.findByRole('option', { name: 'Replacement approval group (3 members)' })
    const save = screen.getByRole('button', { name: 'Change group and resume voting' })
    expect(save).toBeDisabled()
    fireEvent.change(screen.getByRole('combobox'), { target: { value: 'local-replacement' } })
    fireEvent.change(screen.getByRole('textbox'), { target: { value: '  Correct eligible membership  ' } })
    fireEvent.click(save)
    await waitFor(() => expect(changed).toHaveBeenCalledOnce())
    const command = fetcher.mock.calls.find(([, init]) => init?.method === 'PUT')
    expect(command?.[0]).toBe('/workflow/tasks/paused-task/approval-group')
    expect(JSON.parse(command?.[1]?.body as string)).toEqual({ stageId: 'stage', groupId: 'local-replacement', reason: 'Correct eligible membership' })
    await waitFor(() => expect(screen.queryByRole('textbox')).not.toBeInTheDocument())
  })
  it('keeps the selected group and reason when eligibility is rejected', async () => {
    result = { status: 409, code: 'GROUP_VOTING_GROUP_INELIGIBLE', message: 'Insufficient eligible voters after excluding the case creator' }
    const changed = vi.fn()
    render(<CaseTaskAssignee task={task} onChanged={changed} />)
    await edit()
    fireEvent.click(screen.getByRole('button', { name: 'Change group and resume voting' }))
    expect(await screen.findByRole('alert')).toHaveTextContent(result.message!)
    expect(screen.getByRole('combobox')).toHaveValue('local-replacement')
    expect(changed).not.toHaveBeenCalled()
  })
  it('handles an older backend or a technical failure without showing implementation details', async () => {
    result = { status: 404, code: 'INTERNAL_ERROR', message: 'Private database or engine details' }
    render(<CaseTaskAssignee task={task} onChanged={vi.fn()} />)
    await edit()
    fireEvent.click(screen.getByRole('button', { name: 'Change group and resume voting' }))
    expect(await screen.findByRole('alert')).toHaveTextContent('Refresh the case')
    expect(screen.queryByText(/Private database/)).not.toBeInTheDocument()
  })
  it('shows the server refusal inline when there is no page denial handler', async () => {
    result = { status: 403, code: 'CASE_HANDLED_EXTERNALLY', message: 'Handled in PIF. Act from there.' }
    render(<CaseTaskAssignee task={task} onChanged={vi.fn()} />)
    await edit()
    fireEvent.click(screen.getByRole('button', { name: 'Change group and resume voting' }))
    expect(await screen.findByRole('alert')).toHaveTextContent('Handled in PIF. Act from there.')
  })
  it('cancels without publishing a change', async () => {
    render(<CaseTaskAssignee task={task} onChanged={vi.fn()} />)
    await edit()
    fireEvent.click(screen.getByRole('button', { name: 'Cancel' }))
    expect(screen.queryByRole('textbox')).not.toBeInTheDocument()
    expect(fetcher.mock.calls.some(([, init]) => init?.method === 'PUT')).toBe(false)
  })
})
