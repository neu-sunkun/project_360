interface ExecutionReturnTarget {
  to: string
  label: string
}

const executionMonitor: ExecutionReturnTarget = {
  to: '/workflow/executions', label: 'Back to Execution Monitor',
}

function returnTarget(to: string | null): ExecutionReturnTarget {
  if (!to) return executionMonitor
  const path = to.split(/[?#]/, 1)[0]
  // Only application navigation destinations are accepted; labels are owned by the UI.
  if (path === '/workflow/dead-letters') return { to, label: 'Back to Workflow Incidents' }
  if (path === '/workflow/executions') return { to, label: executionMonitor.label }
  if (path === '/workflow/workflows') return { to, label: 'Back to Workflows' }
  if (/^\/workflow\/workflows\/[A-Za-z0-9._~-]+\/edit$/.test(path)) return { to, label: 'Back to Workflow Editor' }
  if (/^\/workflow\/workflows\/[A-Za-z0-9._~-]+\/versions(?:\/\d+)?$/.test(path)) return { to, label: 'Back to Workflow Versions' }
  if (path === '/workflow/cases') return { to, label: 'Back to Cases' }
  if (/^\/workflow\/cases\/\d+$/.test(path)) return { to, label: 'Back to case' }
  return executionMonitor
}

export function executionReturnTarget(search: string): ExecutionReturnTarget {
  return returnTarget(new URLSearchParams(search).get('returnTo'))
}

export function incidentMonitorReturnTarget(search: string): ExecutionReturnTarget | undefined {
  const target = executionReturnTarget(search)
  return target.to.split(/[?#]/, 1)[0] === '/workflow/dead-letters' ? target : undefined
}

export function processExecutionPath(processInstanceId: string, returnTo: string): string {
  const search = new URLSearchParams({ returnTo: returnTarget(returnTo).to })
  return `/workflow/processes/${encodeURIComponent(processInstanceId)}?${search}`
}
