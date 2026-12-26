import { Link } from 'react-router-dom'

export function WorkflowError({ message, queued = false, recoveryAction }: { message?: string; queued?: boolean; recoveryAction?: string }) {
  return <div className="alert error" role="status">
    <strong>{queued ? 'Error — retry queued' : 'Workflow error'}</strong>
    {message && <p>{message}</p>}
    {recoveryAction?.startsWith('NOTIFICATION_') ? <p>Check the Notification Service’s intake and delivery status. Retrying the workflow will not resend an accepted email.</p>
      : <Link to="/workflow/executions">Open Execution Monitor</Link>}
  </div>
}
