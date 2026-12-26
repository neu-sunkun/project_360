import { describe, expect, it, vi } from 'vitest'
import { createSurface, hostFetch } from '../../../flowable-shared-components/src/hostIntegration'
import { followChangeEvents } from '../../../flowable-shared-components/src/platform/live'
describe('Workbench mount integration', () => {
  it('passes live frames through the authenticated client before stream completion', async () => {
    const lifetime = new AbortController()
    const cancelled = vi.fn()
    let source!: ReadableStreamDefaultController<Uint8Array>
    const stream = new ReadableStream<Uint8Array>({ start(controller) { source = controller }, cancel: cancelled })
    const request = vi.fn().mockResolvedValue({ status: 200, data: stream, headers: { 'content-type': 'text/event-stream' } })
    const changed = vi.fn()
    const following = followChangeEvents(hostFetch({ request }),
      '/services/workflow-platform-cases/api/v1/cases/changes', lifetime.signal, changed)
    source.enqueue(new TextEncoder().encode('event: change\ndata: {"changed":true}\n\n'))
    try {
      await vi.waitFor(() => expect(changed).toHaveBeenCalledTimes(1))
      expect(request.mock.calls[0][0]).toMatchObject({ adapter: 'fetch', responseType: 'stream' })
      expect(request.mock.calls[0][0].signal).toBeInstanceOf(AbortSignal)
      source.enqueue(new TextEncoder().encode('event: change\ndata: {"changed":true}\n\n'))
      await vi.waitFor(() => expect(changed).toHaveBeenCalledTimes(2))
    } finally { lifetime.abort(); await following }
    expect(cancelled).toHaveBeenCalledOnce()
  })
  it.each([401, 403])('preserves live HTTP %s without retrying a rejected session', async status => {
    const body = new Response('{"message":"Sign in required"}').body
    const request = vi.fn().mockResolvedValue({ status, data: body, headers: { 'content-type': 'application/json' } })
    const changed = vi.fn()
    await followChangeEvents(hostFetch({ request }),
      '/services/workflow-platform-cases/api/v1/cases/changes', new AbortController().signal, changed)
    expect(request).toHaveBeenCalledOnce()
    expect(changed).not.toHaveBeenCalled()
  })
  it('uses the injected authenticated client and preserves HTTP errors and empty responses', async () => {
    const request = vi.fn().mockResolvedValueOnce({ status: 400, data: { message: 'Invalid' } })
      .mockResolvedValueOnce({ status: 204, data: '' })
    const fetcher = hostFetch({ request })
    const response = await fetcher('/services/workflow-platform-cases/api/v1/cases', {
      method: 'POST', headers: { 'Content-Type': 'application/json' }, body: '{"test":true}',
    })
    expect(response.status).toBe(400)
    expect(await response.json()).toEqual({ message: 'Invalid' })
    expect(request.mock.calls[0][0]).toMatchObject({ method: 'POST', data: '{"test":true}' })
    expect(await (await fetcher('/services/workflow-platform/api/v1/tasks/1')).text()).toBe('')
    await expect(fetcher('http://localhost:8080/api/v1/cases')).rejects.toThrow('gateway')
    await expect(fetcher('/services/workflow-platform/api/v1/../secrets')).rejects.toThrow('gateway')
  })
  it('isolates CSS in an inspectable open shadow root and cleans up observers on unmount', () => {
    const disconnect = vi.fn()
    vi.stubGlobal('ResizeObserver', class { observe() {} disconnect = disconnect })
    const host = document.createElement('div')
    document.body.append(host)
    const view = createSurface(host, '.card { color: red }')
    expect(host.shadowRoot?.querySelector('style')?.textContent).toContain('.card')
    expect(host.querySelector('style')).toBeNull()
    expect(view.surface.getRootNode()).toBe(host.shadowRoot)
    view.dispose()
    expect(disconnect).toHaveBeenCalledOnce()
    expect(host.shadowRoot?.childNodes.length).toBe(0)
    host.remove()
    vi.unstubAllGlobals()
  })
  it('permits only the authenticated personal watch resource outside domain service paths', async () => {
    const request = vi.fn().mockResolvedValue({ status: 200, data: { watching: true } })
    const fetcher = hostFetch({ request })
    await fetcher('/notifications/workflow-watches/00000000-0000-0000-0000-000000000001', { method: 'PUT', body: '{"watching":true}' })
    await fetcher('/services/workflow-platform/api/v1/workflow-definitions?type=MAIN')
    await expect(fetcher('/notifications/internal/workflows')).rejects.toThrow('gateway')
    await expect(fetcher('/notifications/workflow-watches/00000000-0000-0000-0000-000000000001/other')).rejects.toThrow('gateway')
    await expect(fetcher('//example.invalid/notifications/workflow-watches/00000000-0000-0000-0000-000000000001')).rejects.toThrow('gateway')
    await expect(fetcher('//workbench.invalid/notifications/workflow-watches/00000000-0000-0000-0000-000000000001')).rejects.toThrow('gateway')
    await expect(fetcher('//workbench.invalid/services/workflow-platform/api/v1/tasks')).rejects.toThrow('gateway')
    expect(request).toHaveBeenCalledTimes(2)
  })
})
