import { useEffect, useState, type FormEvent } from 'react'
import { DirectoryUserNames, useDirectoryUserName } from './DirectoryUserName'
import { DirectoryUserPicker } from './DirectoryUserPicker'
import { stepDisplayName } from './timelinePresentation'
import { api } from '../api/client'
import { handleTaskActionDenied } from '../case/handleTaskActionDenied'
import type { DirectoryUser, WorkflowTask } from '../api/types'
import { CaseGroupVotingAssignment } from './CaseGroupVotingAssignment'
import { ExternalTaskNotice } from './ExternalTaskNotice'

export function CaseTaskAssignee({ task, onChanged, compact = false, errorMessage, directoryErrorMessage, onActionDenied }: Readonly<{
  compact?: boolean
  task: WorkflowTask
  onChanged(): Promise<void> | void
  onActionDenied?(message: string): void
  errorMessage?: string
  directoryErrorMessage?: string
}>) {
  if (task.groupVoting) return <CaseGroupVotingAssignment task={task} voting={task.groupVoting} compact={compact} onChanged={onChanged} onActionDenied={onActionDenied} />
  return <DirectoryUserNames><AssigneeForm task={task} onChanged={onChanged} compact={compact} errorMessage={errorMessage} directoryErrorMessage={directoryErrorMessage} onActionDenied={onActionDenied} /></DirectoryUserNames>
}

function AssigneeForm({ task, onChanged, compact, errorMessage, directoryErrorMessage, onActionDenied }: { task: WorkflowTask; onChanged(): Promise<void> | void; compact: boolean; errorMessage?: string; directoryErrorMessage?: string; onActionDenied?(message: string): void }) {
  const currentName = useDirectoryUserName(task.assignee || '')
  const approval = !task.completionAction || task.completionAction === 'APPROVAL'
  const canReassign = task.canReassign === true
  const [assignee, setAssignee] = useState(task.assignee || '')
  const [users, setUsers] = useState<DirectoryUser[]>([])
  const [loading, setLoading] = useState(true)
  const [directoryError, setDirectoryError] = useState('')
  const [picking, setPicking] = useState(false)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  const [message, setMessage] = useState('')
  useEffect(() => { setAssignee(task.assignee || ''); setError(''); setMessage('') }, [task.id, task.assignee])
  useEffect(() => {
    if (!canReassign) { setLoading(false); return }
    setLoading(true); setDirectoryError('')
    let active = true
    api.listDirectoryUsers('', 0, 100).then(result => { if (active) setUsers(result.items) })
      .catch(reason => { if (active) setDirectoryError(directoryErrorMessage || (reason instanceof Error ? reason.message : 'Could not load users')) })
      .finally(() => { if (active) setLoading(false) })
    return () => { active = false }
  }, [directoryErrorMessage, canReassign])
  const existingAssignee = task.assignee && !users.some((user) => user.id === task.assignee) ? task.assignee : undefined
  const showGroups = approval && !task.assignee && task.candidateGroups.length > 0
  const fieldId = `case-assignee-${task.id}`
  async function save(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    if (!canReassign || busy) return
    const selected = assignee.trim()
    if (!selected) { setError('Enter an assignee'); return }
    setBusy(true); setError(''); setMessage('')
    try {
      await api.assignTask(task.id, selected)
      await onChanged()
      setMessage('Assignee saved')
    } catch (reason) {
      if (!await handleTaskActionDenied(reason, onActionDenied || setError, onChanged)) {
        setError(errorMessage || (reason instanceof Error ? reason.message : 'Could not save the assignee'))
      }
    } finally { setBusy(false) }
  }
  return <form className={`case-task-assignee${compact ? ' compact-assignee' : ''}`} onSubmit={(event) => void save(event)}>
    <label htmlFor={fieldId}>{approval ? 'Approver' : 'Assignee'} - {stepDisplayName(task.name, task.taskDefinitionKey)}</label>
    <ExternalTaskNotice externalApplication={task.externalApplication} />
    <div className="case-assignee-controls">
      <select id={fieldId} value={assignee} onChange={(event) => { setAssignee(event.target.value); setError(''); setMessage('') }}
        disabled={!canReassign || busy || loading} required={canReassign} aria-describedby={showGroups ? `${fieldId}-help` : undefined}>
        <option value="">{approval ? 'Not selected' : 'Select assignee'}</option>
        {existingAssignee && <option value={existingAssignee} title={existingAssignee}>{currentName}</option>}
        {users.map((user) => <option key={user.id} value={user.id} disabled={!user.email}>{user.name}{!user.email ? " (no email)" : ""}</option>)}
      </select>
      {canReassign && <button type="button" disabled={busy} onClick={() => setPicking(true)}>Browse users</button>}
      {canReassign && <button type="submit" disabled={busy || loading || !!directoryError || !assignee.trim() || assignee.trim() === (task.assignee || '')}>
        {busy ? 'Saving...' : 'Save assignee'}
      </button>}
    </div>
    {showGroups && <p id={`${fieldId}-help`} className="help">Candidate groups: {task.candidateGroups.join(', ')}.</p>}
    {picking && canReassign && <DirectoryUserPicker errorMessage={directoryErrorMessage} onClose={() => setPicking(false)} onSelect={user => {
      setUsers(current => current.some(item => item.id === user.id) ? current : [...current, user])
      setAssignee(user.id); setPicking(false); setError(''); setMessage('')
    }} />}
    {canReassign && directoryError && <p role="alert">{directoryError}</p>}
    {error && <p role="alert">{error}</p>}
    {message && <p role="status">{message}</p>}
  </form>
}
