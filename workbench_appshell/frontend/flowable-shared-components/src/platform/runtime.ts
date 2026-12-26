export type PlatformFetch = (input: string, init?: RequestInit) => Promise<Response>

export interface WorkflowPlatformRuntime {
  fetcher: PlatformFetch
  workflowApiBasePath: string
  caseApiBasePath: string
  notificationApiBasePath: string
  roles: string[]
}

const defaults: WorkflowPlatformRuntime = {
  fetcher: (input, init) => fetch(input, init),
  workflowApiBasePath: import.meta.env.VITE_API_BASE_URL ?? '/api/v1',
  caseApiBasePath: import.meta.env.VITE_CASE_API_BASE_URL ?? '/case-api/api/v1',
  notificationApiBasePath: import.meta.env.VITE_NOTIFICATION_API_BASE_URL ?? '/notification-api/api/v1',
  roles: [],
}

let runtime = defaults

export function configureWorkflowPlatformRuntime(options: Partial<WorkflowPlatformRuntime>) {
  runtime = { ...defaults, ...options }
}

export function workflowPlatformRuntime() {
  return runtime
}
