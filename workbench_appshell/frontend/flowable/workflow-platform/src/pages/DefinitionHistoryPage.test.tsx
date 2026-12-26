import { cleanup, render, screen, waitFor } from '@testing-library/react'
import { MemoryRouter, Route, Routes } from 'react-router-dom'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { DecisionVersionPage } from './DecisionVersionPage'
import { DecisionVersionsPage } from './DecisionVersionsPage'
import { VersionsPage } from './VersionsPage'
import { WorkflowVersionPage } from './WorkflowVersionPage'

const api = vi.hoisted(() => ({
  getWorkflow: vi.fn(), versions: vi.fn(), workflowVersion: vi.fn(), workflowAudit: vi.fn(),
  reusableVersions: vi.fn(), publishedDecisionVersions: vi.fn(), listBusinessCalendars: vi.fn(),
  getDecision: vi.fn(), decisionVersions: vi.fn(), decisionVersion: vi.fn(), decisionAudit: vi.fn(),
}))

vi.mock('../../../../flowable-shared-components/src/api/client', () => ({ api }))
vi.mock('../../../../flowable-shared-components/src/components/BpmnReadOnlyViewer', () => ({
  BpmnReadOnlyViewer: ({ xml }: { xml: string }) => <div aria-label="Published BPMN workflow">{xml}</div>,
}))
vi.mock('../../../../flowable-shared-components/src/components/DmnReadOnlyViewer', () => ({
  DmnReadOnlyViewer: ({ xml }: { xml: string }) => <div aria-label="Published DMN decision table">{xml}</div>,
}))

const page = (definitionType: 'WORKFLOW' | 'DECISION') => ({
  items: [{
    id: 4, definitionType, definitionId: `${definitionType.toLowerCase()}-1`, definitionKey: 'approval',
    version: 1, action: 'PUBLISHED', actor: 'publisher', occurredAt: '2026-09-23T03:00:00Z',
    summary: `${definitionType === 'WORKFLOW' ? 'Workflow' : 'Decision'} version published`,
    details: { contentSha256: '0123456789abcdef0123456789abcdef' },
  }],
  page: 0, size: 25, totalElements: 1, totalPages: 1, first: true, last: true,
})

afterEach(() => { cleanup(); vi.clearAllMocks() })

describe('definition history', () => {
  it('links published workflow versions to the immutable viewer and shows audit events', async () => {
    api.getWorkflow.mockResolvedValue({ definition: { id: 'workflow-1', name: 'Approval Workflow' } })
    api.versions.mockResolvedValue([{ id: 'wv1', version: 1, status: 'PUBLISHED', bpmnXml: '<v1 />', createdAt: '2026-09-23T01:00:00Z', publishedAt: '2026-09-23T02:00:00Z' }])
    api.workflowAudit.mockResolvedValue(page('WORKFLOW'))
    render(<MemoryRouter initialEntries={['/workflow/workflows/workflow-1/versions']}><Routes><Route path="/workflow/workflows/:id/versions" element={<VersionsPage />} /></Routes></MemoryRouter>)

    expect(await screen.findByRole('link', { name: 'View read-only' })).toHaveAttribute('href', '/workflow/workflows/workflow-1/versions/1')
    expect(screen.getByText('Definition audit')).toBeInTheDocument()
    expect(screen.getByText('Workflow version published')).toBeInTheDocument()
    expect(screen.getByText('Actor: publisher')).toBeInTheDocument()
  })

  it('opens the requested historical workflow version without edit controls', async () => {
    api.getWorkflow.mockResolvedValue({ definition: { id: 'workflow-1', name: 'Approval Workflow' } })
    api.workflowVersion.mockResolvedValue({ id: 'wv1', version: 1, status: 'PUBLISHED', bpmnXml: '<historical-workflow />', publishedAt: '2026-09-23T02:00:00Z', publishedBy: 'publisher' })
    api.reusableVersions.mockResolvedValue([]); api.publishedDecisionVersions.mockResolvedValue([]); api.listBusinessCalendars.mockResolvedValue([])
    render(<MemoryRouter initialEntries={['/workflow/workflows/workflow-1/versions/1']}><Routes><Route path="/workflow/workflows/:id/versions/:version" element={<WorkflowVersionPage />} /></Routes></MemoryRouter>)

    await waitFor(() => expect(api.workflowVersion).toHaveBeenCalledWith('workflow-1', 1))
    expect(screen.getByLabelText('Published BPMN workflow')).toHaveTextContent('<historical-workflow />')
    expect(screen.getByText('Historical workflow version 1')).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Edit workflow' })).not.toBeInTheDocument()
  })

  it('links published decision versions to the immutable viewer and shows audit events', async () => {
    api.getDecision.mockResolvedValue({ definition: { id: 'decision-1', name: 'Approval Decision' } })
    api.decisionVersions.mockResolvedValue([{ id: 'dv1', version: 1, status: 'PUBLISHED', dmnXml: '<v1 />', createdAt: '2026-09-23T01:00:00Z', publishedAt: '2026-09-23T02:00:00Z' }])
    api.decisionAudit.mockResolvedValue(page('DECISION'))
    render(<MemoryRouter initialEntries={['/workflow/decisions/decision-1/versions']}><Routes><Route path="/workflow/decisions/:id/versions" element={<DecisionVersionsPage />} /></Routes></MemoryRouter>)

    expect(await screen.findByRole('link', { name: 'View read-only' })).toHaveAttribute('href', '/workflow/decisions/decision-1/versions/1')
    expect(screen.getByText('Decision version published')).toBeInTheDocument()
  })

  it('opens the requested historical decision version without edit controls', async () => {
    api.getDecision.mockResolvedValue({ definition: { id: 'decision-1', name: 'Approval Decision' } })
    api.decisionVersion.mockResolvedValue({ id: 'dv1', version: 1, status: 'PUBLISHED', dmnXml: '<historical-decision />', publishedAt: '2026-09-23T02:00:00Z', publishedBy: 'publisher' })
    render(<MemoryRouter initialEntries={['/workflow/decisions/decision-1/versions/1']}><Routes><Route path="/workflow/decisions/:id/versions/:version" element={<DecisionVersionPage />} /></Routes></MemoryRouter>)

    await waitFor(() => expect(api.decisionVersion).toHaveBeenCalledWith('decision-1', 1))
    expect(screen.getByLabelText('Published DMN decision table')).toHaveTextContent('<historical-decision />')
    expect(screen.getByText('Historical decision version 1')).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Edit decision' })).not.toBeInTheDocument()
  })
})
