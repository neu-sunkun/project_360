import { forwardRef, useEffect, useImperativeHandle, useRef, useState } from 'react'
import Modeler from 'bpmn-js/lib/Modeler'
import { ensureBpmnIconFont } from '../bpmn/iconFont'
import 'bpmn-js/dist/assets/diagram-js.css'
import 'bpmn-js/dist/assets/bpmn-font/css/bpmn.css'
import type { BusinessCalendarSummary, NotificationTemplateSummary, NotificationTemplateVersion, PublishedDecisionVersion, ReusableVersion } from '../api/types'
import appModdle from '../bpmn/appModdle'
import { ensureBpmnDiagram } from '../bpmn/ensureBpmnDiagram'
import type { BpmnModelerLike } from '../bpmn/modelerTypes'
import { DesignerPalette } from './DesignerPalette'
import { PropertiesPanel } from './PropertiesPanel'
import { observeEditorContent } from './editorContent'

export interface BpmnEditorHandle {
  saveXml(): Promise<string>
  undo(): void
  redo(): void
  zoomIn(): void
  zoomOut(): void
  fit(): void
}

interface Props {
  disabled?: boolean
  xml: string
  reusableVersions: ReusableVersion[]
  decisionVersions: PublishedDecisionVersion[]
  businessCalendars?: BusinessCalendarSummary[]
  notificationTemplates?: NotificationTemplateSummary[]
  notificationTemplateVersions?: NotificationTemplateVersion[]
  onError: (message: string) => void
  onContentChange?: (xml: string | null) => void
}

export const BpmnEditor = forwardRef<BpmnEditorHandle, Props>(function BpmnEditor(
  { xml, reusableVersions, decisionVersions, businessCalendars = [], notificationTemplates = [], notificationTemplateVersions = [], onError, onContentChange, disabled = false },
  ref,
) {
  const canvasRef = useRef<HTMLDivElement>(null)
  const shellRef = useRef<HTMLDivElement>(null)
  useEffect(() => { if (shellRef.current) shellRef.current.inert = disabled }, [disabled])
  const [modeler, setModeler] = useState<BpmnModelerLike | null>(null)

  useEffect(() => {
    if (!canvasRef.current) return
    void ensureBpmnIconFont().catch(() => onError('Could not load BPMN icons. Reload the designer.'))
    const instance = new Modeler({
      container: canvasRef.current,
      moddleExtensions: { app: appModdle },
    }) as unknown as BpmnModelerLike
    // New tasks appended from bpmn-js context controls are general work too.
    instance.get<any>('eventBus').on('commandStack.shape.create.postExecute', (event: any) => {
      const shape = event.context?.shape
      if (shape?.businessObject?.$type === 'bpmn:UserTask' && !shape.businessObject.get('app:userTaskAction'))
        instance.get<any>('modeling').updateProperties(shape, { 'app:userTaskAction': 'COMPLETE' })
    })
    setModeler(instance)
    const observer = onContentChange && observeEditorContent(async () => (await instance.saveXML({ format: true })).xml, onContentChange, onError)
    let ready = false
    const changed = () => { if (ready) observer?.changed() }
    if (observer) instance.get<any>('eventBus').on('commandStack.changed', changed)
    const prepared = ensureBpmnDiagram(xml)
    instance.importXML(prepared.xml)
      .then(() => { instance.get<any>('canvas').zoom('fit-viewport');ready = true;observer?.changed() })
      .catch((error: Error) => onError(`Could not open BPMN: ${error.message}`))
    return () => {
      ready = false;observer?.destroy()
      if (observer) instance.get<any>('eventBus').off('commandStack.changed', changed)
      setModeler(null)
      instance.destroy()
    }
  }, [xml, onError, onContentChange])

  useImperativeHandle(ref, () => ({
    async saveXml() {
      if (!modeler) throw new Error('The modeler is not ready')
      const { xml: saved } = await modeler.saveXML({ format: true })
      return saved
    },
    undo() { modeler?.get<any>('commandStack').undo() },
    redo() { modeler?.get<any>('commandStack').redo() },
    zoomIn() { modeler?.get<any>('canvas').zoom(modeler.get<any>('canvas').zoom() + 0.1) },
    zoomOut() { modeler?.get<any>('canvas').zoom(modeler.get<any>('canvas').zoom() - 0.1) },
    fit() { modeler?.get<any>('canvas').zoom('fit-viewport') },
  }), [modeler])

  return (
    <div className="designer-shell" ref={shellRef} aria-busy={disabled}>
      <DesignerPalette modeler={modeler} />
      <div className="bpmn-canvas" ref={canvasRef} aria-label="BPMN canvas" />
      <PropertiesPanel modeler={modeler} reusableVersions={reusableVersions} decisionVersions={decisionVersions} businessCalendars={businessCalendars} notificationTemplates={notificationTemplates} notificationTemplateVersions={notificationTemplateVersions} />
    </div>
  )
})
