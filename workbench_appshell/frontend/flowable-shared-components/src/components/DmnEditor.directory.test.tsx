import { createRef } from 'react'
import { cleanup, fireEvent, render, waitFor, within, act } from '@testing-library/react'
import { afterEach, expect, it, vi } from 'vitest'
import { DmnEditor, type DmnEditorHandle } from './DmnEditor'

const api = vi.hoisted(() => ({
  listDirectoryUsers: vi.fn().mockResolvedValue({ provider: 'local', page: 0, size: 10, totalElements: 2,
    items: [{ id: 'local-alice', name: 'Alice Tan', email: 'alice@example.com', enabled: true },
      { id: 'local-no-email', name: 'No Email', email: null, enabled: true }] }),
  getDirectoryUser: vi.fn().mockResolvedValue({ id: 'local-alice', name: 'Alice Tan', email: 'alice@example.com', enabled: true }),
}))
vi.mock('../api/client', () => ({ api }))
afterEach(cleanup)
const xml = `<definitions xmlns="https://www.omg.org/spec/DMN/20191111/MODEL/" id="defs" name="Test" namespace="test">
  <decision id="decision" name="Test"><decisionTable id="table" hitPolicy="FIRST">
  <input id="input" label="Amount"><inputExpression id="expr" typeRef="number"><text>amount</text></inputExpression></input>
  <output id="output" label="Approver" name="approverUser" typeRef="string" />
  <rule id="rule"><inputEntry id="in"><text>-</text></inputEntry><outputEntry id="out"><text></text></outputEntry></rule>
  </decisionTable></decision></definitions>`

it.each(['local', 'entra'])('selects a %s directory output and user inside Shadow DOM, saves and reopens the selection', async (provider) => {
  const selectedId = provider === 'local' ? 'local-alice' : 'entra-11111111-1111-1111-1111-111111111111-33333333-3333-3333-3333-333333333333'
  const user = { id: selectedId, name: 'Alice Tan', email: 'alice@example.com', enabled: true }
  api.listDirectoryUsers.mockResolvedValue({ provider, page: 0, size: 10, totalElements: 2,
    items: [user, { id: 'no-email', name: 'No Email', email: null, enabled: true }] })
  api.getDirectoryUser.mockResolvedValue(user)
  const host = document.createElement('div'); document.body.append(host)
  const shadow = host.attachShadow({ mode: 'open' })
  const container = document.createElement('div'); shadow.append(container)
  const ref = createRef<DmnEditorHandle>()
  const onError = vi.fn()
  const view = render(<DmnEditor ref={ref} xml={xml} onError={onError} />, { container })
  try {
    await waitFor(() => expect(container.querySelector('th.output-cell')).not.toBeNull())
    fireEvent(container.querySelector('th.output-cell')!, new MouseEvent('dblclick', { bubbles: true, composed: true }))
    const type = await within(container).findByRole('combobox', { name: 'Output type' })
    expect(within(container).getAllByRole('combobox', { name: 'Output type' })).toHaveLength(1)
    fireEvent.change(type, { target: { value: 'directory-user' } })
    const pick = await within(container).findByRole('button', { name: 'Select user for approverUser, rule 1' })
    fireEvent.click(pick)
    expect(await within(container).findByRole('button', { name: 'Select No Email' })).toBeDisabled()
    fireEvent.click(await within(container).findByRole('button', { name: 'Select Alice Tan' }))
    await waitFor(() => expect(within(container).queryByRole('dialog')).not.toBeInTheDocument())
    let saved = ''
    await act(async () => { saved = await ref.current!.saveXml() })
    expect(saved).toContain('directory:userSelection="directory"')
    expect(saved).toContain('typeRef="string"')
    expect(saved).toContain(JSON.stringify(selectedId))
    expect(saved).not.toContain('alice@example.com')
    view.rerender(<DmnEditor key="reopened" ref={ref} xml={saved} onError={onError} />)
    expect(await within(container).findByRole('button', { name: 'Select user for approverUser, rule 1' })).toHaveTextContent('Alice Tan')
    fireEvent.click(within(container).getByRole('button', { name: 'Select user for approverUser, rule 1' }))
    fireEvent.click(await within(container).findByRole('button', { name: 'Clear selection' }))
    await waitFor(() => expect(within(container).queryByRole('dialog')).not.toBeInTheDocument())
    expect(within(container).getByRole('button', { name: 'Select user for approverUser, rule 1' })).toHaveTextContent('Select user')
    await act(async () => { saved = await ref.current!.saveXml() })
    expect(saved).toContain('<text>null</text>')
    expect(saved).not.toContain(JSON.stringify(selectedId))
    view.rerender(<DmnEditor key="cleared" ref={ref} xml={saved} onError={onError} />)
    expect(await within(container).findByRole('button', { name: 'Select user for approverUser, rule 1' })).toHaveTextContent('Select user')
    fireEvent.click(within(container).getByRole('button', { name: 'Select user for approverUser, rule 1' }))
    fireEvent.click(await within(container).findByRole('button', { name: 'Select Alice Tan' }))
    await waitFor(() => expect(within(container).queryByRole('dialog')).not.toBeInTheDocument())
    await act(async () => { saved = await ref.current!.saveXml() })
    expect(saved).toContain(JSON.stringify(selectedId))
    expect(onError).not.toHaveBeenCalled()
  } finally { view.unmount(); host.remove() }
})
