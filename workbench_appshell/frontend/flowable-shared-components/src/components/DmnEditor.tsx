import { forwardRef, useEffect, useImperativeHandle, useRef, useState } from 'react'
import DmnModeler from 'dmn-js/lib/Modeler'
import { bindDmnShadowEvents } from '../dmn/shadowEvents'
import { nativeHeaderEditing } from '../dmn/headerEditing'
import { ruleRowActions } from '../dmn/ruleRowActions'
import { createDmnUserModule, dmnUserModdle } from '../dmn/userSelection'
import { DirectoryUserPicker } from './DirectoryUserPicker'
import { api } from '../api/client'
import { observeEditorContent } from './editorContent'
import type { DirectoryUser } from '../api/types'
import 'dmn-js/dist/assets/dmn-js-shared.css'
import 'dmn-js/dist/assets/dmn-js-drd.css'
import 'dmn-js/dist/assets/dmn-js-decision-table.css'
import 'dmn-js/dist/assets/dmn-js-decision-table-controls.css'

export interface DmnEditorHandle { saveXml(): Promise<string> }
interface Selection {
  entry: { text?: string }
  output: { name: string; get(name: string): unknown }
  modeling: { editCell(entry: unknown, text: string): void }
  rule: number
  trigger: HTMLElement
}
export const DmnEditor = forwardRef<DmnEditorHandle, { xml: string; onError(message: string): void; onContentChange?(xml: string | null): void }>(
  function DmnEditor({ xml, onError, onContentChange }, ref) {
    const canvas = useRef<HTMLDivElement>(null)
    const modeler = useRef<DmnModeler | null>(null)
    const [selection, setSelection] = useState<Selection | null>(null)
    const [error, setError] = useState('')
    const [busy, setBusy] = useState(false)
    const activeSelection = useRef(selection)
    activeSelection.current = selection
    useEffect(() => {
      if (!canvas.current) return
      const unbindEvents = bindDmnShadowEvents(canvas.current)
      const lookups = new Map<string, Promise<DirectoryUser>>()
      const lookup = (id: string) => {
        if (!lookups.has(id)) lookups.set(id, api.getDirectoryUser(id))
        return lookups.get(id)!
      }
      const instance = new DmnModeler({ container: canvas.current,
        moddleExtensions: { directory: dmnUserModdle },
        decisionTable: { additionalModules: [nativeHeaderEditing, ruleRowActions, createDmnUserModule(
          (value: Selection) => { setError(''); setSelection(value) }, lookup)] },
      })
      modeler.current = instance
      const observer = onContentChange && observeEditorContent(async () => (await instance.saveXML({ format: true })).xml, onContentChange, onError)
      let ready = false
      if (observer) instance.on('viewer.created', ({ viewer }: { viewer: { on(event: string, callback: () => void): void } }) => {
        viewer.on('commandStack.changed', () => { if (ready) observer.changed() })
      })
      instance.importXML(xml).then(() => { ready = true;observer?.changed() }).catch((error: Error) => onError(`Could not open DMN: ${error.message}`))
      return () => { ready = false;observer?.destroy();activeSelection.current = null; modeler.current = null; instance.destroy(); unbindEvents() }
    }, [xml, onError, onContentChange])
    useImperativeHandle(ref, () => ({
      async saveXml() {
        if (!modeler.current) throw new Error('The DMN modeler is not ready')
        return (await modeler.current.saveXML({ format: true })).xml
      },
    }), [])
    function close() { selection?.trigger.focus(); setSelection(null); setError('') }
    function clear() {
      if (!selection || busy || !modeler.current) return
      if (selection.output.get('directory:userSelection') !== 'directory') return
      selection.modeling.editCell(selection.entry, 'null')
      close()
    }
    async function select(user: DirectoryUser) {
      const current = selection
      if (!current || busy) return
      setBusy(true); setError('')
      try {
        const available = await api.getDirectoryUser(user.id)
        if (activeSelection.current !== current || !modeler.current) return
        if (current.output.get('directory:userSelection') !== 'directory') throw new Error('The column changed; reopen the user picker')
        current.modeling.editCell(current.entry, JSON.stringify(available.id))
        close()
      } catch (reason) {
        if (activeSelection.current === current) setError(reason instanceof Error ? reason.message : 'Could not select user')
      } finally { setBusy(false) }
    }
    return <div className="dmn-directory-shell">
      <div className="dmn-canvas" ref={canvas} aria-label="DMN decision table editor" />
      {selection && <div className="dmn-user-selection">
        <DirectoryUserPicker onSelect={user => void select(user)} onClose={close} onClear={busy ? undefined : clear} />
        {busy && <p className="alert" role="status">Checking selected user…</p>}
        {error && <p className="alert error" role="alert">{error}</p>}
      </div>}
    </div>
  },
)
