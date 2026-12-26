import { useImperativeHandle, type Ref } from 'react'
import { cleanup, fireEvent, render, screen } from '@testing-library/react'
import { MemoryRouter, Route, Routes } from 'react-router-dom'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { DesignerPage } from './DesignerPage'
import { DecisionDesignerPage } from './DecisionDesignerPage'

const api = vi.hoisted(() => ({
  getWorkflow: vi.fn(), versions: vi.fn(), reusableVersions: vi.fn(), publishedDecisionVersions: vi.fn(),
  listBusinessCalendars: vi.fn(), listNotificationTemplates: vi.fn(), listNotificationTemplateVersions: vi.fn(),
  saveDraft: vi.fn(), validate: vi.fn(),
  openWorkflowDraft: vi.fn(), dependencyReview: vi.fn(),
  getDecision: vi.fn(), decisionVersions: vi.fn(), saveDecisionDraft: vi.fn(), validateDecision: vi.fn(),
}))
vi.mock('../../../../flowable-shared-components/src/api/client', () => ({ api }))
vi.mock('./workflowWatch', () => ({ workflowWatch: vi.fn().mockResolvedValue({ watching: false }) }))
vi.mock('../../../../flowable-shared-components/src/bpmn/validateDiagram', () => ({ validateDiagram: vi.fn().mockResolvedValue([]) }))
function MockEditor(_props: unknown, ref: Ref<{ saveXml(): Promise<string> }>) {
  useImperativeHandle(ref, () => ({ saveXml: async () => '<definitions />' }))
  return <div>Editable diagram</div>
}
vi.mock('../../../../flowable-shared-components/src/components/BpmnEditor', async () => ({ BpmnEditor: (await import('react')).forwardRef(MockEditor) }))
vi.mock('../../../../flowable-shared-components/src/components/DmnEditor', async () => ({ DmnEditor: (await import('react')).forwardRef(MockEditor) }))

afterEach(() => { cleanup(); vi.resetAllMocks() })
beforeEach(() => {
  api.versions.mockResolvedValue([])
  api.decisionVersions.mockResolvedValue([])
  api.reusableVersions.mockResolvedValue([])
  api.publishedDecisionVersions.mockResolvedValue([])
  api.listBusinessCalendars.mockResolvedValue([])
  api.listNotificationTemplates.mockResolvedValue([])
  api.listNotificationTemplateVersions.mockResolvedValue([])
})

it.each(['workflow', 'decision'])('clears stale %s validation only after saving successfully and shows fresh validation results', async kind => {
  const workflow = kind === 'workflow'
  const draft = { id: 'draft-2', version: 2, status: 'DRAFT', lockVersion: 0, bpmnXml: '<definitions />', dmnXml: '<definitions />' }
  const get = workflow ? api.getWorkflow : api.getDecision
  const save = workflow ? api.saveDraft : api.saveDecisionDraft
  const validate = workflow ? api.validate : api.validateDecision
  get.mockResolvedValue({ definition: { id: 'definition-1', name: 'Approval', workflowType: 'MAIN' }, draft })
  api.openWorkflowDraft.mockResolvedValue({ revision: 0, draft, updates: [] })
  api.dependencyReview.mockResolvedValue({ revision: 0, draft, updates: [] })
  save.mockResolvedValue({ ...draft, lockVersion: 1 })
  validate.mockResolvedValue({ valid: false, issues: workflow
    ? [{ code: 'MISSING_END_EVENT', message: 'Add an End Event' }]
    : ['Add an output column'] })
  const issue = workflow ? 'Add an End Event' : 'Add an output column'
  const route = workflow ? '/workflow/workflows/:id/edit' : '/workflow/decisions/:id/edit'
  render(<MemoryRouter initialEntries={[route.replace(':id', 'definition-1')]}>
    <Routes><Route path={route} element={workflow ? <DesignerPage /> : <DecisionDesignerPage />} /></Routes>
  </MemoryRouter>)
  await screen.findByText('Editable diagram')
  fireEvent.click(screen.getByRole('button', { name: 'Validate' }))
  await screen.findByText(issue, { exact: false })

  save.mockRejectedValueOnce(new Error('Could not save draft'))
  fireEvent.click(screen.getByRole('button', { name: 'Save draft' }))
  await screen.findByText('Could not save draft')
  expect(screen.getByText(issue, { exact: false })).toBeInTheDocument()

  fireEvent.click(screen.getByRole('button', { name: 'Save draft' }))
  await screen.findByText('Draft version 2 saved')
  expect(screen.queryByText(issue, { exact: false })).not.toBeInTheDocument()
  expect(screen.queryByText('Could not save draft')).not.toBeInTheDocument()

  fireEvent.click(screen.getByRole('button', { name: 'Validate' }))
  expect(await screen.findByText(issue, { exact: false })).toBeInTheDocument()
})
