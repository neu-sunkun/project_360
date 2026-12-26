import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { CaseApprovalProgress } from './CaseApprovalProgress'
import { ApprovalGroupField } from './ApprovalGroupField'
import { ApprovalTestPanel } from './ApprovalTestPanel'
import { api } from '../api/client'
import type { GroupVotingStage, WorkflowTask } from '../api/types'

afterEach(() => { cleanup(); vi.restoreAllMocks() })
const stage: GroupVotingStage = { id: 'stage', processInstanceId: 'process', activityId: 'finance', name: 'Finance',
  groupName: 'Fixture group', status: 'PENDING', approvalsRequired: 2, rejectionsRequired: 2, approvals: 1, rejections: 1,
  members: [{ userId: 'person-a', name: 'Fixture A', taskId: 'vote-a', approved: true },
    { userId: 'person-b', name: 'Fixture B', taskId: 'vote-b', approved: false },
    { userId: 'person-c', name: 'Fixture C', taskId: 'vote-c' }] }
const task: WorkflowTask = { id: 'vote-c', processInstanceId: 'process', taskDefinitionKey: 'finance', processDefinitionId: 'definition',
  name: 'Finance', assignee: 'person-c', candidateGroups: [], createdAt: '', priority: 50,
  groupVoting: { stageId: 'stage', status: 'PENDING', approvalsRequired: 2, rejectionsRequired: 2, approvals: 1, rejections: 1, canVote: false } }
describe('group voting', () => {
  it('loads the locally configured group into the selector', async () => {
    vi.spyOn(api, 'approvalGroups').mockResolvedValue([{ id: 'local-fixture', name: 'Fixture group', members: ['a', 'b'] }])
    const change = vi.fn()
    render(<ApprovalGroupField value="" readOnly={false} onChange={change} />)
    await screen.findByRole('option', { name: 'Fixture group (2 members)' })
    fireEvent.change(screen.getByLabelText('Approval group'), { target: { value: 'local-fixture' } })
    expect(change).toHaveBeenCalledWith('local-fixture')
  })
  it('counts the threshold rather than the population and keeps a partial rejection pending', () => {
    render(<CaseApprovalProgress tasks={[task]} events={[]} caseStatus="PENDING_APPROVAL" groupStages={[stage]} />)
    expect(screen.getByText('Required approvals').previousSibling).toHaveTextContent('2')
    expect(screen.getByText('Approved').previousSibling).toHaveTextContent('1')
    expect(screen.getByText('Pending').previousSibling).toHaveTextContent('1')
    expect(screen.getByText(/Approval in progress/)).toBeInTheDocument()
    expect(screen.getByText('Fixture C: Awaiting approval')).toBeInTheDocument()
  })
  it('shows canceled outstanding votes after the stage is decided', () => {
    render(<CaseApprovalProgress tasks={[]} events={[]} caseStatus="COMPLETED" groupStages={[{ ...stage, status: 'APPROVED', approvals: 2 }]} />)
    expect(screen.getByText('Pending').previousSibling).toHaveTextContent('0')
    expect(screen.getByText('Fixture C: No longer required')).toBeInTheDocument()
  })
  it('disables actions and test claiming for a viewer who is not the voter', async () => {
    const complete = vi.spyOn(api, 'completeTask')
    render(<ApprovalTestPanel tasks={[task]} onChanged={() => {}} />)
    await waitFor(() => expect(screen.getByRole('button', { name: 'Approve' })).toBeDisabled())
    expect(screen.getByRole('button', { name: 'Reject' })).toBeDisabled()
    expect(screen.queryByRole('button', { name: 'Claim task' })).not.toBeInTheDocument()
    expect(complete).not.toHaveBeenCalled()
  })
})
