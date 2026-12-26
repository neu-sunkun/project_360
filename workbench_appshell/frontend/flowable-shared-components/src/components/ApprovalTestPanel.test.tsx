import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react'
import { afterEach, describe, expect, it, vi } from 'vitest'
import type { WorkflowTask } from '../api/types'
import { ApprovalTestPanel } from './ApprovalTestPanel'

const api = vi.hoisted(() => ({ claimTask: vi.fn(), completeTask: vi.fn() }))
vi.mock('../api/client', () => ({ api }))

const task: WorkflowTask = {
  id: 'task-1', name: 'Manager Approval', taskDefinitionKey: 'approvalTask',
  processInstanceId: 'process-1', processDefinitionId: 'definition-1',
  candidateGroups: ['MANAGERS'], createdAt: '2026-09-15T00:00:00Z', priority: 50,
}

afterEach(() => {
  cleanup()
  vi.clearAllMocks()
})

describe('approval test panel', () => {
  it('uses the Cases message for an uncertain action without exposing engine diagnostics', async () => {
    api.completeTask.mockRejectedValueOnce(new Error('FlowableException: private details'))
    const onChanged = vi.fn()
    render(<ApprovalTestPanel tasks={[{ ...task, assignee: 'manager.test', canApprove: true }]} onChanged={onChanged}
      allowTestClaim={false} errorMessage="Please refresh the case status before taking further action." />)
    fireEvent.click(screen.getByRole('button', { name: 'Approve' }))
    expect(await screen.findByRole('alert')).toHaveTextContent('Please refresh the case status before taking further action.')
    expect(screen.queryByText(/FlowableException|private details/)).not.toBeInTheDocument()
    expect(onChanged).not.toHaveBeenCalled()
  })

  it('claims an unassigned task for the entered test user', async () => {
    api.claimTask.mockResolvedValue({ ...task, assignee: 'manager.test', canApprove: true })
    const onChanged = vi.fn()
    render(<ApprovalTestPanel tasks={[task]} onChanged={onChanged} />)

    fireEvent.change(screen.getByLabelText('Test user'), { target: { value: 'manager.test' } })
    fireEvent.click(screen.getByRole('button', { name: 'Claim task' }))

    await waitFor(() => expect(api.claimTask).toHaveBeenCalledWith('task-1', 'manager.test'))
    expect(onChanged).toHaveBeenCalled()
  })

  it('completes an assigned approval with auditable outcome variables', async () => {
    api.completeTask.mockResolvedValue(undefined)
    const onChanged = vi.fn()
    render(<ApprovalTestPanel tasks={[{ ...task, assignee: 'manager.test', canApprove: true }]} onChanged={onChanged} />)

    fireEvent.change(screen.getByLabelText('Approval comment'), { target: { value: 'Limit checked' } })
    fireEvent.click(screen.getByRole('button', { name: 'Approve' }))

    await waitFor(() => expect(api.completeTask).toHaveBeenCalledWith('task-1', {
      approved: true,
      approvalComment: 'Limit checked',
      approvedBy: 'manager.test',
    }))
    expect(onChanged).toHaveBeenCalled()
  })

  it('rejects an assigned task with rejection variables and semantic button styles', async () => {
    api.completeTask.mockResolvedValue(undefined)
    const onChanged = vi.fn()
    render(<ApprovalTestPanel tasks={[{ ...task, assignee: 'manager.test', canApprove: true }]} onChanged={onChanged} allowTestClaim={false} />)

    const reject = screen.getByRole('button', { name: 'Reject' })
    const approve = screen.getByRole('button', { name: 'Approve' })
    expect(reject).toHaveClass('reject-button')
    expect(approve).toHaveClass('approve-button')
    fireEvent.change(screen.getByLabelText('Approval comment'), { target: { value: 'Policy not met' } })
    fireEvent.click(reject)

    await waitFor(() => expect(api.completeTask).toHaveBeenCalledWith('task-1', {
      approved: false,
      approvalComment: 'Policy not met',
      approvedBy: 'manager.test',
    }))
    expect(onChanged).toHaveBeenCalled()
  })

  it('does not allow an unclaimed group task to be completed', () => {
    render(<ApprovalTestPanel tasks={[task]} onChanged={vi.fn()} />)
    expect(screen.getByRole('button', { name: 'Approve' })).toBeDisabled()
    expect(screen.getByRole('button', { name: 'Reject' })).toBeDisabled()
  })

  it('does not ask for an approver identity on a case approval', () => {
    render(<ApprovalTestPanel tasks={[task]} onChanged={vi.fn()} allowTestClaim={false} />)

    expect(screen.queryByLabelText('Test user')).not.toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Claim task' })).not.toBeInTheDocument()
    expect(screen.getByText('Waiting for the assignee')).toBeInTheDocument()
    expect(screen.queryByText(/Direct action is unavailable/)).not.toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Approve' })).not.toBeInTheDocument()
  })
})

