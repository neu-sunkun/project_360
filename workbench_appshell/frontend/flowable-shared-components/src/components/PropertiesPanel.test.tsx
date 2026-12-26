import { act, cleanup, fireEvent, render, screen } from '@testing-library/react'
import { afterEach, expect, it, vi } from 'vitest'
import { PropertiesPanel } from './PropertiesPanel'
import { configureWorkflowPlatformRuntime } from '../platform/runtime'
import type { BpmnElement } from '../bpmn/modelerTypes'

afterEach(() => { cleanup(); configureWorkflowPlatformRuntime({}) })

function renderUserTask(values: Record<string, string> = {}, readOnly = false) {
  const selected: BpmnElement = {
    id: 'task', type: 'bpmn:UserTask',
    businessObject: { $type: 'bpmn:UserTask', id: 'task', name: 'Work', get: key => values[key] },
  }
  let selection: (event: Record<string, unknown>) => void = () => {}
  const modeling = { updateProperties: vi.fn((_element, properties) => Object.assign(values, properties)) }
  const modeler = {
    importXML: vi.fn(), saveXML: vi.fn(), destroy: vi.fn(),
    get: <T,>(service: string) => (service === 'modeling' ? modeling : {
      on: (_name: string, listener: typeof selection) => { selection = listener }, off: vi.fn(),
    }) as T,
  }
  configureWorkflowPlatformRuntime({
    fetcher: async () => new Response(JSON.stringify([{ code: 'pif_ops', label: 'PIF Ops' }])),
  })
  render(<PropertiesPanel modeler={modeler} reusableVersions={[]} decisionVersions={[]} readOnly={readOnly} />)
  act(() => selection({ newSelection: [selected] }))
  return values
}

it('lets an author explicitly convert legacy draft tasks to general work without approval actions', () => {
  const values = renderUserTask()
  fireEvent.change(screen.getByLabelText('Task purpose'), { target: { value: 'WORK' } })
  const actions = screen.getByLabelText('User task action')
  expect(actions.textContent).not.toContain('Approval')
  fireEvent.change(actions, { target: { value: 'ACKNOWLEDGE' } })
  expect(values['app:userTaskAction']).toBe('ACKNOWLEDGE')
})

it('tick shows picker', async () => {
  const values = renderUserTask()
  const checkbox = screen.getByRole('checkbox', { name: 'Check required role?' })
  expect(checkbox).toHaveAccessibleDescription('Checked only when the case is created by an external application')
  expect(checkbox).not.toBeChecked()
  expect(screen.queryByRole('combobox', { name: 'Required role' })).not.toBeInTheDocument()

  fireEvent.click(checkbox)
  const picker = screen.getByRole('combobox', { name: 'Required role' })
  expect(values['app:checkRequiredRole']).toBe('true')
  expect(values['app:requiredRole']).toBeUndefined()
  await screen.findByRole('option', { name: 'PIF Ops' })
  fireEvent.change(picker, { target: { value: 'pif_ops' } })
  expect(values['app:requiredRole']).toBe('pif_ops')
})

it('untick clears both attributes', () => {
  const values = renderUserTask({ 'app:checkRequiredRole': 'true', 'app:requiredRole': 'pif_ops' })
  fireEvent.click(screen.getByRole('checkbox', { name: 'Check required role?' }))
  expect(screen.queryByRole('combobox', { name: 'Required role' })).not.toBeInTheDocument()
  expect(values['app:checkRequiredRole']).toBeUndefined()
  expect(values['app:requiredRole']).toBeUndefined()
})

it('read-only disables both controls', async () => {
  renderUserTask({ 'app:checkRequiredRole': 'true', 'app:requiredRole': 'pif_ops' }, true)
  expect(screen.getByRole('checkbox', { name: 'Check required role?' })).toBeDisabled()
  await screen.findByRole('option', { name: 'PIF Ops' })
  expect(screen.getByRole('combobox', { name: 'Required role' })).toBeDisabled()
})
