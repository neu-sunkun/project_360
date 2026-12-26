import { useEffect, useRef, useState } from 'react'
import Viewer from 'bpmn-js/lib/NavigatedViewer'
import 'bpmn-js/dist/assets/diagram-js.css'
import 'bpmn-js/dist/assets/bpmn-font/css/bpmn.css'
import type { BusinessCalendarSummary, NotificationTemplateSummary, NotificationTemplateVersion, PublishedDecisionVersion, ReusableVersion } from '../api/types'
import appModdle from '../bpmn/appModdle'
import { ensureBpmnDiagram } from '../bpmn/ensureBpmnDiagram'
import type { BpmnModelerLike } from '../bpmn/modelerTypes'
import { PropertiesPanel } from './PropertiesPanel'

interface Props {
  xml: string
  onError(message: string): void
  reusableVersions?: ReusableVersion[]
  decisionVersions?: PublishedDecisionVersion[]
  businessCalendars?: BusinessCalendarSummary[]
  notificationTemplates?: NotificationTemplateSummary[]
  notificationTemplateVersions?: NotificationTemplateVersion[]
}

export function BpmnReadOnlyViewer({ xml, onError, reusableVersions = [], decisionVersions = [], businessCalendars = [], notificationTemplates = [], notificationTemplateVersions = [] }: Props) {
  const container = useRef<HTMLDivElement>(null)
  const viewerRef = useRef<BpmnModelerLike | null>(null)
  const navigationRef = useRef({ enabled: false })
  const [viewer, setViewer] = useState<BpmnModelerLike | null>(null)
  const [ready, setReady] = useState(false)

  useEffect(() => {
    if (!container.current) return
    const navigation = { enabled: false }
    navigationRef.current = navigation
    const instance = new Viewer({ container: container.current, moddleExtensions: { app: appModdle }, zoomScroll: navigation }) as unknown as BpmnModelerLike
    viewerRef.current = instance
    setViewer(instance)
    setReady(false)
    // Retain click-to-inspect, but navigation starts only after an explicit +/-.
    const events = instance.get<any>('eventBus')
    events.on('element.mousedown', 1500, () => navigation.enabled ? undefined : false)
    events.on('keyboard.keydown', 1500, () => navigation.enabled ? undefined : false)
    let active = true
    let loaded = false
    function resize() {
      const canvas = instance.get<any>('canvas')
      canvas.resized?.()
      if (!navigation.enabled) canvas.zoom('fit-viewport', { x: 0, y: 0 })
    }
    const observer = typeof ResizeObserver === 'undefined' ? null : new ResizeObserver(() => {
      if (active && loaded) resize()
    })
    observer?.observe(container.current)
    const prepared = ensureBpmnDiagram(xml)
    instance.importXML(prepared.xml)
      .then(() => {
        if (!active) return
        loaded = true
        resize()
        setReady(true)
      })
      .catch((error: Error) => { if (active) onError(`Could not open published BPMN: ${error.message}`) })
    return () => {
      active = false
      observer?.disconnect()
      viewerRef.current = null
      setViewer(null)
      instance.destroy()
    }
  }, [xml, onError])

  function navigation(enabled: boolean) {
    navigationRef.current.enabled = enabled
    viewerRef.current?.get<any>('zoomScroll').toggle(enabled)
  }

  function zoomBy(delta: number) {
    const canvas = viewerRef.current?.get<any>('canvas')
    if (!canvas) return
    const current = canvas.zoom()
    const scale = typeof current === 'number' ? current : 1
    navigation(true)
    canvas.zoom(Math.min(4, Math.max(0.02, scale * (delta > 0 ? 1.15 : 1 / 1.15))))
  }

  function fit() {
    const canvas = viewerRef.current?.get<any>('canvas')
    if (!canvas) return
    navigation(false)
    canvas.resized?.()
    canvas.zoom('fit-viewport', { x: 0, y: 0 })
  }

  return <div className="bpmn-readonly-viewer">
    <div className="bpmn-readonly-canvas-wrap">
      <div className="bpmn-readonly-canvas" ref={container} aria-label="Published BPMN workflow" />
      <div className="readonly-zoom-controls" role="group" aria-label="Diagram zoom controls">
        <button type="button" aria-label="Zoom out" onClick={() => zoomBy(-0.15)} disabled={!ready}>−</button>
        <button type="button" aria-label="Zoom in" onClick={() => zoomBy(0.15)} disabled={!ready}>+</button>
        <button type="button" onClick={fit} disabled={!ready} title="Fit diagram and lock movement">Fit</button>
      </div>
    </div>
    <PropertiesPanel modeler={viewer} reusableVersions={reusableVersions} decisionVersions={decisionVersions} businessCalendars={businessCalendars} notificationTemplates={notificationTemplates} notificationTemplateVersions={notificationTemplateVersions} readOnly />
  </div>
}
