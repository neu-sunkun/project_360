import { afterEach, describe, expect, it, vi } from 'vitest'
import { fitAuditDialogToWorkspace } from './auditDialogLayout'

afterEach(() => { vi.restoreAllMocks(); vi.unstubAllGlobals(); document.body.replaceChildren() })

function fixture() {
  const workspace = document.createElement('main')
  const host = document.createElement('div')
  workspace.append(host); document.body.append(workspace)
  const dialog = document.createElement('dialog')
  host.attachShadow({ mode: 'open' }).append(dialog)
  let resize = () => {}
  const disconnect = vi.fn()
  const observe = vi.fn()
  vi.stubGlobal('ResizeObserver', class {
    constructor(callback: () => void) { resize = callback }
    observe = observe
    disconnect = disconnect
  })
  vi.stubGlobal('innerWidth', 1920); vi.stubGlobal('innerHeight', 1080)
  const bounds = vi.spyOn(workspace, 'getBoundingClientRect')
  const expectFrame = (left: number, top: number, width: number, height: number) => {
    for (const [property, value] of Object.entries({ left, top, width, height })) {
      expect(parseFloat(dialog.style.getPropertyValue(property))).toBeCloseTo(value)
    }
  }
  return { workspace, dialog, bounds, expectFrame, resize: () => resize(), observe, disconnect }
}

describe('Audit modal workspace sizing', () => {
  it('uses 80% of the workspace after navigation and follows repeated sidebar/viewport changes', () => {
    const f = fixture()
    f.bounds.mockReturnValue(new DOMRect(240, 56, 1680, 1024))
    const stop = fitAuditDialogToWorkspace(f.dialog)
    f.expectFrame(408, 158.4, 1344, 819.2)
    expect(f.observe).toHaveBeenCalledExactlyOnceWith(f.workspace)
    for (let cycle = 0; cycle < 3; cycle++) {
      // Collapsed sidebar: more content width without changing the viewport.
      f.bounds.mockReturnValue(new DOMRect(60, 56, 1860, 1024)); f.resize()
      f.expectFrame(246, 158.4, 1488, 819.2)
      // Short/narrow viewport clips the shell's existing minimum height.
      vi.stubGlobal('innerWidth', 600); vi.stubGlobal('innerHeight', 500)
      f.bounds.mockReturnValue(new DOMRect(60, 104, 540, 596)); window.dispatchEvent(new Event('resize'))
      f.expectFrame(114, 143.6, 432, 316.8)
      vi.stubGlobal('innerWidth', 1920); vi.stubGlobal('innerHeight', 1080)
      f.bounds.mockReturnValue(new DOMRect(240, 56, 1680, 1024)); f.resize()
      f.expectFrame(408, 158.4, 1344, 819.2)
    }
    stop()
    expect(f.disconnect).toHaveBeenCalledOnce()
    vi.stubGlobal('innerWidth', 800); window.dispatchEvent(new Event('resize'))
    f.expectFrame(408, 158.4, 1344, 819.2)
  })

  it('stays inside the visible workspace when zoom or the on-screen keyboard changes it', () => {
    const f = fixture()
    f.bounds.mockReturnValue(new DOMRect(60, 56, 1860, 1024))
    const viewport = Object.assign(new EventTarget(), { offsetLeft: 80, offsetTop: 100, width: 700, height: 400 })
    vi.stubGlobal('visualViewport', viewport)
    const stop = fitAuditDialogToWorkspace(f.dialog)
    f.expectFrame(150, 140, 560, 320)
    viewport.height = 200; viewport.dispatchEvent(new Event('resize'))
    f.expectFrame(150, 120, 560, 160)
    viewport.offsetTop = 150; viewport.dispatchEvent(new Event('scroll'))
    f.expectFrame(150, 170, 560, 160)
    stop()
    viewport.height = 400; viewport.dispatchEvent(new Event('resize'))
    f.expectFrame(150, 170, 560, 160)
  })

  it('uses the visible viewport when no shell main is available', () => {
    vi.stubGlobal('innerWidth', 400); vi.stubGlobal('innerHeight', 600)
    const dialog = document.createElement('dialog'); document.body.append(dialog)
    const stop = fitAuditDialogToWorkspace(dialog)
    expect(dialog.style.left).toBe('40px'); expect(dialog.style.top).toBe('60px')
    expect(dialog.style.width).toBe('320px'); expect(dialog.style.height).toBe('480px')
    stop()
  })
})
