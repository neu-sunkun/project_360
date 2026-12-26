import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { MemoryRouter, Route, Routes } from 'react-router-dom'
import { NewWorkflowPage } from './NewWorkflowPage'

const api = vi.hoisted(() => ({ createWorkflow: vi.fn() }))
vi.mock('../../../../flowable-shared-components/src/api/client', () => ({ api }))

afterEach(() => {
  cleanup()
  vi.clearAllMocks()
})

describe('new workflow page', () => {
  it('creates a blank workflow and navigates to its editor', async () => {
    api.createWorkflow.mockResolvedValue({ definition: { id: 'workflow-123' } })

    render(
      <MemoryRouter initialEntries={['/workflow/workflows/new']}>
        <Routes>
          <Route path="/workflow/workflows/new" element={<NewWorkflowPage />} />
          <Route path="/workflow/workflows/:id/edit" element={<div>Workflow editor</div>} />
        </Routes>
      </MemoryRouter>,
    )

    fireEvent.change(screen.getByLabelText('Name'), { target: { value: 'Notification flow' } })
    expect(screen.queryByLabelText(/Key/)).not.toBeInTheDocument()
    expect(screen.getByRole('radio', { name: 'Main workflow' })).toBeChecked()
    expect(screen.getByRole('group', { name: 'Workflow type' })).toHaveClass('workflow-type-selector')
    fireEvent.click(screen.getByRole('button', { name: 'Create blank workflow' }))

    await waitFor(() => expect(api.createWorkflow).toHaveBeenCalledWith({
      name: 'Notification flow',
      description: '',
      workflowType: 'MAIN',
    }))
    expect(await screen.findByText('Workflow editor')).toBeInTheDocument()
  })
  it('creates reusable workflows with a trimmed name and no caller-generated key', async () => {
    api.createWorkflow.mockResolvedValue({ definition: { id: 'reusable-123', key: 'generated' } })
    render(<MemoryRouter><NewWorkflowPage /></MemoryRouter>)
    fireEvent.change(screen.getByLabelText('Name'), { target: { value: '  Document review  ' } })
    fireEvent.click(screen.getByRole('radio', { name: 'Reusable workflow' }))
    expect(screen.getByRole('radio', { name: 'Reusable workflow' })).toBeChecked()
    expect(screen.getByRole('radio', { name: 'Main workflow' })).not.toBeChecked()
    fireEvent.click(screen.getByRole('button', { name: 'Create blank workflow' }))
    await waitFor(() => expect(api.createWorkflow).toHaveBeenCalledWith({
      name: 'Document review', description: '', workflowType: 'REUSABLE',
    }))
  })

})
