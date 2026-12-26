import { DirectoryUserName } from './DirectoryUserName'
import { stepDisplayName } from './timelinePresentation'
import { useState } from 'react'
import { api } from '../api/client'
import { canApproveTask } from '../case/canApproveTask'
import { handleTaskActionDenied } from '../case/handleTaskActionDenied'
import type { WorkflowTask } from '../api/types'

interface Props {
  tasks: WorkflowTask[]
  onChanged(): Promise<void> | void
  onActionDenied?(message: string): void
  title?: string
  description?: string
  emptyMessage?: string
  allowTestClaim?: boolean
  errorMessage?: string
  disabled?: boolean
}

export function ApprovalTestPanel({tasks, onChanged, title = 'Task actions', description = 'Claim unassigned work, then complete the configured task action.', emptyMessage = 'No active user task is waiting in this process or its immediate reusable workflow.', allowTestClaim = true, errorMessage, onActionDenied, disabled = false,
}: Props) {
  const [denial, setDenial] = useState('')
  const denialNotice = denial && <div className="inline-error" role="alert">{denial}</div>
  if (tasks.length === 0) {
    return <section className="runtime-section"><h2>{title}</h2>{denialNotice}<p className="muted">{emptyMessage}</p></section>
  }

  return <section className="runtime-section">
    {denialNotice}
    <div className="section-heading"><div><h2>{title}</h2><p>{description}</p></div><span className="badge draft">{tasks.length} active</span></div>
    <div className="approval-test-grid">
      {tasks.map((task) => <ApprovalTaskCard task={task} onChanged={onChanged} onActionDenied={onActionDenied || setDenial} allowTestClaim={allowTestClaim} errorMessage={errorMessage} disabled={disabled} key={task.id} />)}
    </div>
  </section>
}

function ApprovalTaskCard({ task, onChanged, allowTestClaim, errorMessage, onActionDenied, disabled }: Readonly<{
  task: WorkflowTask
  onChanged(): Promise<void> | void
  onActionDenied?(message: string): void
  allowTestClaim: boolean
  errorMessage?: string
  disabled: boolean
}>) {
  const isApproval = !task.completionAction || task.completionAction === 'APPROVAL'
  const canAct = isApproval
    ? (allowTestClaim ? !!task.assignee && task.canApprove !== false : canApproveTask(task))
    : (task.canComplete ?? !!task.assignee)
  const voteUnavailable = !!task.groupVoting && !task.groupVoting.canVote
  const actionLabel = ({ COMPLETE: 'Complete work', SUBMIT_INFORMATION: 'Submit information', REVIEW: 'Review', ACKNOWLEDGE: 'Acknowledge' } as Record<string, string>)[task.completionAction || ''] || 'Complete work'
  const [information, setInformation] = useState('')
  const [testUser, setTestUser] = useState(task.assignee || 'test-approver')
  const [comment, setComment] = useState('')
  const [error, setError] = useState('')
  const [working, setBusy] = useState(false)
  const [saved, setSaved] = useState(false)
  const busy = working || disabled || saved

  async function run(action: () => Promise<void>) {
    setBusy(true)
    setError('')
    try {
      await action()
      await onChanged()
    } catch (reason) {
      if (!await handleTaskActionDenied(reason, onActionDenied || setError, onChanged)) {
        setError(errorMessage || (reason instanceof Error ? reason.message : 'Task action failed'))
      }
    } finally {
      setBusy(false)
    }
  }

  async function claim() {
    const assignee = testUser.trim()
    if (!assignee) {
      setError('Enter a test user before claiming the task')
      return
    }
    await run(async () => { await api.claimTask(task.id, assignee) })
  }

  async function complete(approved: boolean) {
    await run(async () => {
      await api.completeTask(task.id, {
        approved,
        approvalComment: comment.trim(),
        approvedBy: task.assignee || (allowTestClaim ? testUser.trim() : ''),
      })
      setSaved(true)
    })
  }

  return <article className="card approval-test-card">
    <div><strong>{stepDisplayName(task.name, task.taskDefinitionKey)}</strong>{allowTestClaim && <small>Process {task.processInstanceId}</small>}</div>
    <dl><dt>Assignee</dt><dd>{task.assignee ? <DirectoryUserName id={task.assignee} /> : 'Unassigned'}</dd><dt>Candidate groups</dt><dd>{task.candidateGroups.length > 0 ? task.candidateGroups.join(', ') : 'None'}</dd><dt>Priority</dt><dd>{task.priority}</dd>{task.formKey && <><dt>Form</dt><dd>{task.formKey}</dd></>}</dl>
    {!task.assignee && !task.groupVoting && allowTestClaim && <div className="claim-row"><label>Test user<input value={testUser} onChange={(event) => setTestUser(event.target.value)} /></label><button type="button" onClick={claim} disabled={busy}>Claim task</button></div>}
    {canAct && !isApproval && task.completionAction === 'SUBMIT_INFORMATION' && <label>Information<textarea value={information} onChange={(event) => setInformation(event.target.value)} /></label>}
    {canAct && <label>{isApproval ? 'Approval comment' : 'Task comment'}<textarea rows={3} value={comment} onChange={(event) => setComment(event.target.value)} placeholder={allowTestClaim ? 'Optional test comment' : 'Optional approval comment'} /></label>}
    {error && <div className="inline-error" role="alert">{error}</div>}
    {(canAct || allowTestClaim) && <div className="approval-buttons">
      {!isApproval && <button type="button" className="primary-button" disabled={busy || !canAct || (task.completionAction === 'SUBMIT_INFORMATION' && !information.trim())} onClick={() => void run(async () => {
        await api.completeTask(task.id, { taskAction: task.completionAction, taskComment: comment.trim(), ...(task.completionAction === 'SUBMIT_INFORMATION' ? { submittedInformation: information.trim() } : {}) })
      })}>{actionLabel}</button>}
      {isApproval && <><button type="button" className="approve-button" onClick={() => complete(true)} disabled={busy || !canAct || voteUnavailable}>Approve</button>
      <button type="button" className="reject-button" onClick={() => complete(false)} disabled={busy || !canAct || voteUnavailable}>Reject</button></>}
    </div>}
    {!canAct && !allowTestClaim && <p className="help">{task.assignee ? <>Assigned to <DirectoryUserName id={task.assignee} /></> : 'Waiting for the assignee'}</p>}
    {task.groupVoting && <p className="help">{task.groupVoting.blockedReason || 'Only the signed-in assigned voter can act. The case creator is excluded; votes cannot be delegated.'}</p>}
    {!task.assignee && !task.groupVoting && allowTestClaim && <p className="help">Claim the task first. Candidate-group tasks intentionally start unassigned.</p>}
  </article>
}
