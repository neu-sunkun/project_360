import { describe, expect, it } from 'vitest'
import type { WorkflowTask } from '../api/types'
import { canApproveTask } from './canApproveTask'

const task: WorkflowTask = { id: 'task', name: 'Approval', assignee: 'assigned-user', taskDefinitionKey: 'approval',
  processInstanceId: 'process', processDefinitionId: 'definition', candidateGroups: [], priority: 50, createdAt: '' }
describe('case approval action visibility', () => {
  it.each([false, undefined])('hides ordinary approval without the server hint: %s', canApprove => {
    expect(canApproveTask({ ...task, canApprove })).toBe(false)
  })
  it('shows an assigned ordinary approval only with the server hint', () => {
    expect(canApproveTask({ ...task, canApprove: true })).toBe(true)
    expect(canApproveTask({ ...task, assignee: undefined, canApprove: true })).toBe(false)
  })
  it('uses the existing group-voter hint without granting a supervisor override', () => {
    const groupVoting = { stageId: 'stage', status: 'PENDING', approvalsRequired: 2, rejectionsRequired: 1,
      approvals: 0, rejections: 0, canVote: true, canChangeGroup: true }
    expect(canApproveTask({ ...task, groupVoting })).toBe(true)
    expect(canApproveTask({ ...task, canApprove: true, groupVoting: { ...groupVoting, canVote: false } })).toBe(false)
    expect(canApproveTask({ ...task, externalApplication: 'PIF', groupVoting })).toBe(false)
  })
  it('hides external approvals even with a stale approval capability', () => {
    expect(canApproveTask({ ...task, externalApplication: 'PIF', canApprove: true })).toBe(false)
  })
})
