import { useEffect, useRef, useState } from 'react'
import Viewer from 'bpmn-js/lib/Viewer'
import NavigatedViewer from 'bpmn-js/lib/NavigatedViewer'
import type { ChildProcess } from '../api/types'
import 'bpmn-js/dist/assets/diagram-js.css'
import 'bpmn-js/dist/assets/bpmn-font/css/bpmn.css'

interface Props {
  xml: string
  completed: string[]
  active: string[]
  childProcesses?: ChildProcess[]
  onChildProcessSelect?: (child: ChildProcess) => void
  interactive?: boolean
}

const noChildren: ChildProcess[] = []

export function RuntimeViewer({ xml, completed, active, childProcesses = noChildren, onChildProcessSelect, interactive = false }: Props) {
  const containerRef = useRef<HTMLDivElement>(null)
  const viewerRef = useRef<any>(null)
  const fittedScaleRef = useRef<number | null>(null)
  const [ready, setReady] = useState(false)
  const [panEnabled, setPanEnabled] = useState(false)
  const [error, setError] = useState('')

  useEffect(() => {
    if (!containerRef.current) return
    let disposed = false
    const ViewerType = interactive ? NavigatedViewer : Viewer
    const viewer: any = new ViewerType({ container: containerRef.current })
    const container = containerRef.current
    viewerRef.current = viewer
    fittedScaleRef.current = null
    setReady(false)
    setPanEnabled(false)
    setError('')
    const canvas = viewer.get('canvas')
    const eventBus = interactive ? viewer.get('eventBus') : null
    // MoveCanvas handles mousedown at priority 500. Keep clicks available while blocking pan starts.
    const guardPan = () => { if (!canPan(canvas)) return false }
    const updatePan = () => { if (!disposed) setPanEnabled(canPan(canvas)) }
    const guardWheel = (event: WheelEvent) => {
      // At Fit, ordinary wheel input scrolls the page; deliberate pinch/Ctrl zoom remains available.
      if (!canPan(canvas) && !event.ctrlKey && !event.metaKey) event.stopPropagation()
    }
    eventBus?.on('element.mousedown', 1500, guardPan)
    eventBus?.on('canvas.viewbox.changed', updatePan)
    if (interactive) container.addEventListener('wheel', guardWheel, { capture: true, passive: true })
    viewer.importXML(xml).then(() => {
      if (disposed) return
      completed.forEach((id) => canvas.addMarker(id, 'completed'))
      active.forEach((id) => canvas.addMarker(id, 'active'))
      const elementRegistry = viewer.get('elementRegistry')
      childProcesses.forEach((child) => {
        canvas.addMarker(child.callActivityId, 'child-workflow-link')
        const graphics = elementRegistry.getGraphics(child.callActivityId) as SVGElement | undefined
        if (!graphics || !onChildProcessSelect) return
        graphics.setAttribute('role', 'button')
        graphics.setAttribute('tabindex', '0')
        graphics.setAttribute('aria-label', `Open reusable workflow ${child.workflowKey} v${child.workflowVersion}`)
        graphics.addEventListener('click', () => onChildProcessSelect(child))
        graphics.addEventListener('keydown', (event) => {
          if (event.key !== 'Enter' && event.key !== ' ') return
          event.preventDefault()
          onChildProcessSelect(child)
        })
      })
      canvas.resized?.()
      canvas.zoom('fit-viewport', { x: 0, y: 0 })
      fittedScaleRef.current = canvas.zoom()
      setPanEnabled(false)
      setReady(true)
    }).catch(() => { if (!disposed) setError('Could not display the workflow diagram') })
    return () => {
      disposed = true
      eventBus?.off('element.mousedown', guardPan)
      eventBus?.off('canvas.viewbox.changed', updatePan)
      container.removeEventListener('wheel', guardWheel, true)
      viewerRef.current = null
      viewer.destroy()
    }
  }, [xml, completed, active, childProcesses, onChildProcessSelect, interactive])

  function canPan(canvas: any) {
    const fitted = fittedScaleRef.current
    const current = canvas.zoom()
    return fitted !== null && typeof current === 'number' && Math.abs(current - fitted) > 0.0001
  }

  function zoomBy(factor: number) {
    const canvas = viewerRef.current?.get('canvas')
    if (!canvas || !ready) return
    const current = canvas.zoom()
    canvas.zoom(Math.min(4, Math.max(0.05, (typeof current === 'number' ? current : 1) * factor)))
    setPanEnabled(canPan(canvas))
  }

  function fit() {
    const canvas = viewerRef.current?.get('canvas')
    if (!canvas || !ready) return
    canvas.resized?.()
    canvas.zoom('fit-viewport', { x: 0, y: 0 })
    fittedScaleRef.current = canvas.zoom()
    setPanEnabled(false)
  }

  return <div className="runtime-viewer">
    {error && <p role="alert">{error}</p>}
    <div className={`runtime-canvas${interactive ? ` navigable-runtime-canvas${panEnabled ? ' pannable-runtime-canvas' : ' fitted-runtime-canvas'}` : ' static-runtime-canvas'}`}
      ref={containerRef} aria-label="Runtime BPMN diagram" />
    {interactive && <div className="readonly-zoom-controls" role="group" aria-label="Diagram zoom controls">
      <button type="button" aria-label="Zoom out" onClick={() => zoomBy(1 / 1.2)} disabled={!ready}>−</button>
      <button type="button" aria-label="Zoom in" onClick={() => zoomBy(1.2)} disabled={!ready}>+</button>
      <button type="button" onClick={fit} disabled={!ready}>Fit</button>
    </div>}
  </div>
}
