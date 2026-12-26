import { render, screen, waitFor } from '@testing-library/react'
import { MemoryRouter, Route, Routes } from 'react-router-dom'
import { describe, expect, it, vi } from 'vitest'
import { DecisionDesignerPage } from './DecisionDesignerPage'

const api = vi.hoisted(() => ({
  getDecision: vi.fn(),
  decisionVersions: vi.fn(),
  createDecisionDraft: vi.fn(),
}))

vi.mock('../../../../flowable-shared-components/src/api/client', () => ({ api }))
vi.mock('../../../../flowable-shared-components/src/components/DmnReadOnlyViewer', () => ({
  DmnReadOnlyViewer: ({ xml }: { xml: string }) => <div aria-label="Published DMN decision table">{xml}</div>,
}))

describe('decision designer published view', () => {
  it('shows the latest published table without creating a draft', async () => {
    api.getDecision.mockResolvedValue({
      definition: { id: 'decision-1', name: 'Approval Routing', latestPublishedVersion: 2 },
    })
    api.decisionVersions.mockResolvedValue([
      { id: 'version-1', version: 1, status: 'PUBLISHED', dmnXml: '<definitions id="v1" />' },
      { id: 'version-2', version: 2, status: 'PUBLISHED', dmnXml: '<definitions id="v2" />' },
    ])

    render(
      <MemoryRouter initialEntries={['/workflow/decisions/decision-1/edit']}>
        <Routes><Route path="/workflow/decisions/:id/edit" element={<DecisionDesignerPage />} /></Routes>
      </MemoryRouter>,
    )

    await waitFor(() => expect(screen.getByText('Viewing published version 2')).toBeInTheDocument())
    expect(screen.getByLabelText('Published DMN decision table')).toHaveTextContent('<definitions id="v2" />')
    expect(screen.getByRole('button', { name: 'Edit decision' })).toBeInTheDocument()
    expect(api.createDecisionDraft).not.toHaveBeenCalled()
  })
})
