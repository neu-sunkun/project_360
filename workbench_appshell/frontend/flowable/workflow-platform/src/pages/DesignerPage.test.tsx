import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react'
import { MemoryRouter, Route, Routes, useLocation } from 'react-router-dom'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { DesignerPage } from './DesignerPage'

const api = vi.hoisted(() => ({
  getWorkflow: vi.fn(),
  versions: vi.fn(),
  reusableVersions: vi.fn(),
  publishedDecisionVersions: vi.fn(),
  listBusinessCalendars: vi.fn(),
  listNotificationTemplates: vi.fn(),
  listNotificationTemplateVersions: vi.fn(),
  createDraft: vi.fn(),
  openWorkflowDraft: vi.fn(),
  dependencyReview: vi.fn(),
}))

vi.mock('../../../../flowable-shared-components/src/api/client', () => ({ api }))
vi.mock('./workflowWatch', () => ({ workflowWatch: vi.fn().mockResolvedValue({ watching: false }) }))
vi.mock('../../../../flowable-shared-components/src/components/BpmnReadOnlyViewer', () => ({
  BpmnReadOnlyViewer: ({ xml }: { xml: string }) => <div aria-label="Published BPMN workflow">{xml}</div>,
}))
vi.mock('../../../../flowable-shared-components/src/components/BpmnEditor', () => ({
  BpmnEditor: ({ xml }: { xml: string }) => <div aria-label="Editable BPMN workflow">{xml}</div>,
}))
vi.mock('../../../../flowable-shared-components/src/components/TestRunPanel', () => ({
  TestRunPanel: ({ onStarted }: { onStarted: (id: string) => void }) =>
    <div>Workflow test panel<button type="button" onClick={() => onStarted('process-1')}>Start fixture test</button></div>,
}))

afterEach(() => {
  cleanup()
  vi.clearAllMocks()
})
beforeEach(() => {
  api.openWorkflowDraft.mockResolvedValue({ revision: 0, draft: null, updates: [] })
  api.dependencyReview.mockResolvedValue({ revision: 0, draft: null, updates: [] })
})

function renderPage() {
  render(
    <MemoryRouter initialEntries={['/workflow/workflows/workflow-1/edit']}>
      <Routes><Route path="/workflow/workflows/:id/edit" element={<DesignerPage />} /></Routes>
    </MemoryRouter>,
  )
}

function arrangePublishedWorkflow(workflowType: 'MAIN' | 'REUSABLE' = 'MAIN') {
  api.getWorkflow.mockResolvedValue({
    definition: {
      id: 'workflow-1', key: 'approvalFlow', name: 'Approval Flow', workflowType,
      status: 'PUBLISHED', latestPublishedVersion: 2,
    },
  })
  api.versions.mockResolvedValue([
    { id: 'version-1', version: 1, status: 'PUBLISHED', bpmnXml: '<definitions id="v1" />' },
    { id: 'version-2', version: 2, status: 'PUBLISHED', bpmnXml: '<definitions id="v2" />' },
  ])
  api.reusableVersions.mockResolvedValue([])
  api.publishedDecisionVersions.mockResolvedValue([])
  api.listBusinessCalendars.mockResolvedValue([])
  api.listNotificationTemplates.mockResolvedValue([])
  api.listNotificationTemplateVersions.mockResolvedValue([])
}

describe('workflow designer published view', () => {
  it('shows the latest published workflow without creating a draft', async () => {
    arrangePublishedWorkflow()

    renderPage()

    await waitFor(() => expect(screen.getByText('Viewing published version 2')).toBeInTheDocument())
    expect(screen.getByLabelText('Published BPMN workflow')).toHaveTextContent('<definitions id="v2" />')
    expect(screen.getByRole('button', { name: 'Edit workflow' })).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Test run v2' })).toBeInTheDocument()
    expect(api.createDraft).not.toHaveBeenCalled()
  })

  it('creates the next draft when Edit workflow is selected', async () => {
    arrangePublishedWorkflow()
    api.createDraft.mockResolvedValue({
      id: 'draft-3', version: 3, status: 'DRAFT', bpmnXml: '<definitions id="draft3" />', lockVersion: 0,
    })
    api.openWorkflowDraft.mockResolvedValueOnce({ revision: 0, draft: null, updates: [] }).mockResolvedValue({
      revision: 0, updates: [], draft: { id: 'draft-3', version: 3, status: 'DRAFT', bpmnXml: '<definitions id="draft3" />', lockVersion: 0 },
    })
    renderPage()
    await screen.findByRole('button', { name: 'Edit workflow' })

    fireEvent.click(screen.getByRole('button', { name: 'Edit workflow' }))

    await waitFor(() => expect(api.createDraft).toHaveBeenCalledWith('workflow-1'))
    expect(await screen.findByLabelText('Editable BPMN workflow')).toHaveTextContent('<definitions id="draft3" />')
    expect(screen.getByText(/Editing draft version 3/)).toBeInTheDocument()
  })

  it('does not offer direct test runs for reusable workflows', async () => {
    arrangePublishedWorkflow('REUSABLE')
    renderPage()

    await screen.findByText('Viewing published version 2')
    expect(screen.queryByRole('button', { name: /Test run/ })).not.toBeInTheDocument()
  })
})


it('records the workflow editor as the return destination after a test start', async () => {
  arrangePublishedWorkflow()
  function Destination() { return <output aria-label="Execution URL">{useLocation().pathname + useLocation().search}</output> }
  render(<MemoryRouter initialEntries={['/workflow/workflows/workflow-1/edit']}><Routes>
    <Route path="/workflow/workflows/:id/edit" element={<DesignerPage />} />
    <Route path="/workflow/processes/:id" element={<Destination />} />
  </Routes></MemoryRouter>)
  fireEvent.click(await screen.findByRole('button', { name: 'Test run v2' }))
  fireEvent.click(screen.getByRole('button', { name: 'Start fixture test' }))
  expect(screen.getByLabelText('Execution URL')).toHaveTextContent('/workflow/processes/process-1?returnTo=%2Fworkflow%2Fworkflows%2Fworkflow-1%2Fedit')
})
