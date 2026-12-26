import { workflowPlatformRuntime } from '../../../../flowable-shared-components/src/platform/runtime'

export async function workflowWatch(id: string, watching?: boolean, signal?: AbortSignal): Promise<{ watching: boolean }> {
  const response = await workflowPlatformRuntime().fetcher(`/notifications/workflow-watches/${encodeURIComponent(id)}`, {
    method: watching === undefined ? 'GET' : 'PUT', signal,
    headers: { 'Content-Type': 'application/json' },
    ...(watching === undefined ? {} : { body: JSON.stringify({ watching }) }),
  })
  if (!response.ok) throw new Error(response.status === 403 ? 'Workflow access is required to watch this workflow.' : 'Workflow watch settings are unavailable. Try again.')
  return response.json()
}
