import { act, cleanup, fireEvent, render, screen } from '@testing-library/react'
import { afterEach, expect, it, vi } from 'vitest'
import { PropertiesPanel } from './PropertiesPanel'
import { overrideElements, projectOverrides } from '../bpmn/reusableOverrides'
const api = vi.hoisted(() => ({ workflowVersion: vi.fn() }))
vi.mock('../api/client', () => ({ api }))
const xml = `<bpmn:definitions xmlns:bpmn="http://www.omg.org/spec/BPMN/20100524/MODEL" xmlns:app="https://uobkh.example/workflow-platform/bpmn"><bpmn:process id="p"><bpmn:startEvent id="start"/><bpmn:userTask id="work" name="General work" app:userTaskAction="COMPLETE"/><bpmn:boundaryEvent id="reminder" name="Notify" app:action="SEND_REMINDER"/><bpmn:endEvent id="end" name="Done"/></bpmn:process></bpmn:definitions>`
afterEach(() => { cleanup(); vi.resetAllMocks() })
function panel(type: string, values: Record<string, string>) {
  let selection: (event: any) => void = () => {}
  const selected = { businessObject: { $type: type, id: 'call', name: 'Use flow', get: (key: string) => values[key] } }
  const modeling = { updateProperties: vi.fn((_element, properties) => Object.assign(values, properties)) }
  const modeler: any = { get: (service: string) => service === 'modeling' ? modeling
    : { on: (_name: string, callback: any) => { selection = callback }, off: vi.fn() } }
  render(<PropertiesPanel modeler={modeler} reusableVersions={[]} decisionVersions={[]} />)
  act(() => selection({ newSelection: [selected] }))
}
it('edits overrides against the exact reusable version and saves supplied event names', async () => {
  api.workflowVersion.mockResolvedValue({ bpmnXml: xml })
  const values = { 'app:reusableWorkflowId': 'child', 'app:reusableWorkflowVersion': '7', 'app:elementOverrides': '[]' }
  panel('bpmn:CallActivity', values)
  await vi.waitFor(() => expect(screen.getByRole('button', { name: 'Add override' })).toBeEnabled())
  fireEvent.click(screen.getByRole('button', { name: 'Add override' }))
  fireEvent.change(screen.getByLabelText('Override 1 element'), { target: { value: 'end' } })
  fireEvent.change(screen.getByLabelText('Override 1 value'), { target: { value: 'Credit completed' } })
  expect(api.workflowVersion).toHaveBeenCalledWith('child', 7)
  expect(JSON.parse(values['app:elementOverrides'])).toEqual([{ elementId: 'end', property: 'name', value: 'Credit completed' }])
  expect(screen.getByRole('button', { name: 'Add override' })).toHaveAttribute('type', 'button')
})
it('exposes seconds fields alongside days for a recurring final reminder', () => {
  const values = { 'app:action': 'SEND_REMINDER', 'app:reminderBusinessDays': '3', 'app:reminderMaxCount': '2', 'app:reminderEndAction': 'FINAL_THEN_REJECT' }
  panel('bpmn:BoundaryEvent', values)
  fireEvent.click(screen.getByRole('checkbox', { name: 'Testing mode' }))
  expect(screen.getByLabelText('Business days')).toHaveValue(3)
  fireEvent.change(screen.getByLabelText('Delay in seconds'), { target: { value: '10' } })
  expect(values).toMatchObject({ 'app:reminderTesting': 'true', 'app:reminderDelaySeconds': '10' })
  expect(screen.getByLabelText('Repeat interval in seconds')).toBeInTheDocument()
  expect(screen.getByLabelText('Final grace in seconds')).toBeInTheDocument()
  fireEvent.click(screen.getByRole('checkbox', { name: 'Testing mode' }))
  expect(screen.queryByLabelText('Delay in seconds')).not.toBeInTheDocument()
})
it('offers names for events and functional settings for notifications while retaining the source', () => {
  expect(overrideElements(xml).find(element => element.id === 'end')?.fields).toEqual(['name'])
  expect(overrideElements(xml).find(element => element.id === 'reminder')?.fields).toContain('notificationTo')
  expect(projectOverrides(xml, [{ elementId: 'end', property: 'name', value: 'Credit & Margin' }])).toContain('Credit &amp; Margin')
  expect(xml).toContain('name="Done"')
})
