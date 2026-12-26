import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { configureWorkflowPlatformRuntime } from '../../../../flowable-shared-components/src/platform/runtime'
import { MemoryRouter, Route, Routes } from 'react-router-dom'
import type { WorkflowDefinition, WorkflowType } from '../../../../flowable-shared-components/src/api/types'
import { WorkflowsPage } from './WorkflowsPage'

const api = vi.hoisted(() => ({
  listWorkflows: vi.fn(),
  copyWorkflow: vi.fn(),
  deleteWorkflow: vi.fn(),
}))
vi.mock('../../../../flowable-shared-components/src/api/client', () => ({ api, authoringApi: { owned: async () => ({ items: [], size: 100, totalElements: 0 }) } }))
beforeEach(() => configureWorkflowPlatformRuntime({ roles: ['workflow-editor'] }))

afterEach(() => {
  cleanup()
  vi.clearAllMocks()
  configureWorkflowPlatformRuntime({})
})

function workflow(workflowType: WorkflowType): WorkflowDefinition {
  return {
    id: `source-${workflowType.toLowerCase()}`,
    key: `source${workflowType}`,
    name: `${workflowType} source`,
    workflowType,
    status: 'PUBLISHED',
    latestPublishedVersion: 2,
    createdAt: '2026-09-22T00:00:00Z',
    updatedAt: '2026-09-22T00:00:00Z',
    lockVersion: 0,
  }
}

function renderPage(source: WorkflowDefinition) {
  api.listWorkflows.mockResolvedValue([source])
  api.copyWorkflow.mockResolvedValue({
    definition: { ...source, id: 'new-copy', name: 'New workflow', status: 'DRAFT', latestPublishedVersion: undefined, latestDraftVersion: 1 },
    draft: { id: 'draft-1', workflowDefinitionId: 'new-copy', version: 1, bpmnXml: '<xml />', status: 'DRAFT', createdAt: '2026-09-22T00:00:00Z', createdBy: 'test', lockVersion: 0 },
  })
  render(
    <MemoryRouter initialEntries={['/workflow/workflows']}>
      <Routes>
        <Route path="/workflow/workflows" element={<WorkflowsPage />} />
        <Route path="/workflow/workflows/:id/edit" element={<div>Copied workflow editor</div>} />
      </Routes>
    </MemoryRouter>,
  )
}

describe.each(['MAIN', 'REUSABLE'] as const)('%s workflow copy', (workflowType) => {
  it('requires a new name, creates a copy and opens its draft', async () => {
    const source = workflow(workflowType)
    renderPage(source)

    fireEvent.click(await screen.findByRole('button', { name: `Copy ${source.name}` }))
    expect(screen.getByRole('table', { name: 'Workflows' })).toHaveAttribute('tabindex', '0')
    const submit = screen.getByRole('button', { name: 'Copy workflow' })
    expect(submit).toBeDisabled()
    fireEvent.change(screen.getByLabelText('New workflow name'), { target: { value: '  New workflow  ' } })
    fireEvent.click(submit)

    await waitFor(() => expect(api.copyWorkflow).toHaveBeenCalledWith(source.id, { name: 'New workflow' }))
    expect(await screen.findByText('Copied workflow editor')).toBeInTheDocument()
  })
})
