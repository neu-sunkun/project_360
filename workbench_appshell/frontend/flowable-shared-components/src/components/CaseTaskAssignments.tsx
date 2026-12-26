import type { WorkflowTask } from '../api/types'
import { CaseGroupVotingAssignment } from './CaseGroupVotingAssignment'
import { CaseTaskAssignee } from './CaseTaskAssignee'
import { DirectoryUserNames } from './DirectoryUserName'

type Props = Readonly<{
  tasks: readonly WorkflowTask[]
  onChanged(): Promise<void> | void
  onActionDenied?(message: string): void
  compact?: boolean
  errorMessage?: string
  directoryErrorMessage?: string
}>

/** Consolidate display by voting invocation, without changing the underlying individual tasks. */
export function CaseTaskAssignments({ tasks, ...props }: Props) {
  const assignments = new Map<string, WorkflowTask[]>()
  for (const task of tasks) {
    const key = task.groupVoting?.stageId ? `stage:${task.groupVoting.stageId}` : `task:${task.id}`
    const current = assignments.get(key)
    if (current) current.push(task)
    else assignments.set(key, [task])
  }
  return <DirectoryUserNames>{[...assignments.entries()].map(([key, members]) => {
    const task = members[0]
    if (!task.groupVoting) return <CaseTaskAssignee key={key} task={task} {...props} />
    const voterIds = [...new Set(members.flatMap(member => member.assignee ? [member.assignee] : []))]
    return <CaseGroupVotingAssignment key={key} task={task} voting={task.groupVoting} voterIds={voterIds}
      compact={props.compact} onChanged={props.onChanged} onActionDenied={props.onActionDenied} />
  })}</DirectoryUserNames>
}
