import { afterEach, expect, it, vi } from 'vitest'
afterEach(() => { vi.unstubAllGlobals(); vi.restoreAllMocks() })
it('registers the bundled BPMN font on the document once for Shadow DOM icons', async () => {
  vi.resetModules()
  const add = vi.fn()
  const load = vi.fn().mockResolvedValue({ family: 'bpmn' })
  const constructor = vi.fn()
  vi.stubGlobal('FontFace', class { constructor(...args: unknown[]) { constructor(...args) } load = load })
  Object.defineProperty(document, 'fonts', { configurable: true, value: { add } })
  const { ensureBpmnIconFont } = await import('./iconFont')
  await Promise.all([ensureBpmnIconFont(), ensureBpmnIconFont()])
  expect(constructor).toHaveBeenCalledOnce()
  expect(constructor.mock.calls[0][0]).toBe('bpmn')
  expect(constructor.mock.calls[0][1]).toContain('bpmn.woff2')
  expect(add).toHaveBeenCalledOnce()
  delete (document as unknown as { fonts?: unknown }).fonts
})
