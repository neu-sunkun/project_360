import { cleanup, render, waitFor, within } from '@testing-library/react'
import { afterEach, expect, it, vi } from 'vitest'
import { DmnReadOnlyViewer } from './DmnReadOnlyViewer'

const captured = vi.hoisted(() => ({ viewer: null as any, getDirectoryUser: vi.fn() }))
vi.mock('../api/client', () => ({ api: { getDirectoryUser: captured.getDirectoryUser } }))
vi.mock('dmn-js/lib/Viewer', async importOriginal => {
  const original = await importOriginal<{ default: any }>()
  return { default: class extends original.default {
    constructor(options: any) { super(options); captured.viewer = this }
  } }
})
afterEach(cleanup)
const id = 'entra-11111111-1111-1111-1111-111111111111-22222222-2222-2222-2222-222222222222'
const xml = `<definitions xmlns="https://www.omg.org/spec/DMN/20191111/MODEL/" id="defs" name="Test" namespace="test">
<decision id="decision" name="Test"><decisionTable id="table" hitPolicy="FIRST">
<input id="input" label="Amount"><inputExpression id="expr" typeRef="number"><text>amount</text></inputExpression></input>
<output id="output" label="Approver" name="approverUser" typeRef="string" />
<rule id="rule"><inputEntry id="in"><text>-</text></inputEntry><outputEntry id="out"><text>"${id}"</text></outputEntry></rule>
<rule id="rule2"><inputEntry id="in2"><text>-</text></inputEntry><outputEntry id="out2"><text>"${id}"</text></outputEntry></rule>
</decisionTable></decision></definitions>`

it('shows names in real immutable DMN cells without installing editors or changing saved expressions', async () => {
  captured.getDirectoryUser.mockResolvedValue({ id, name: 'Tan Sin Hao' })
  const onError = vi.fn()
  const view = render(<DmnReadOnlyViewer xml={xml} onError={onError} />)
  await waitFor(() => expect(within(view.container).getAllByText('Tan Sin Hao')).toHaveLength(2))
  expect(captured.getDirectoryUser).toHaveBeenCalledTimes(1)
  expect(onError).not.toHaveBeenCalled()
  expect(view.container.querySelector('button, input, [contenteditable="true"]')).toBeNull()
  expect(view.container.textContent).not.toContain(id)
  const saved = await captured.viewer.saveXML({ format: true })
  expect(saved.xml.match(new RegExp(id, 'g'))).toHaveLength(2)
  expect(saved.xml).not.toContain('Tan Sin Hao')
})
