import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react'
import { afterEach, describe, expect, it, vi } from 'vitest'
import type { WorkflowTask } from '../api/types'
import { CaseTaskAssignee } from './CaseTaskAssignee'
const api = vi.hoisted(() => ({ listDirectoryUsers: async () => ({ provider: 'local', page: 0, size: 100, totalElements: 6,
    items: ['Alice Tan', 'Bob Lim', 'Charlie Wong', 'Dana Lee', 'Evelyn Goh', 'Frank Chen'].map(name => ({
      id: 'local-' + name.split(' ')[0].toLowerCase(), name, email: name.split(' ')[0].toLowerCase() + '@example.com', enabled: true })) }),
  assignTask: vi.fn() }))
vi.mock('../api/client', () => ({ api }))
afterEach(() => { cleanup(); vi.resetAllMocks() })
const task: WorkflowTask = { id: 'task-1', name: 'Prepare case', taskDefinitionKey: 'prepare',
  processInstanceId: 'child-1', processDefinitionId: 'definition-1', assignee: 'local-alice',
  candidateGroups: [], priority: 50, createdAt: '2026-10-01T00:00:00Z', completionAction: 'COMPLETE', canReassign: true }
describe('case task assignees', () => {
  it('uses the Cases message instead of technical assignment errors when configured', async () => {
    api.assignTask.mockRejectedValue(new Error('FlowableException: private details'))
    const onChanged = vi.fn()
    render(<CaseTaskAssignee task={task} onChanged={onChanged} errorMessage="Please refresh the case status to confirm the assignee." />)
    await waitFor(() => expect(screen.getByRole('combobox')).toBeEnabled())
    fireEvent.change(screen.getByRole('combobox'), { target: { value: 'local-bob' } })
    fireEvent.click(screen.getByRole('button', { name: 'Save assignee' }))
    expect(await screen.findByRole('alert')).toHaveTextContent('Please refresh the case status to confirm the assignee.')
    expect(screen.queryByText(/FlowableException|private details/)).not.toBeInTheDocument()
    expect(onChanged).not.toHaveBeenCalled()
  })

  it.each(['COMPLETE', 'SUBMIT_INFORMATION', 'REVIEW', 'ACKNOWLEDGE', 'APPROVAL'])('saves assignment for %s and refreshes when canReassign is true', async (completionAction) => {
    const onChanged = vi.fn()
    api.assignTask.mockResolvedValue({ ...task, assignee: 'local-bob' })
    render(<CaseTaskAssignee task={{ ...task, completionAction }} onChanged={onChanged} />)
    await waitFor(() => expect(screen.getByRole('combobox')).toBeEnabled())
    expect(screen.getByRole('option', { name: 'Alice Tan' })).toBeInTheDocument()
    expect(screen.getByRole('option', { name: 'Frank Chen' })).toBeInTheDocument()
    expect(screen.queryByText(/Selected by the workflow/)).not.toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Save assignee' })).toBeDisabled()
    await screen.findByRole('option', { name: 'Bob Lim' })
    fireEvent.change(screen.getByRole('combobox'), { target: { value: 'local-bob' } })
    fireEvent.click(screen.getByRole('button', { name: 'Save assignee' }))
    await waitFor(() => expect(api.assignTask).toHaveBeenCalledWith('task-1', 'local-bob'))
    expect(onChanged).toHaveBeenCalledOnce()
    expect(await screen.findByRole('status')).toHaveTextContent('Assignee saved')
  })
  it.each(['APPROVAL', undefined])('keeps explicit/legacy approval read-only without reassignment capability: %s', (completionAction) => {
    render(<CaseTaskAssignee task={{ ...task, completionAction, canReassign: undefined }} onChanged={vi.fn()} />)
    expect(screen.getByRole('combobox', { name: 'Approver - Prepare case' })).toBeDisabled()
    expect(screen.getByRole('combobox')).toHaveValue('local-alice')
    expect(screen.queryByRole('button')).not.toBeInTheDocument()
  })
  it('shows candidate-group approval without allowing assignment', () => {
    render(<CaseTaskAssignee task={{ ...task, assignee: undefined, completionAction: 'APPROVAL', canReassign: false, candidateGroups: ['MANAGERS'] }} onChanged={vi.fn()} />)
    expect(screen.getByRole('combobox')).toBeDisabled()
    expect(screen.getByRole('option', { name: 'Not selected' })).toBeInTheDocument()
    expect(screen.getByText(/Candidate groups: MANAGERS/)).toBeInTheDocument()
  })
  it('retains the entered assignee on failure without refreshing', async () => {
    api.assignTask.mockRejectedValue(new Error('Task is no longer active'))
    const onChanged = vi.fn()
    render(<CaseTaskAssignee task={{ ...task, assignee: undefined }} onChanged={onChanged} />)
    await screen.findByRole('option', { name: 'Bob Lim' })
    fireEvent.change(screen.getByRole('combobox'), { target: { value: 'local-bob' } })
    fireEvent.click(screen.getByRole('button', { name: 'Save assignee' }))
    expect(await screen.findByRole('alert')).toHaveTextContent('Task is no longer active')
    expect(screen.getByRole('combobox')).toHaveValue('local-bob')
    expect(onChanged).not.toHaveBeenCalled()
    await waitFor(() => expect(screen.getByRole('combobox')).toBeEnabled())
  })
  it('disables blank saves and follows changes to the current task', async () => {
    const { rerender } = render(<CaseTaskAssignee task={task} onChanged={vi.fn()} />)
    await screen.findByRole('option', { name: 'Bob Lim' })
    fireEvent.change(screen.getByRole('combobox'), { target: { value: '' } })
    expect(screen.getByRole('button', { name: 'Save assignee' })).toBeDisabled()
    rerender(<CaseTaskAssignee task={{ ...task, id: 'next-task', assignee: 'charlie' }} onChanged={vi.fn()} />)
    expect(screen.getByRole('combobox')).toHaveValue('charlie')
  })
  it('preserves a workflow-selected identity outside the test-user catalogue', () => {
    render(<CaseTaskAssignee task={{ ...task, assignee: 'real.approver@company.example', completionAction: 'APPROVAL', canReassign: false }} onChanged={vi.fn()} />)
    expect(screen.getByRole('combobox')).toBeDisabled()
    expect(screen.getByRole('combobox')).toHaveValue('real.approver@company.example')
    expect(screen.getByRole('option', { name: 'real.approver@company.example' })).toBeInTheDocument()
    expect(screen.queryByText(/Selected by the workflow/)).not.toBeInTheDocument()
  })

})

