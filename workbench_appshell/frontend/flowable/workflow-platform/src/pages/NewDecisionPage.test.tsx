import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { MemoryRouter, Route, Routes } from 'react-router-dom'
import { NewDecisionPage } from './NewDecisionPage'

const api = vi.hoisted(() => ({ createDecision: vi.fn() }))
vi.mock('../../../../flowable-shared-components/src/api/client', () => ({ api }))

afterEach(() => {
  cleanup()
  vi.clearAllMocks()
})

describe('new decision page', () => {
  it('creates a blank decision and navigates to its editor', async () => {
    api.createDecision.mockResolvedValue({ definition: { id: 'decision-123' } })

    render(
      <MemoryRouter initialEntries={['/workflow/decisions/new']}>
        <Routes>
          <Route path="/workflow/decisions/new" element={<NewDecisionPage />} />
          <Route path="/workflow/decisions/:id/edit" element={<div>Decision editor</div>} />
        </Routes>
      </MemoryRouter>,
    )

    fireEvent.change(screen.getByLabelText('Name'), { target: { value: 'Approval routing' } })
    expect(screen.queryByLabelText(/Key/)).not.toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: 'Create blank Decision Table' }))

    await waitFor(() => expect(api.createDecision).toHaveBeenCalledWith({
      name: 'Approval routing',
      description: '',
    }))
    expect(await screen.findByText('Decision editor')).toBeInTheDocument()
  })
})
