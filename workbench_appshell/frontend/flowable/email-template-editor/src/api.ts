import type { TemplateDraft, TemplateSummary, TemplateVersion } from './types'

export class NotificationApiError extends Error {
  constructor(message: string, readonly status: number) {
    super(message)
  }
}

type NotificationFetch = (input: string, init?: RequestInit) => Promise<Response>

async function request<T>(fetcher: NotificationFetch, url: string, init?: RequestInit): Promise<T> {
  const response = await fetcher(url, init)
  if (!response.ok) {
    let message = `Notification API returned ${response.status}`
    try {
      const body = await response.json() as { message?: string; detail?: string }
      message = body.message ?? body.detail ?? message
    } catch {
      // Keep the stable fallback when an intermediary returns non-JSON.
    }
    throw new NotificationApiError(message, response.status)
  }
  return response.json() as Promise<T>
}

export function notificationTemplateApi(apiBaseUrl: string, fetcher: NotificationFetch = fetch) {
  const base = apiBaseUrl.replace(/\/$/, '')
  return {
    list: (includeLegacyDrafts: boolean, signal?: AbortSignal) => request<TemplateSummary[]>(fetcher,
      `${base}/templates${includeLegacyDrafts ? '?includeDrafts=true' : ''}`, { signal }),
    versions: (key: string, signal?: AbortSignal) => request<TemplateVersion[]>(fetcher,
      `${base}/templates/${encodeURIComponent(key)}/versions`, { signal }),
    legacyDraft: (key: string, signal?: AbortSignal) => request<TemplateDraft>(fetcher,
      `${base}/templates/${encodeURIComponent(key)}/draft`, { signal }),
  }
}
