import { cleanup, render, screen } from '@testing-library/react'
import { MemoryRouter, Route, Routes } from 'react-router-dom'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { WorkflowVersionPage } from './WorkflowVersionPage'
const api = vi.hoisted(() => ({ getWorkflow: vi.fn(), workflowVersion: vi.fn(), reusableVersions: vi.fn(),
  publishedDecisionVersions: vi.fn(), listBusinessCalendars: vi.fn(), getProcess: vi.fn(), runtimeDiagram: vi.fn() }))
vi.mock('../../../../flowable-shared-components/src/api/client', () => ({ api }))
vi.mock('../../../../flowable-shared-components/src/components/BpmnReadOnlyViewer', () => ({ BpmnReadOnlyViewer: ({ xml }: { xml: string }) => <pre>{xml}</pre> }))
beforeEach(() => {
  api.getWorkflow.mockResolvedValue({ definition: { name: 'Shared work' } })
  api.workflowVersion.mockResolvedValue({ id: 'version', status: 'PUBLISHED', version: 3, bpmnXml: 'Canonical template' })
  api.reusableVersions.mockResolvedValue([]); api.publishedDecisionVersions.mockResolvedValue([]); api.listBusinessCalendars.mockResolvedValue([])
  api.getProcess.mockResolvedValue({ workflowDefinitionId: 'template', workflowVersion: 3 })
  api.runtimeDiagram.mockResolvedValue({ bpmnXml: 'Credit configuration for this case' })
})
afterEach(() => { cleanup(); vi.resetAllMocks() })
function open(search = '?processInstanceId=case-run') {
  render(<MemoryRouter initialEntries={[`/workflow/workflows/template/versions/3${search}`]}><Routes>
    <Route path="/workflow/workflows/:id/versions/:version" element={<WorkflowVersionPage />} />
  </Routes></MemoryRouter>)
}
it('shows the matched execution configuration instead of the standalone template', async () => {
  open()
  expect(await screen.findByText('Credit configuration for this case')).toBeInTheDocument()
  expect(screen.queryByText('Canonical template')).not.toBeInTheDocument()
})
it('rejects mismatched workflow/version context without falling through to the template', async () => {
  api.getProcess.mockResolvedValue({ workflowDefinitionId: 'other', workflowVersion: 4 })
  open()
  expect(await screen.findByText('This execution does not match the selected workflow version')).toBeInTheDocument()
  expect(screen.queryByText('Canonical template')).not.toBeInTheDocument()
  expect(screen.queryByText('Credit configuration for this case')).not.toBeInTheDocument()
})
it('retains the canonical immutable version on the standalone route', async () => {
  open('')
  expect(await screen.findByText('Canonical template')).toBeInTheDocument()
  expect(api.getProcess).not.toHaveBeenCalled()
  expect(screen.getByRole('link', { name: '← Version history' })).toHaveAttribute('href', '/workflow/workflows/template/versions')
})

it('retains the catalogue return destination when the published link is opened directly', async () => {
  open('?from=workflows')
  await screen.findByText('Canonical template')
  expect(screen.getByRole('link', { name: '← Workflows' })).toHaveAttribute('href', '/workflow/workflows')
})

it('ignores an unrecognised origin rather than treating it as a return URL', async () => {
  open('?from=https%3A%2F%2Fexample.com')
  await screen.findByText('Canonical template')
  expect(screen.getByRole('link', { name: '← Version history' })).toHaveAttribute('href', '/workflow/workflows/template/versions')
})
