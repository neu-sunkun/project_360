import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react'
import { MemoryRouter, Route, Routes } from 'react-router-dom'
import { afterEach, expect, it, vi } from 'vitest'
import { DesignerPage } from './DesignerPage'

const api = vi.hoisted(() => ({
  getWorkflow: vi.fn(), versions: vi.fn(), reusableVersions: vi.fn(), publishedDecisionVersions: vi.fn(),
  listBusinessCalendars: vi.fn(), listNotificationTemplates: vi.fn(), listNotificationTemplateVersions: vi.fn(),
  saveDraft: vi.fn(), validate: vi.fn(),
  openWorkflowDraft: vi.fn(), dependencyReview: vi.fn(),
}))
const modeler = vi.hoisted(() => {
  let scale = 0.8
  const canvas = { zoom: vi.fn((value?: number | string) => {
    if (value === 'fit-viewport') scale = 0.8
    else if (typeof value === 'number') scale = value
    return scale
  }) }
  const commandStack = { undo: vi.fn(), redo: vi.fn() }
  return {
    importXML: vi.fn().mockResolvedValue({ warnings: [] }),
    saveXML: vi.fn(), destroy: vi.fn(), canvas, commandStack,
    get: vi.fn((service: string) => service === 'canvas' ? canvas
      : service === 'commandStack' ? commandStack : { on: vi.fn(), off: vi.fn() }),
  }
})
vi.mock('../../../../flowable-shared-components/src/api/client', () => ({ api }))
vi.mock('./workflowWatch', () => ({ workflowWatch: vi.fn().mockResolvedValue({ watching: false }) }))
vi.mock('../../../../flowable-shared-components/src/bpmn/validateDiagram', () => ({ validateDiagram: vi.fn().mockResolvedValue([]) }))
vi.mock('../../../../flowable-shared-components/src/components/DesignerPalette', () => ({ DesignerPalette: () => null }))
vi.mock('../../../../flowable-shared-components/src/components/PropertiesPanel', () => ({ PropertiesPanel: () => null }))
vi.mock('../../../../flowable-shared-components/src/bpmn/iconFont', () => ({ ensureBpmnIconFont: vi.fn().mockResolvedValue(undefined) }))
vi.mock('bpmn-js/lib/Modeler', () => ({ default: class {
  importXML = modeler.importXML
  saveXML = modeler.saveXML
  destroy = modeler.destroy
  get = modeler.get
} }))

afterEach(() => { cleanup(); vi.clearAllMocks() })

it('preserves the live canvas and zoom through saved XML responses, failures and validation saves', async () => {
  const initialXml = '<definitions xmlns="http://www.omg.org/spec/BPMN/20100524/MODEL" id="defs" targetNamespace="test"><process id="process" /></definitions>'
  const editedXml = initialXml.replace('id="process"', 'id="process" name="Edited"')
  const draft = { id: 'draft-1', version: 1, status: 'DRAFT', lockVersion: 0, bpmnXml: initialXml }
  api.openWorkflowDraft.mockResolvedValue({ revision: 0, draft, updates: [] })
  api.dependencyReview.mockResolvedValue({ revision: 0, draft, updates: [] })
  api.getWorkflow.mockResolvedValue({ definition: { id: 'workflow-1', name: 'Workflow', workflowType: 'MAIN' }, draft })
  for (const list of [api.versions, api.reusableVersions, api.publishedDecisionVersions,
    api.listBusinessCalendars, api.listNotificationTemplates, api.listNotificationTemplateVersions]) list.mockResolvedValue([])
  api.saveDraft.mockImplementation(async (_id, xml, lockVersion) => ({ ...draft, bpmnXml: xml, lockVersion: lockVersion + 1 }))
  api.validate.mockResolvedValue({ valid: true, issues: [] })
  modeler.saveXML.mockResolvedValue({ xml: editedXml })
  render(<MemoryRouter initialEntries={['/workflow/workflows/workflow-1/edit']}>
    <Routes><Route path="/workflow/workflows/:id/edit" element={<DesignerPage />} /></Routes>
  </MemoryRouter>)
  await waitFor(() => expect(modeler.canvas.zoom).toHaveBeenCalledWith('fit-viewport'))
  fireEvent.click(screen.getByRole('button', { name: '+' }))
  fireEvent.click(screen.getByRole('button', { name: '+' }))
  const zoomBeforeSave = modeler.canvas.zoom()

  fireEvent.click(screen.getByRole('button', { name: 'Save draft' }))
  await screen.findByText('Draft version 1 saved')
  expect(api.saveDraft).toHaveBeenLastCalledWith('workflow-1', editedXml, 0)
  expect(modeler.canvas.zoom()).toBe(zoomBeforeSave)
  expect(modeler.importXML).toHaveBeenCalledOnce()
  expect(modeler.destroy).not.toHaveBeenCalled()
  fireEvent.click(screen.getByRole('button', { name: 'Undo' }))
  expect(modeler.commandStack.undo).toHaveBeenCalledOnce()

  api.saveDraft.mockRejectedValueOnce(new Error('Save failed'))
  fireEvent.click(screen.getByRole('button', { name: 'Save draft' }))
  await screen.findByText('Save failed')
  expect(modeler.canvas.zoom()).toBe(zoomBeforeSave)
  expect(modeler.importXML).toHaveBeenCalledOnce()

  fireEvent.click(screen.getByRole('button', { name: 'Validate' }))
  await screen.findByText('Frontend, application and Flowable validation passed')
  expect(api.saveDraft).toHaveBeenLastCalledWith('workflow-1', editedXml, 1)
  expect(modeler.canvas.zoom()).toBe(zoomBeforeSave)
  expect(modeler.importXML).toHaveBeenCalledOnce()
  expect(modeler.destroy).not.toHaveBeenCalled()
  fireEvent.click(screen.getByRole('button', { name: 'Fit' }))
  expect(modeler.canvas.zoom()).toBe(0.8)
})
