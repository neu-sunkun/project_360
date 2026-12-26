export interface HostProps {
  apiClient: { request(config: Record<string, unknown>): Promise<{ status: number; data: unknown; headers?: Record<string, string> }> }
  roles?: string[]
  pathname: string
  navigate(path: string): void
  styleText: string
}
export function hostFetch(apiClient: HostProps['apiClient']) {
  return async (input: string, init: RequestInit = {}): Promise<Response> => {
    const parsed = new URL(input, 'https://workbench.invalid')
    const workflowPath = /^\/services\/workflow-platform(?:-cases|-notifications)?\/api\/v1(?:\/|$)/.test(parsed.pathname)
    const watchPath = /^\/notifications\/workflow-watches\/[0-9a-fA-F]{8}(?:-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}$/.test(parsed.pathname)
    const allowedPrefix = input.startsWith('/services/') || input.startsWith('/notifications/workflow-watches/')
    if (parsed.origin !== 'https://workbench.invalid' || (!workflowPath && !watchPath) || !allowedPrefix || (watchPath && parsed.search) || parsed.hash)
      throw new Error('Only Workbench Workflow gateway paths are allowed')
    const requestHeaders = new Headers(init.headers)
    const streaming = requestHeaders.get('accept')?.includes('text/event-stream') === true
    const headers = Object.fromEntries(requestHeaders.entries())
    const result = await apiClient.request({
      url: input, method: init.method ?? 'GET', headers, data: init.body,
      signal: init.signal, validateStatus: () => true,
      // Like the bell, keep host authentication/session interceptors while reading
      // events immediately. Axios's default adapter buffers until the stream ends.
      ...(streaming ? { adapter: 'fetch', responseType: 'stream' } : {}),
    })
    const body = result.status === 204 || result.status === 205 ? null :
      streaming ? result.data as ReadableStream<Uint8Array> :
      typeof result.data === 'string' ? result.data : JSON.stringify(result.data)
    return new Response(body, { status: result.status, headers: result.headers })
  }
}
export function createSurface(container: HTMLElement, styleText: string) {
  const shadow = container.shadowRoot ?? container.attachShadow({ mode: 'open' })
  shadow.replaceChildren()
  const style = document.createElement('style')
  style.textContent = ':host { display:block; height:100%; min-height:0; min-width:0; overflow:hidden; container:workbench-ui / inline-size; contain:layout style; }\n' + styleText
  const surface = document.createElement('div')
  shadow.append(style, surface)
  const resize = () => container.style.setProperty('--workspace-height', container.clientHeight + 'px')
  resize()
  const observer = new ResizeObserver(resize)
  observer.observe(container)
  return { surface, dispose() { observer.disconnect(); shadow.replaceChildren(); container.style.removeProperty('--workspace-height') } }
}
