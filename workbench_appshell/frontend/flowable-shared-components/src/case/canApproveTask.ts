import type { WorkflowTask } from '../api/types'

/** Hide approval controls unless the server identifies this viewer as the assigned approver. */
export function canApproveTask(task: WorkflowTask): boolean {
  if (task.externalApplication) return false
  if (!task.assignee) return false
  return task.groupVoting ? task.groupVoting.canVote === true : task.canApprove === true
}
