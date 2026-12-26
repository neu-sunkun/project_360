import { act, cleanup, fireEvent, render, screen } from '@testing-library/react'
import { afterEach, expect, it, vi } from 'vitest'
import { PropertiesPanel } from './PropertiesPanel'

const api = vi.hoisted(() => ({ listDirectoryUsers: vi.fn(), getDirectoryUser: vi.fn() }))
vi.mock('../api/client', () => ({ api }))
afterEach(() => { cleanup(); vi.resetAllMocks() })
const id = 'entra-11111111-1111-1111-1111-111111111111-33333333-3333-3333-3333-333333333333'

function panel(type: string, values: Record<string, string> = {}, readOnly = false) {
  api.getDirectoryUser.mockResolvedValue({ id, name: 'Alice', email: 'alice@company.example', enabled: true })
  api.listDirectoryUsers.mockResolvedValue({ provider: 'entra', page: 0, size: 10, totalElements: 1,
    items: [{ id, name: 'Alice', email: 'alice@company.example', enabled: true }] })
  let selection: (event: any) => void = () => {}
  const selected = { businessObject: { $type: type, id: 'element', name: 'Step', get: (key: string) => values[key] } }
  const modeling = { updateProperties: vi.fn((_element, properties) => Object.assign(values, properties)) }
  const modeler: any = { get: (service: string) => service === 'modeling' ? modeling
    : { on: (_name: string, listener: any) => { selection = listener }, off: vi.fn() } }
  render(<PropertiesPanel modeler={modeler} reusableVersions={[]} decisionVersions={[]} readOnly={readOnly} />)
  act(() => selection({ newSelection: [selected] }))
  return { values, modeling, select: selection }
}

it('selects the stable Entra assignee and preserves expression-based assignment', async () => {
  const { values } = panel('bpmn:UserTask', { 'app:assignee': '${approverUser}' })
  expect(screen.getByLabelText('Assignee')).toHaveValue('${approverUser}')
  const browse = screen.getByRole('button', { name: 'Browse users for Assignee' })
  expect(browse).toHaveAttribute('type', 'button')
  fireEvent.click(browse)
  fireEvent.click(await screen.findByRole('button', { name: 'Select Alice' }))
  expect(values['app:assignee']).toBe(id)
  expect(screen.getByLabelText('Assignee')).toHaveValue('Alice')
  expect(screen.getByLabelText('Assignee')).toHaveAttribute('readonly')
  expect(screen.getByLabelText('Assignee')).toHaveAttribute('title', id)
  expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
  expect(browse).toHaveFocus()
  fireEvent.click(screen.getByRole('button', { name: 'Clear selection for Assignee' }))
  expect(values['app:assignee']).toBe('')
  expect(screen.getByLabelText('Assignee')).toHaveFocus()
  fireEvent.change(screen.getByLabelText('Assignee'), { target: { value: '${newApprover}' } })
  expect(values['app:assignee']).toBe('${newApprover}')
})

it('resolves a saved Entra assignee name when reopening a draft without rewriting the BPMN', async () => {
  const { values, modeling } = panel('bpmn:UserTask', { 'app:assignee': id })
  await vi.waitFor(() => expect(screen.getByLabelText('Assignee')).toHaveValue('Alice'))
  expect(values['app:assignee']).toBe(id)
  expect(modeling.updateProperties).not.toHaveBeenCalled()
})

it.each(['bpmn:ServiceTask', 'bpmn:BoundaryEvent'])('selects notification email and name for %s without changing template or groups', async type => {
  const { values } = panel(type, { 'app:action': type === 'bpmn:ServiceTask' ? 'SEND_NOTIFICATION' : 'SEND_REMINDER',
    'app:notificationTemplateKey': 'approved', 'app:notificationTemplateVersion': '2', 'app:notificationGroups': 'OPS' })
  fireEvent.click(screen.getByRole('button', { name: 'Browse users for Recipient email or expression' }))
  fireEvent.click(await screen.findByRole('button', { name: 'Select Alice' }))
  expect(values).toMatchObject({ 'app:notificationTo': 'alice@company.example', 'app:notificationRecipientName': 'Alice',
    'app:notificationTemplateKey': 'approved', 'app:notificationTemplateVersion': '2', 'app:notificationGroups': 'OPS' })
})

it('omits picker controls in immutable viewers and closes selection when changing nodes', async () => {
  const { select } = panel('bpmn:UserTask')
  fireEvent.click(screen.getByRole('button', { name: 'Browse users for Assignee' }))
  await screen.findByRole('button', { name: 'Select Alice' })
  act(() => select({ newSelection: [{ businessObject: { $type: 'bpmn:UserTask', id: 'another', get: () => '' } }] }))
  expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
  cleanup()
  const { modeling } = panel('bpmn:UserTask', { 'app:assignee': id }, true)
  expect(screen.getByRole('group', { name: 'Assignee' }).querySelector('input')).toBeNull()
  expect(await screen.findByText('Alice')).toBeInTheDocument()
  expect(screen.queryByRole('button', { name: /Browse users/ })).not.toBeInTheDocument()
  expect(modeling.updateProperties).not.toHaveBeenCalled()
})
