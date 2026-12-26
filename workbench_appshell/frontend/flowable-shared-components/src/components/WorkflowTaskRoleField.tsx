import { useEffect, useState } from 'react'
import { QueryClient, QueryClientProvider, useQuery } from '@tanstack/react-query'
import { api } from '../api/client'

interface Props {
  value: string
  readOnly: boolean
  onChange(value: string): void
}

export function WorkflowTaskRoleField(props: Readonly<Props>) {
  const [client] = useState(() => new QueryClient({ defaultOptions: { queries: { retry: 1 } } }))
  useEffect(() => () => client.clear(), [client])
  return <QueryClientProvider client={client}><RoleSelect {...props} /></QueryClientProvider>
}

function RoleSelect({ value, readOnly, onChange }: Readonly<Props>) {
  const roles = useQuery({
    queryKey: ['workflow-task-roles'],
    queryFn: ({ signal }) => api.workflowTaskRoles(signal),
  })
  const options = roles.isSuccess ? roles.data : []
  const missing = Boolean(value) && !options.some(role => role.code === value)
  const unavailable = roles.isSuccess && missing

  return <>
    <label>Required role
      <select value={value} disabled={readOnly || !options.length} onChange={event => onChange(event.target.value)}>
        <option value="" hidden>Select a role</option>
        {missing && <option value={value} disabled>{value}{unavailable ? ' (unavailable)' : ''}</option>}
        {options.map(role => <option key={role.code} value={role.code}>{role.label}</option>)}
      </select>
    </label>
    {unavailable && <p className="help">Saved role {value} is no longer available.{!readOnly && options.length > 0 && ' Choose another role.'}</p>}
    {roles.isPending && <p className="help" role="status">Loading workflow task roles…</p>}
    {roles.isError && <p className="help" role="alert">Workflow task roles could not be loaded.</p>}
    {roles.isSuccess && !options.length && <p className="help">No workflow task roles are available.</p>}
  </>
}
