import { createRef } from 'react'
import { act, cleanup, fireEvent, render, waitFor, within } from '@testing-library/react'
import { afterEach, expect, it, vi } from 'vitest'
import { DmnEditor, type DmnEditorHandle } from './DmnEditor'

afterEach(cleanup)
const xml = `<definitions xmlns="https://www.omg.org/spec/DMN/20191111/MODEL/" id="defs" name="Test" namespace="test">
  <decision id="decision" name="Test"><decisionTable id="table" hitPolicy="FIRST">
  <input id="input"><inputExpression id="expr" typeRef="string"><text>orderType</text></inputExpression></input>
  <output id="output" name="department" typeRef="string" />
  <rule id="buy"><inputEntry id="buyIn"><text>"buy"</text></inputEntry><outputEntry id="buyOut"><text>"settlement"</text></outputEntry></rule>
  <rule id="sell"><inputEntry id="sellIn"><text>"sell"</text></inputEntry><outputEntry id="sellOut"><text>"contract"</text></outputEntry></rule>
  <rule id="extra"><inputEntry id="extraIn"><text>-</text></inputEntry><outputEntry id="extraOut"><text></text></outputEntry></rule>
  </decisionTable></decision></definitions>`

it('opens row actions in Shadow DOM, removes only the selected rule and supports undo', async () => {
  const host = document.createElement('div'); document.body.append(host)
  const shadow = host.attachShadow({ mode: 'open' })
  const container = document.createElement('div'); shadow.append(container)
  const ref = createRef<DmnEditorHandle>()
  const onError = vi.fn()
  const onContentChange = vi.fn()
  const submit = vi.fn(event => event.preventDefault())
  const view = render(<form onSubmit={submit}><DmnEditor ref={ref} xml={xml} onError={onError} onContentChange={onContentChange} /></form>, { container })
  async function savedXml() {
    let saved = ''
    await act(async () => { saved = await ref.current!.saveXml() })
    return saved
  }
  try {
    const row = await within(container).findByRole('button', { name: 'Row 3 actions' })
    expect(row).toHaveAttribute('type', 'button')
    expect(container.querySelectorAll('tbody td.rule-index')).toHaveLength(3)
    row.focus()
    fireEvent.keyDown(row, { key: 'Enter', keyCode: 13, bubbles: true, composed: true })
    expect(container.querySelectorAll('tbody td.rule-index')).toHaveLength(3)
    fireEvent.click(row)
    fireEvent.click(await within(container).findByRole('menuitem', { name: 'Remove rule' }))
    await waitFor(() => expect(container.querySelectorAll('tbody td.rule-index')).toHaveLength(2))
    const saved = await savedXml()
    expect(saved).toContain('id="buy"')
    expect(saved).toContain('id="sell"')
    expect(saved).not.toContain('id="extra"')
    await waitFor(() => expect(onContentChange).toHaveBeenLastCalledWith(expect.not.stringContaining('id="extra"')))
    fireEvent.keyDown(container.querySelector('.tjs-container')!, { key: 'z', keyCode: 90, ctrlKey: true, bubbles: true, composed: true })
    await waitFor(() => expect(container.querySelectorAll('tbody td.rule-index')).toHaveLength(3))
    expect(await savedXml()).toContain('id="extra"')
    await waitFor(() => expect(onContentChange).toHaveBeenLastCalledWith(expect.stringContaining('id="extra"')))
    // Renumbering and a middle-row deletion must target the clicked rule.
    fireEvent.click(within(container).getByRole('button', { name: 'Row 2 actions' }))
    fireEvent.click(await within(container).findByRole('menuitem', { name: 'Remove rule' }))
    await waitFor(() => expect(container.querySelectorAll('tbody td.rule-index')).toHaveLength(2))
    expect(await savedXml()).not.toContain('id="sell"')
    expect(await savedXml()).toContain('id="extra"')
    expect(submit).not.toHaveBeenCalled()
    expect(onError).not.toHaveBeenCalled()
  } finally { view.unmount(); host.remove() }
})