for (const [action, label] of [['COMPLETE', 'Complete work'], ['REVIEW', 'Review'], ['ACKNOWLEDGE', 'Acknowledge'], ['SUBMIT_INFORMATION', 'Submit information']]) {
  it(`completes ${action} without approval variables`, async () => {
    api.completeTask.mockResolvedValue(undefined)
    render(<ApprovalTestPanel tasks={[{ ...task, assignee: 'worker', completionAction: action }]} onChanged={vi.fn()} />)
    expect(screen.queryByRole('button', { name: 'Approve' })).not.toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Reject' })).not.toBeInTheDocument()
    if (action === 'SUBMIT_INFORMATION') fireEvent.change(screen.getByLabelText('Information'), { target: { value: 'Updated details' } })
    fireEvent.click(screen.getByRole('button', { name: label }))
    await waitFor(() => expect(api.completeTask).toHaveBeenCalledWith('task-1', expect.objectContaining({ taskAction: action })))
    expect(api.completeTask.mock.calls[0][1]).not.toHaveProperty('approved')
  })
}

for (const action of ['COMPLETE', 'REVIEW', 'ACKNOWLEDGE', 'SUBMIT_INFORMATION']) {
  it.each([true, false, undefined])(`honors canComplete=%s for ${action}`, (canComplete) => {
    render(<ApprovalTestPanel tasks={[{ ...task, assignee: 'worker', completionAction: action, canComplete }]} onChanged={vi.fn()} allowTestClaim={false} />)
    expect(screen.queryAllByRole('button')).toHaveLength(canComplete === false ? 0 : 1)
    if (canComplete === false) expect(screen.getByText(/Assigned to/)).toBeInTheDocument()
  })
}
it.each([true, false, undefined])('honors case canApprove=%s', (canApprove) => {
  render(<ApprovalTestPanel tasks={[{ ...task, assignee: 'worker', canApprove }]} onChanged={vi.fn()} allowTestClaim={false} />)
  expect(screen.queryAllByRole('button')).toHaveLength(canApprove === true ? 2 : 0)
})
it('allows an authorized unassigned candidate to complete', () => {
  render(<ApprovalTestPanel tasks={[{ ...task, completionAction: 'COMPLETE', canComplete: true }]} onChanged={vi.fn()} allowTestClaim={false} />)
  expect(screen.getByRole('button', { name: 'Complete work' })).toBeEnabled()
})
it.each(['TASK_NOT_ASSIGNEE', 'TASK_NOT_CANDIDATE', 'TASK_SELF_APPROVAL_FORBIDDEN', 'TASK_CLAIM_FOR_OTHER_FORBIDDEN', 'TASK_REASSIGN_FORBIDDEN'])('refreshes and shows safe 403 message for %s', async (code) => {
  api.completeTask.mockRejectedValueOnce(Object.assign(new Error('You may no longer complete this task.'), { code, status: 403 }))
  const onChanged = vi.fn()
  render(<ApprovalTestPanel tasks={[{ ...task, assignee: 'worker', completionAction: 'COMPLETE', canComplete: true }]} onChanged={onChanged} allowTestClaim={false} errorMessage="Generic failure" />)
  fireEvent.click(screen.getByRole('button', { name: 'Complete work' }))
  expect(await screen.findByRole('alert')).toHaveTextContent('You may no longer complete this task.')
  await waitFor(() => expect(onChanged).toHaveBeenCalledOnce())
  await waitFor(() => expect(screen.getByRole('button', { name: 'Complete work' })).toBeEnabled())
})

it('reports denial before refresh and retains it after the card disappears without a parent callback', async () => {
  api.completeTask.mockRejectedValueOnce(Object.assign(new Error('You cannot complete this task.'), { code: 'TASK_NOT_ASSIGNEE', status: 403 }))
  const onChanged = vi.fn(async () => {
    view.rerender(<ApprovalTestPanel tasks={[]} onChanged={onChanged} allowTestClaim={false} />)
  })
  const view = render(<ApprovalTestPanel tasks={[{ ...task, assignee: 'worker', completionAction: 'COMPLETE', canComplete: true }]} onChanged={onChanged} allowTestClaim={false} />)
  fireEvent.click(screen.getByRole('button', { name: 'Complete work' }))
  await waitFor(() => expect(onChanged).toHaveBeenCalledOnce())
  expect(await screen.findByRole('alert')).toHaveTextContent('You cannot complete this task.')
  expect(screen.queryByRole('button', { name: 'Complete work' })).not.toBeInTheDocument()
})
