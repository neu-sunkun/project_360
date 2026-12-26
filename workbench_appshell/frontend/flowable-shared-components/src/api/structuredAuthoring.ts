import { workflowPlatformRuntime, type PlatformFetch } from '../platform/runtime'

export type StructuredDomain = 'CASE_CONFIGURATION' | 'EMAIL_TEMPLATE'
export interface StructuredAccess { domain: StructuredDomain; actor: string; editor: boolean; publisher: boolean }
export interface StructuredDraft {
  id: string; resourceKey: string; owner: string; revision: number; baseVersion: number
  state: 'DRAFT' | 'SUBMITTED' | 'PUBLISHED' | 'DISCARDED'; note: string; updatedAt: string
  publishedVersion: number | null; latestPublishedVersion: number; staleBase: boolean
}
export interface StructuredSnapshot<T> {
  draft: StructuredDraft; content: T; contentSha256: string; latestPublishedVersion: number
  contributors: string[]; canPublish: boolean; staleBase: boolean
}
export interface StructuredRevision {
  id: string; revision: number; baseVersion: number; state: StructuredDraft['state']; note: string
  action: string; actor: string; occurredAt: string; contentSha256: string
}
export interface StructuredPage<T> { items: T[]; page: number; size: number; totalElements: number; totalPages: number }
export interface CaseConfigurationContent {
  code: string; name: string; description: string | null; workflowDefinitionKey: string
  numberingScheme: { prefix: string; effectiveFrom: string | null; effectiveTo: string | null } | null
  payloadFields?: string[] | null
}
export interface EmailTemplateContent { key: string; description: string | null; subject: string; textBody: string; htmlBody: string | null }

/** URLs are supplied by the host's authenticated Gateway runtime, never service origins. */
export function structuredAuthoringApi<T>(domain: StructuredDomain, runtime: () => { base: string; fetcher: PlatformFetch }) {
  const url = () => runtime().base.replace(/\/$/, '')
  async function request<R>(path: string, init: RequestInit = {}): Promise<R> {
    const response = await runtime().fetcher(`${url()}${path}`, {
      ...init, signal: init.signal ?? AbortSignal.timeout(20_000),
      headers: { 'Content-Type': 'application/json', ...init.headers },
    })
    if (!response.ok) {
      const error = await response.json().catch(() => ({})) as { message?: string; detail?: string; error?: string }
      throw new Error(error.message ?? error.detail ?? error.error ?? `Authoring request failed (${response.status}).`)
    }
    return response.json() as Promise<R>
  }
  const command = <R,>(path: string, body: unknown, method = 'POST') => request<R>(path, { method, body: JSON.stringify(body) })
  const draftPath = (id: string) => `/drafts/${encodeURIComponent(id)}`
  return {
    domain, cacheKey: () => `${domain}:${url()}`,
    access: async (signal?: AbortSignal) => {
      const access = await request<StructuredAccess>('/access', { signal })
      if (access.domain !== domain || !access.actor || typeof access.editor !== 'boolean' || typeof access.publisher !== 'boolean')
        throw new Error('Authoring permissions are unavailable for this module. Reload or contact your administrator.')
      return access
    },
    mine: (page = 0, signal?: AbortSignal) => request<StructuredPage<StructuredDraft>>(`/mine?page=${page}&size=25`, { signal }),
    candidates: (page = 0, signal?: AbortSignal) => request<StructuredPage<StructuredDraft>>(`/candidates?page=${page}&size=25`, { signal }),
    open: (resourceKey: string, content?: T, forkLegacy = false) => command<StructuredSnapshot<T>>('/drafts', {
      resourceKey, ...(content ? { content } : {}), ...(forkLegacy ? { forkLegacy: true } : {}),
    }),
    get: (id: string, signal?: AbortSignal) => request<StructuredSnapshot<T>>(draftPath(id), { signal }),
    save: (id: string, revision: number, content: T) => command<StructuredSnapshot<T>>(draftPath(id), { revision, content }, 'PUT'),
    validate: (id: string, revision: number) => command<{ valid: boolean; errors: string[] }>(`${draftPath(id)}/validate`, { revision }),
    action: (id: string, action: 'submit' | 'archive', revision: number, note: string) => command<StructuredSnapshot<T>>(`${draftPath(id)}/${action}`, { revision, note }),
    restart: (id: string, revision: number, publishedVersion: number) => command<StructuredSnapshot<T>>(`${draftPath(id)}/restart-latest`, { revision, publishedVersion }),
    history: (id: string, page = 0, signal?: AbortSignal) => request<StructuredPage<StructuredRevision>>(`${draftPath(id)}/revisions?page=${page}&size=25`, { signal }),
    revision: (id: string, revision: number, signal?: AbortSignal) => request<StructuredSnapshot<T>>(`${draftPath(id)}/revisions/${revision}`, { signal }),
    publish: (snapshot: StructuredSnapshot<T>, note: string) => command<StructuredSnapshot<T>>(`${draftPath(snapshot.draft.id)}/publish`, {
      revision: snapshot.draft.revision, contentSha256: snapshot.contentSha256, baseVersion: snapshot.draft.baseVersion, note,
    }),
  }
}
export type StructuredApi<T> = ReturnType<typeof structuredAuthoringApi<T>>
export const caseConfigurationAuthoring = structuredAuthoringApi<CaseConfigurationContent>('CASE_CONFIGURATION', () => {
  const { caseApiBasePath, fetcher } = workflowPlatformRuntime()
  return { base: `${caseApiBasePath}/configuration-authoring`, fetcher }
})
