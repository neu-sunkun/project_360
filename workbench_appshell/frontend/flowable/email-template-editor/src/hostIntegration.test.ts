import { describe, expect, it, vi } from 'vitest'
import { createSurface, hostFetch } from './hostIntegration'
describe('Workbench mount integration', () => {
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
})
