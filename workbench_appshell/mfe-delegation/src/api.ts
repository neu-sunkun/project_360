import { followChangeEvents } from '../../frontend/flowable-shared-components/src/platform/live'

export type Profile = { id: string; name: string; email: string | null; country: string; department: string; enabled: boolean; userType: string }
export type Group = { id: string; name: string }
export type Metadata = { profile: Profile; eligible: boolean; supervisor: boolean; groups: Group[]; groupError?: string; timezone: string; selectionRule: string; periodTimes?: boolean }
export type Cover = { id: string; groupId: string; groupName: string; delegateId: string; delegateName: string; department: string }
export type Period = { id: string; ownerId: string; ownerName: string; fromDate: string; toDate: string; status: string; revision: number; cancelled: boolean; covers: Cover[]; startsAt?: string; endsAt?: string; allDay?: boolean }
export type Audit = { id: number; eventId: string; occurredAt: string; actorId: string; actorName: string; ownerId: string; ownerName: string;
  delegateId: string | null; delegateName: string | null; periodId: string; ruleId: string | null; action: string; outcome: string; taskId: string | null;
  taskName: string | null; processInstanceId: string | null; rootProcessInstanceId: string | null; businessKey: string | null; traceId: string | null;
  reason: string | null; summary: string; beforeValues: Record<string, unknown>; afterValues: Record<string, unknown>;
  executionOrigin?: string | null; caseNumber?: string | null; periodFromDate?: string | null; periodToDate?: string | null; periodStartsAt?: string | null; periodEndsAt?: string | null }
export type Page<T> = { items: T[]; totalElements: number; page: number; size: number }
export type HostClient = { request(config: Record<string, unknown>): Promise<{ data: unknown }> }
export type Api = ReturnType<typeof createApi>
export function createApi(client: HostClient, lifetime: AbortSignal) {
  async function request<T>(path: string, options: { method?: string; data?: unknown; signal?: AbortSignal; blob?: boolean } = {}): Promise<T> {
    if (!path.startsWith('/') || path.startsWith('//') || path.includes('\\') || path.includes('..')) throw new Error('Invalid delegation API path')
    const response = await client.request({ url: '/services/workflow-platform/api/v1/delegation' + path, method: options.method ?? 'GET', data: options.data,
      signal: options.signal ? AbortSignal.any([options.signal, lifetime]) : lifetime, ...(options.blob ? { responseType: 'blob' } : {}) })
    return response.data as T
  }
  return Object.assign(request, {
    changes(signal: AbortSignal, owner: string, changed: () => void) {
      return followChangeEvents(async (_url, init) => {
        const result = await client.request({ url: '/services/workflow-platform/api/v1/changes' + query({ kind: 'delegation', ownerId: owner }),
          method: 'GET', adapter: 'fetch', responseType: 'stream', headers: { Accept: 'text/event-stream' }, signal: init?.signal })
        if (!(result.data instanceof ReadableStream)) throw new Error('Live delegation updates unavailable')
        return new Response(result.data, { headers: { 'content-type': 'text/event-stream' } })
      }, '', AbortSignal.any([signal, lifetime]), changed)
    },
  })
}
export function query(values: Record<string, unknown>) {
  const params = new URLSearchParams()
  for (const [key, value] of Object.entries(values)) if (value !== '' && value !== undefined && value !== null) params.set(key, String(value))
  return params.toString() ? '?' + params.toString() : ''
}
export function message(error: unknown) {
  const known = error as { response?: { data?: { message?: string; error?: string } } }
  return known?.response?.data?.message || known?.response?.data?.error || 'The request could not be confirmed. Refresh before trying again.'
}
export function writeMessage(error: unknown) {
  const status = (error as { response?: { status?: number } })?.response?.status
  return status === undefined || status >= 500 || status === 408
    ? 'The result could not be confirmed. Refresh to check the period before trying again.'
    : message(error)
}
