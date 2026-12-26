import { useEffect, useState, type FormEvent } from 'react'
import { QueryClient, QueryClientProvider, useMutation, useQuery } from '@tanstack/react-query'
import { api, ApiClientError } from '../api/client'
import type { WorkflowTask } from '../api/types'
import { handleTaskActionDenied } from '../case/handleTaskActionDenied'
import { taskActionDenied } from '../case/taskActionDenied'
import { DirectoryUserName } from './DirectoryUserName'
import { ExternalTaskNotice } from './ExternalTaskNotice'

type Voting = NonNullable<WorkflowTask['groupVoting']>
type Props = Readonly<{
  task: WorkflowTask
  voting: Voting
  voterIds?: readonly string[]
  compact?: boolean
  onChanged(): Promise<void> | void
  onActionDenied?(message: string): void
}>

export function CaseGroupVotingAssignment({ task, voting, voterIds, compact = false, onChanged, onActionDenied }: Props) {
  const [editing, setEditing] = useState(false)
  const paused = voting.status === 'BLOCKED'
  const canChangeGroup = paused && !task.externalApplication && voting.canChangeGroup === true
  const voters = voterIds ?? (task.assignee ? [task.assignee] : [])
  return <div className={`case-task-assignee${compact ? ' compact-assignee' : ''}`}>
    <strong>Approval group - {voting.groupName || 'Group voting'}</strong>
    <ExternalTaskNotice externalApplication={task.externalApplication} />
    {paused && <p role="status">Paused: {voting.blockedReason || 'The voting group needs attention.'}</p>}
    {voters.length > 0 && <div className="case-group-voters"><span>Approvers:</span>
      <ul aria-label="Approvers">{voters.map(id => <li key={id}><DirectoryUserName id={id} /></li>)}</ul>
    </div>}
    {canChangeGroup && !editing && <button type="button" className="secondary-button"
      onClick={() => setEditing(true)}>Change approval group</button>}
    {canChangeGroup && editing && <GroupEditorScope task={task} voting={voting}
      onChanged={onChanged} onActionDenied={onActionDenied} onClose={() => setEditing(false)} />}
  </div>
}

function GroupEditorScope(props: Props & Readonly<{ onClose(): void }>) {
  const [client] = useState(() => new QueryClient({ defaultOptions: { queries: { retry: false } } }))
  useEffect(() => () => client.clear(), [client])
  return <QueryClientProvider client={client}><GroupEditor {...props} /></QueryClientProvider>
}

function GroupEditor({ task, voting, onChanged, onActionDenied, onClose }: Props & Readonly<{ onClose(): void }>) {
  const [groupId, setGroupId] = useState(voting.groupId || '')
  const [reason, setReason] = useState('')
  const [search, setSearch] = useState('')
  const [page, setPage] = useState(0)
  const groups = useQuery({ queryKey: ['rbac-approval-groups', search, page], queryFn: ({ signal }) => api.approvalGroups(signal, search, page) })
  const change = useMutation({
    mutationFn: () => api.changePausedApprovalGroup(task.id, voting.stageId, groupId, reason.trim()),
    onSuccess: async () => { await onChanged(); onClose() },
    onError: async (error) => {
      if (onActionDenied && await handleTaskActionDenied(error, onActionDenied, onChanged)) onClose()
    },
  })
  const choices = groups.data || []
  const groupKnown = choices.some(group => group.id === groupId)
  const fieldId = `approval-group-${task.id}`
  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    if (groupKnown && reason.trim() && !change.isPending) change.mutate()
  }
  return <form onSubmit={submit}>
    <p className="help">Requires {voting.approvalsRequired} approvals and {voting.rejectionsRequired} rejections.
      The case creator is excluded. The selected group is checked before voting resumes; thresholds stay unchanged.</p>
    <p className="help">Choose an active local group managed in Access Rights.</p>
    <label>Search local approval groups<input type="search" value={search} maxLength={120} disabled={change.isPending}
      onChange={event => { setSearch(event.target.value); setPage(0) }} /></label>
    <label htmlFor={fieldId}>Approval group</label>
    <select id={fieldId} value={groupId} disabled={groups.isPending || groups.isError || change.isPending}
      onChange={event => { setGroupId(event.target.value); change.reset() }} required>
      <option value="">Select a local approval group</option>
      {!groupKnown && groupId && <option value={groupId} disabled>{voting.groupName || 'Previous group'} (current selection)</option>}
      {choices.map(group => <option key={group.id} value={group.id}>{group.name} ({group.memberCount ?? group.members.length} members)</option>)}
    </select>
    <div><button type="button" disabled={page === 0 || groups.isFetching || change.isPending} onClick={() => setPage(page - 1)}>Previous groups</button>
      <button type="button" disabled={groups.isFetching || choices.length < 50 || change.isPending} onClick={() => setPage(page + 1)}>More groups</button></div>
    <label htmlFor={`${fieldId}-reason`}>Reason for changing the group</label>
    <textarea id={`${fieldId}-reason`} value={reason} maxLength={1000} required disabled={change.isPending}
      onChange={event => { setReason(event.target.value); change.reset() }} />
    {groups.isPending && <p role="status">Loading approval groups…</p>}
    {groups.isError && <p role="alert">Approval groups could not be loaded. Close and try again.</p>}
    {change.isError && !(onActionDenied && taskActionDenied(change.error)) && <p role="alert">{changeMessage(change.error)}</p>}
    <div className="row-actions">
      <button type="submit" disabled={!groupKnown || !reason.trim() || change.isPending || groups.isPending || groups.isError}>
        {change.isPending ? 'Checking group…' : 'Change group and resume voting'}</button>
      <button type="button" className="secondary-button" disabled={change.isPending} onClick={onClose}>Cancel</button>
    </div>
  </form>
}

function changeMessage(error: Error) {
  if (taskActionDenied(error)) return error.message
  if (error instanceof ApiClientError && error.code.startsWith('GROUP_VOTING_')) return error.message
  return 'The approval group could not be changed. Refresh the case to check its current state before trying again.'
}
