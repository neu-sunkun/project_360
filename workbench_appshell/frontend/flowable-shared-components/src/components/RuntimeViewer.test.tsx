import { act, cleanup, fireEvent, render, waitFor } from '@testing-library/react'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { RuntimeViewer } from './RuntimeViewer'

const viewer = vi.hoisted(() => ({
  importXML: vi.fn().mockResolvedValue({}),
  destroy: vi.fn(),
  addMarker: vi.fn(),
  resized: vi.fn(),
  zoom: vi.fn(),
  getGraphics: vi.fn(),
  setAttribute: vi.fn(),
  addEventListener: vi.fn(),
  navigated: vi.fn(),
  on: vi.fn(),
  off: vi.fn(),
}))

vi.mock('bpmn-js/lib/Viewer', () => ({
  default: class {
    importXML = viewer.importXML
    destroy = viewer.destroy
    get = (service: string) => service === 'elementRegistry'
      ? { getGraphics: viewer.getGraphics }
      : { addMarker: viewer.addMarker, resized: viewer.resized, zoom: viewer.zoom }
  },
}))
vi.mock('bpmn-js/lib/NavigatedViewer', () => ({
  default: class {
    constructor() { viewer.navigated() }
    importXML = viewer.importXML
    destroy = viewer.destroy
    get = (service: string) => service === 'eventBus'
      ? { on: viewer.on, off: viewer.off }
      : service === 'elementRegistry' ? { getGraphics: viewer.getGraphics }
        : { addMarker: viewer.addMarker, resized: viewer.resized, zoom: viewer.zoom }
  },
}))
afterEach(cleanup)

