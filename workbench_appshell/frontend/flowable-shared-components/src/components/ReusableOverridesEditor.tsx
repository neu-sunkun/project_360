import { useEffect, useRef, useState } from 'react'
import { api } from '../api/client'
import { overrideElements, overrideLabel, projectOverrides, type ElementOverride } from '../bpmn/reusableOverrides'
import { DirectoryUserField } from './DirectoryUserField'
import { BpmnReadOnlyViewer } from './BpmnReadOnlyViewer'

interface Props {
  workflowId: string; version: string; overrides: ElementOverride[]
  readOnly: boolean; onChange(values: ElementOverride[]): void
}
export function ReusableOverridesEditor({ workflowId, version, overrides, readOnly, onChange }: Props) {
  const [xml, setXml] = useState('')
  const [error, setError] = useState('')
  const [preview, setPreview] = useState(false)
  const previewButton = useRef<HTMLButtonElement>(null)
  const dialog = useRef<HTMLElement>(null)
  function closePreview() { setPreview(false); previewButton.current?.focus() }
  useEffect(() => {
    if (preview) dialog.current?.querySelector<HTMLButtonElement>('button')?.focus()
  }, [preview])
  useEffect(() => {
    let current = true
    setXml(''); setError(''); setPreview(false)
    if (workflowId && Number(version) > 0) api.workflowVersion(workflowId, Number(version))
      .then(item => { if (current) setXml(item.bpmnXml) })
      .catch((reason: Error) => { if (current) setError(reason.message) })
    return () => { current = false }
  }, [workflowId, version])
  const elements = overrideElements(xml)
  function change(index: number, patch: Partial<ElementOverride>) {
    onChange(overrides.map((item, i) => i === index ? { ...item, ...patch } : item))
  }
  return <fieldset className="mapping-editor">
    <legend>Overrides for this use</legend>
    <p className="help">Supply a value or a parent variable such as {'${creditTaskName}'}. Omitted values keep the reusable default. Each override applies only to this call.</p>
    {error && <p role="alert" className="alert error">{error}</p>}
    {overrides.map((item, index) => <div key={index} className="override-row">
      <label>Element<select aria-label={`Override ${index + 1} element`} disabled={readOnly} value={item.elementId}
        onChange={event => change(index, { elementId: event.target.value, property: 'name' })}>
        <option value="">Select an element</option>{elements.map(element => <option key={element.id} value={element.id}>{element.name} ({element.id})</option>)}
      </select></label>
      <label>Property<select aria-label={`Override ${index + 1} property`} disabled={readOnly} value={item.property}
        onChange={event => change(index, { property: event.target.value })}>
        {(elements.find(element => element.id === item.elementId)?.fields ?? [item.property || 'name']).map(field => <option key={field} value={field}>{overrideLabel(field)}</option>)}
      </select></label>
      {(item.property === 'assignee' || item.property === 'notificationTo') ? <DirectoryUserField
        label={`Override ${index + 1} value`} value={item.value} readOnly={readOnly} placeholder="Value or ${parentVariable}"
        onChange={value => change(index, { value })} onSelect={user => change(index, { value: item.property === 'assignee' ? user.id : user.email || '' })} />
        : <label>Value<input aria-label={`Override ${index + 1} value`} value={item.value} readOnly={readOnly}
          placeholder="Value or ${parentVariable}" onChange={event => change(index, { value: event.target.value })} /></label>}
      {!readOnly && <button type="button" onClick={() => onChange(overrides.filter((_, i) => i !== index))}>Remove override {index + 1}</button>}
    </div>)}
    {!readOnly && <button type="button" disabled={!xml} onClick={() => onChange([...overrides, { elementId: elements[0]?.id || '', property: 'name', value: '' }])}>Add override</button>}
    <button ref={previewButton} type="button" disabled={!xml} onClick={() => setPreview(true)}>View workflow with overrides</button>
    {preview && <div className="modal-backdrop"><section ref={dialog} className="modal modal-wide" role="dialog" aria-modal="true" aria-label="Reusable workflow for this use"
      onKeyDown={event => {
        if (event.key === 'Escape') { event.preventDefault(); event.stopPropagation(); closePreview() }
        if (event.key === 'Tab') {
          const controls = [...event.currentTarget.querySelectorAll<HTMLElement>('button:not(:disabled), a[href], input:not(:disabled), select:not(:disabled), [tabindex="0"]')]
          const focused = event.currentTarget.getRootNode() instanceof ShadowRoot
            ? (event.currentTarget.getRootNode() as ShadowRoot).activeElement : document.activeElement
          if (event.shiftKey && focused === controls[0]) { event.preventDefault(); controls.at(-1)?.focus() }
          else if (!event.shiftKey && focused === controls.at(-1)) { event.preventDefault(); controls[0]?.focus() }
        }
      }}>
      <h2>Reusable workflow for this use</h2><p>Parent variable references resolve when this call starts.</p>
      <button type="button" onClick={closePreview}>Close preview</button>
      <BpmnReadOnlyViewer xml={projectOverrides(xml, overrides)} onError={setError} />
    </section></div>}
  </fieldset>
}
