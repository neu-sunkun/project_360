import { useEffect, useState } from 'react'
import { QueryClient, QueryClientProvider, useQuery } from '@tanstack/react-query'
import { api } from '../api/client'

interface Props {
  value: string; readOnly: boolean; onChange(value: string): void
  thresholds?: { approvals: string; rejections: string; onChange(field: 'approvalsRequired' | 'rejectionsRequired', value: string): void }
}
export function ApprovalGroupField(props: Props) {
  const [client] = useState(() => new QueryClient({ defaultOptions: { queries: { retry: 1, staleTime: 30_000 } } }))
  useEffect(() => () => client.clear(), [client])
  return <QueryClientProvider client={client}><GroupSelect {...props} /></QueryClientProvider>
}
function GroupSelect({ value, readOnly, onChange, thresholds }: Props) {
  const [search, setSearch] = useState('')
  const [page, setPage] = useState(0)
  const groups = useQuery({ queryKey: ['rbac-approval-groups', search, page], queryFn: ({ signal }) => api.approvalGroups(signal, search, page) })
  const selected = useQuery({ queryKey: ['approval-group-summary', value], queryFn: ({ signal }) => api.approvalGroupSummary(value, signal), enabled: Boolean(value && thresholds) })
  const count = selected.data?.memberCount
  const limit = count === undefined ? 100 : Math.min(100, count)
  const thresholdField = (field: 'approvalsRequired' | 'rejectionsRequired', label: string, entered: string) => {
    const invalid = !/^[1-9]\d*$/.test(entered) || Number(entered) > limit
    const message = Number(entered) > limit && count !== undefined
      ? `${label} cannot exceed the selected group's ${count} members.`
      : `Enter a whole number from 1 to ${limit}.`
    const helpId = `approval-${field}-${value || 'unselected'}`
    return <><label>{label}<input type="number" min="1" max={limit} step="1" value={entered} readOnly={readOnly}
      aria-invalid={invalid} aria-describedby={invalid ? helpId : undefined}
      onChange={event => thresholds?.onChange(field, event.target.value)} /></label>
      {invalid && <p id={helpId} className="approval-group-error" role="alert">{message}</p>}</>
  }
  return <>
    {!readOnly && <label>Search local approval groups<input value={search} maxLength={120} onChange={event => { setSearch(event.target.value); setPage(0) }} /></label>}
    <label>Approval group<select value={value} disabled={readOnly || groups.isPending} onChange={event => onChange(event.target.value)}>
      <option value="">Select a local approval group</option>
      {value && !groups.data?.some(group => group.id === value) && <option value={value}>{value}</option>}
      {groups.data?.map(group => <option key={group.id} value={group.id}>{group.name} ({group.memberCount ?? group.members.length} members)</option>)}
    </select></label>
    {groups.isError && <p role="alert">Approval groups could not be loaded. Refresh and try again.</p>}
    {!readOnly && <div><button type="button" disabled={page === 0 || groups.isFetching} onClick={() => setPage(page - 1)}>Previous groups</button><button type="button" disabled={groups.isFetching || (groups.data?.length ?? 0) < 50} onClick={() => setPage(page + 1)}>More groups</button></div>}
    <p className="help">Choose an active local group managed in Access Rights. Existing saved group references are retained.</p>
    {!groups.isPending && !groups.isError && !groups.data?.length && <p className="help">No active local approval groups match this search.</p>}
    {thresholds && <>
      {value && selected.isPending && <p role="status">Checking the selected group's member count…</p>}
      {value && selected.isError && <p role="alert">The selected group's member count could not be checked. Validation is required before publishing.</p>}
      {count !== undefined && <p className="help">{count === 0 ? 'The selected group has no available members. Choose another group.' : `Selected group: ${count} members. Each threshold must be from 1 to ${limit}.`}</p>}
      {thresholdField('approvalsRequired', 'Approvals required', thresholds.approvals)}
      {thresholdField('rejectionsRequired', 'Rejections required', thresholds.rejections)}
    </>}
  </>
}