it.each([false, undefined])('keeps reassignment read-only when canReassign=%s', (canReassign) => {
  render(<CaseTaskAssignee task={{ ...task, canReassign }} onChanged={vi.fn()} />)
  expect(screen.getByRole('combobox')).toBeDisabled()
  expect(screen.queryByRole('button', { name: 'Save assignee' })).not.toBeInTheDocument()
  expect(screen.queryByRole('button', { name: 'Browse users' })).not.toBeInTheDocument()
})
it('refreshes reassignment permission on a recognized 403 and shows the message', async () => {
  api.assignTask.mockRejectedValueOnce(Object.assign(new Error('Only the assignee or a supervisor may reassign this task.'), { status: 403, code: 'TASK_REASSIGN_FORBIDDEN' }))
  const onChanged = vi.fn()
  render(<CaseTaskAssignee task={task} onChanged={onChanged} errorMessage="Generic failure" />)
  await screen.findByRole('option', { name: 'Bob Lim' })
  fireEvent.change(screen.getByRole('combobox'), { target: { value: 'local-bob' } })
  fireEvent.click(screen.getByRole('button', { name: 'Save assignee' }))
  expect(await screen.findByRole('alert')).toHaveTextContent('Only the assignee or a supervisor may reassign this task.')
  await waitFor(() => expect(onChanged).toHaveBeenCalledOnce())
  await waitFor(() => expect(screen.getByRole('combobox')).toBeEnabled())
})
