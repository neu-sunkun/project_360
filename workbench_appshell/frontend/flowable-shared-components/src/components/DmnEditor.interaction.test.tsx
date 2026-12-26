import DmnModeler from 'dmn-js/lib/Modeler'
import { bindDmnShadowEvents } from '../dmn/shadowEvents'
import { nativeHeaderEditing } from '../dmn/headerEditing'
import { fireEvent, waitFor } from '@testing-library/react'
import { expect, it } from 'vitest'

it('renames and removes added output columns inside a mounted Shadow DOM', async () => {
  const host = document.createElement('div')
  document.body.append(host)
  const shadow = host.attachShadow({ mode: 'open' })
  const canvas = document.createElement('div'); shadow.append(canvas)
  const unbind = bindDmnShadowEvents(canvas)
  const modeler = new DmnModeler({ container: canvas, decisionTable: { additionalModules: [nativeHeaderEditing] } })
  try {
    await modeler.importXML(`<definitions xmlns="https://www.omg.org/spec/DMN/20191111/MODEL/" id="defs" name="Test" namespace="test">
      <decision id="decision" name="Test"><decisionTable id="table" hitPolicy="FIRST">
      <input id="input" label="Input"><inputExpression id="expr" typeRef="string"><text>input</text></inputExpression></input>
      <output id="output" label="Result" name="result" typeRef="string" />
      </decisionTable></decision></definitions>`)
    const header = canvas.querySelector('th.output-cell')!
    expect(header).not.toBeNull()
    fireEvent(header, new MouseEvent('dblclick', { bubbles: true, composed: true }))
    await waitFor(() => expect(canvas.querySelector('.ref-output-editor')).not.toBeNull())
    const label = canvas.querySelector<HTMLInputElement>('.dms-output-label')!
    expect(label.tagName).toBe('INPUT')
    label.focus()
    // Type at the current caret through repeated Inferno/modeling updates.
    fireEvent.input(label, { target: { value: '' } })
    for (const letter of 'Approval result') {
      const caret = label.selectionStart!
      const value = label.value.slice(0, caret) + letter + label.value.slice(caret)
      fireEvent.input(label, { target: { value } })
      expect(canvas.querySelector('.dms-output-label')).toBe(label)
      expect(label.selectionStart).toBe(caret + 1)
    }
    expect(label.value).toBe('Approval result')
    await waitFor(async () => expect((await modeler.saveXML({ format: true })).xml).toContain('label="Approval result"'))
    expect(label.selectionStart).toBe('Approval result'.length)
    label.setSelectionRange(8, 8)
    fireEvent.input(label, { target: { value: 'Approval final result', selectionStart: 14, selectionEnd: 14 } })
    await waitFor(async () => expect((await modeler.saveXML({ format: true })).xml).toContain('label="Approval final result"'))
    expect(label.selectionStart).toBe(14)
    const inputHeader = canvas.querySelector('th.input-cell')!
    fireEvent(inputHeader, new MouseEvent('dblclick', { bubbles: true, composed: true }))
    const inputLabel = canvas.querySelector<HTMLInputElement>('.dms-input-label')!
    expect(inputLabel.tagName).toBe('INPUT')
    inputLabel.focus()
    fireEvent.input(inputLabel, { target: { value: 'Request amount' } })
    await waitFor(async () => expect((await modeler.saveXML({ format: true })).xml).toContain('label="Request amount"'))
    expect(inputLabel.selectionStart).toBe('Request amount'.length)
    fireEvent(header, new MouseEvent('contextmenu', { bubbles: true, composed: true }))
    await waitFor(() => expect(canvas.querySelector('.context-menu-entry-add-output-right')).not.toBeNull())
    const add = canvas.querySelector('.context-menu-entry-add-output-right')!
    fireEvent(add, new MouseEvent('mousedown', { bubbles: true, composed: true }))
    fireEvent(add, new MouseEvent('click', { bubbles: true, composed: true }))
    await waitFor(() => expect(canvas.querySelectorAll('th.output-cell')).toHaveLength(2))
    const added = canvas.querySelectorAll('th.output-cell')[1]
    fireEvent(added, new MouseEvent('dblclick', { bubbles: true, composed: true }))
    await waitFor(() => expect(canvas.querySelector('.ref-output-name')).not.toBeNull())
    const name = canvas.querySelector('.ref-output-name')!
    fireEvent(name, new MouseEvent('mousedown', { bubbles: true, composed: true }))
    fireEvent.input(name, { target: { value: 'approverGroup' } })
    await waitFor(async () => expect((await modeler.saveXML({ format: true })).xml).toContain('name="approverGroup"'))
    fireEvent(added, new MouseEvent('contextmenu', { bubbles: true, composed: true }))
    await waitFor(() => expect(canvas.querySelector('.context-menu-entry-remove-output')).not.toBeNull())
    const remove = canvas.querySelector('.context-menu-entry-remove-output')!
    fireEvent(remove, new MouseEvent('mousedown', { bubbles: true, composed: true }))
    fireEvent(remove, new MouseEvent('click', { bubbles: true, composed: true }))
    await waitFor(() => expect(canvas.querySelectorAll('th.output-cell')).toHaveLength(1))
    expect((await modeler.saveXML({ format: true })).xml.match(/<output /g)).toHaveLength(1)
  } finally { modeler.destroy(); unbind(); host.remove() }
})