describe('fixed runtime workflow diagram', () => {
  beforeEach(() => {
    vi.clearAllMocks()
    viewer.importXML.mockResolvedValue({})
    viewer.zoom.mockReset()
  })

  it('fits and highlights the diagram using the non-navigable viewer', async () => {
    const result = render(<RuntimeViewer xml="<definitions />" completed={['finished']} active={['current']} />)

    await waitFor(() => expect(viewer.importXML).toHaveBeenCalledWith('<definitions />'))
    expect(viewer.addMarker).toHaveBeenCalledWith('finished', 'completed')
    expect(viewer.addMarker).toHaveBeenCalledWith('current', 'active')
    expect(viewer.resized).toHaveBeenCalled()
    expect(viewer.zoom).toHaveBeenCalledWith('fit-viewport', { x: 0, y: 0 })
    expect(result.getByLabelText('Runtime BPMN diagram')).toHaveClass('static-runtime-canvas')
    expect(result.queryByRole('group', { name: 'Diagram zoom controls' })).not.toBeInTheDocument()
    expect(viewer.navigated).not.toHaveBeenCalled()
  })

  it('makes only executed reusable workflow steps selectable', async () => {
    const onChildProcessSelect = vi.fn()
    viewer.getGraphics.mockReturnValue({ setAttribute: viewer.setAttribute, addEventListener: viewer.addEventListener })
    const child = { callActivityId: 'approvalFlow', processInstanceId: 'process-child',
      workflowKey: 'approvalFlow', workflowVersion: 1, status: 'RUNNING' }
    render(<RuntimeViewer xml="<definitions />" completed={[]} active={['approvalFlow']}
      childProcesses={[child]} onChildProcessSelect={onChildProcessSelect} />)

    await waitFor(() => expect(viewer.getGraphics).toHaveBeenCalledWith('approvalFlow'))
    expect(viewer.addMarker).toHaveBeenCalledWith('approvalFlow', 'child-workflow-link')
    expect(viewer.setAttribute).toHaveBeenCalledWith('role', 'button')
    expect(viewer.setAttribute).toHaveBeenCalledWith('tabindex', '0')
    expect(viewer.setAttribute).toHaveBeenCalledWith('aria-label', 'Open reusable workflow approvalFlow v1')
    const select = viewer.addEventListener.mock.calls.find(([event]) => event === 'click')?.[1]
    select()
    expect(onChildProcessSelect).toHaveBeenCalledWith(child)
  })

  it('zooms and fits the execution diagram without recreating its read-only viewer', async () => {
    let scale = 0.5
    viewer.zoom.mockImplementation((value?: number | string) => {
      if (typeof value === 'number') scale = value
      if (value === 'fit-viewport') scale = 0.5
      return scale
    })
    const result = render(<form><RuntimeViewer xml="<definitions />" completed={['finished']} active={['current']} interactive /></form>)
    await waitFor(() => expect(result.getByRole('button', { name: 'Zoom in' })).toBeEnabled())
    expect(viewer.navigated).toHaveBeenCalledTimes(1)
    expect(result.getByLabelText('Runtime BPMN diagram')).not.toHaveClass('static-runtime-canvas')
    fireEvent.click(result.getByRole('button', { name: 'Zoom in' }))
    expect(scale).toBeCloseTo(0.6)
    fireEvent.click(result.getByRole('button', { name: 'Zoom out' }))
    expect(scale).toBeCloseTo(0.5)
    scale = 4
    fireEvent.click(result.getByRole('button', { name: 'Zoom in' }))
    expect(scale).toBe(4)
    scale = 0.05
    fireEvent.click(result.getByRole('button', { name: 'Zoom out' }))
    expect(scale).toBe(0.05)
    fireEvent.click(result.getByRole('button', { name: 'Fit' }))
    expect(scale).toBe(0.5)
    expect(viewer.importXML).toHaveBeenCalledTimes(1)
    expect(result.getByRole('button', { name: 'Zoom in' })).toHaveAttribute('type', 'button')
    expect(viewer.addMarker).toHaveBeenCalledWith('current', 'active')
  })

  it('ignores a diagram import that finishes after the viewer closes', async () => {
    let finish!: (value: object) => void
    viewer.importXML.mockImplementationOnce(() => new Promise(resolve => { finish = resolve }))
    const result = render(<RuntimeViewer xml="<definitions />" completed={[]} active={[]} interactive />)
    expect(result.getByRole('button', { name: 'Zoom in' })).toBeDisabled()
    result.unmount()
    await act(async () => finish({}))
    expect(viewer.zoom).not.toHaveBeenCalled()
    expect(viewer.destroy).toHaveBeenCalledTimes(1)
  })

  it('locks dragging at Fit and unlocks it only at a changed zoom scale', async () => {
    let scale = 0.5
    viewer.zoom.mockImplementation((value?: number | string) => {
      if (typeof value === 'number') scale = value
      if (value === 'fit-viewport') scale = 0.5
      return scale
    })
    const result = render(<RuntimeViewer xml="<definitions />" completed={[]} active={[]} interactive />)
    await waitFor(() => expect(result.getByRole('button', { name: 'Zoom in' })).toBeEnabled())
    const diagram = result.getByLabelText('Runtime BPMN diagram')
    const guardPan = viewer.on.mock.calls.find(([name]) => name === 'element.mousedown')?.[2]
    const changed = viewer.on.mock.calls.find(([name]) => name === 'canvas.viewbox.changed')?.[1]
    expect(viewer.on).toHaveBeenCalledWith('element.mousedown', 1500, expect.any(Function))
    expect(guardPan()).toBe(false)
    expect(diagram).toHaveClass('fitted-runtime-canvas')

    fireEvent.click(result.getByRole('button', { name: 'Zoom in' }))
    expect(guardPan()).toBeUndefined()
    expect(diagram).toHaveClass('pannable-runtime-canvas')
    fireEvent.click(result.getByRole('button', { name: 'Zoom out' }))
    expect(guardPan()).toBe(false)
    expect(diagram).toHaveClass('fitted-runtime-canvas')

    fireEvent.click(result.getByRole('button', { name: 'Zoom out' }))
    expect(guardPan()).toBeUndefined()
    fireEvent.click(result.getByRole('button', { name: 'Fit' }))
    expect(guardPan()).toBe(false)
    // Wheel/pinch zoom changes also unlock pan, even before the delayed canvas event arrives.
    scale = 0.8
    expect(guardPan()).toBeUndefined()
    act(() => changed())
    expect(diagram).toHaveClass('pannable-runtime-canvas')
    fireEvent.click(result.getByRole('button', { name: 'Fit' }))
    act(() => changed())
    expect(guardPan()).toBe(false)
    expect(diagram).toHaveClass('fitted-runtime-canvas')
    result.unmount()
    expect(viewer.off).toHaveBeenCalledWith('element.mousedown', guardPan)
    expect(viewer.off).toHaveBeenCalledWith('canvas.viewbox.changed', changed)
  })

  it('keeps page scrolling at Fit while preserving deliberate zoom and resized-diagram wheel navigation', async () => {
    let scale = 0.5
    viewer.zoom.mockImplementation((value?: number | string) => {
      if (typeof value === 'number') scale = value
      if (value === 'fit-viewport') scale = 0.5
      return scale
    })
    const result = render(<RuntimeViewer xml="<definitions />" completed={[]} active={[]} interactive />)
    await waitFor(() => expect(result.getByRole('button', { name: 'Zoom in' })).toBeEnabled())
    const diagram = result.getByLabelText('Runtime BPMN diagram')
    const content = document.createElement('div')
    diagram.appendChild(content)
    const wheelNavigation = vi.fn()
    diagram.addEventListener('wheel', wheelNavigation)
    const pageScroll = new WheelEvent('wheel', { bubbles: true, cancelable: true, deltaY: 100 })
    content.dispatchEvent(pageScroll)
    expect(wheelNavigation).not.toHaveBeenCalled()
    expect(pageScroll.defaultPrevented).toBe(false)
    fireEvent.wheel(content, { ctrlKey: true, deltaY: 100 })
    expect(wheelNavigation).toHaveBeenCalledTimes(1)
    fireEvent.click(result.getByRole('button', { name: 'Zoom in' }))
    fireEvent.wheel(content, { deltaY: 100 })
    expect(wheelNavigation).toHaveBeenCalledTimes(2)
    fireEvent.click(result.getByRole('button', { name: 'Fit' }))
    fireEvent.wheel(content, { deltaY: 100 })
    expect(wheelNavigation).toHaveBeenCalledTimes(2)
  })
})
