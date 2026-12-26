import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { MemoryRouter, Route, Routes } from 'react-router-dom'
import { NewCasePage } from './NewCasePage'

const api = vi.hoisted(() => ({ listRequestTypes: vi.fn(), createCase: vi.fn() }))
vi.mock('../../../frontend/flowable-shared-components/src/api/client', () => ({ api }))

afterEach(() => {
  cleanup()
  vi.resetAllMocks()
})

describe('new case page', () => {
  it('shows allowed fields for the selected type and explains a rejected case payload', async () => {
    api.listRequestTypes.mockResolvedValue([
      { id: 7, code: 'CONTRACT', name: 'Contract', active: true, payloadFields: ['amount', 'reference'] },
      { id: 8, code: 'EMPTY', name: 'Empty', active: true, payloadFields: [] },
    ])
    api.createCase.mockRejectedValueOnce({ status: 400, code: 'UNDEFINED_CASE_FIELD', message: 'Undefined case fields: other' })
    render(<MemoryRouter><NewCasePage /></MemoryRouter>)
    expect(await screen.findByText(/amount, reference/)).toBeInTheDocument()
    fireEvent.change(screen.getByRole('combobox', { name: /Request type/ }), { target: { value: 'EMPTY' } })
    expect(screen.getByText('No case data fields are defined for this request type')).toBeInTheDocument()
    fireEvent.change(screen.getByLabelText('Case data (JSON)'), { target: { value: '{"other":123}' } })
    fireEvent.click(screen.getByRole('button', { name: 'Create and start workflow' }))
    expect(await screen.findByRole('alert')).toHaveTextContent('Use only the case data fields defined for this request type')
  })

  it.each(['{invalid', '[]', 'null'])('explains invalid case data without a parser error: %s', async (payload) => {
    api.listRequestTypes.mockResolvedValue([{ id: 7, code: 'CONTRACT', name: 'Contract', active: true }])
    render(<MemoryRouter><NewCasePage /></MemoryRouter>)
    await waitFor(() => expect(screen.getByRole('button', { name: 'Create and start workflow' })).toBeEnabled())
    fireEvent.change(screen.getByLabelText('Case data (JSON)'), { target: { value: payload } })
    fireEvent.click(screen.getByRole('button', { name: 'Create and start workflow' }))
    expect(await screen.findByRole('alert')).toHaveTextContent('Please enter valid case data as a JSON object')
    expect(api.createCase).not.toHaveBeenCalled()
  })

  it('does not suggest resubmitting when the submission outcome is uncertain', async () => {
    api.listRequestTypes.mockResolvedValue([{ id: 7, code: 'CONTRACT', name: 'Contract', active: true }])
    api.createCase.mockRejectedValueOnce(new Error('Gateway timeout / private internal detail'))
    render(<MemoryRouter><NewCasePage /></MemoryRouter>)
    await waitFor(() => expect(screen.getByRole('button', { name: 'Create and start workflow' })).toBeEnabled())
    fireEvent.click(screen.getByRole('button', { name: 'Create and start workflow' }))
    expect(await screen.findByRole('alert')).toHaveTextContent('Please check the case list before submitting again.')
    expect(screen.queryByText(/Gateway timeout|private internal detail/)).not.toBeInTheDocument()
  })

  it('creates a case using the selected request type and navigates to the case list', async () => {
    api.listRequestTypes.mockResolvedValue([{
      id: 7, code: 'CONTRACT', name: 'Contract', workflowDefinitionKey: 'contractApproval',
      active: true, payloadFields: ['amount'], numberingSchemes: [],
      createdAt: '2026-01-01T00:00:00Z', updatedAt: '2026-01-01T00:00:00Z',
    }])
    api.createCase.mockResolvedValue({ id: 42 })

    render(
      <MemoryRouter initialEntries={['/workflow/cases/new']}>
        <Routes>
          <Route path="/workflow/cases/new" element={<NewCasePage />} />
          <Route path="/workflow/cases" element={<div>Case list</div>} />
        </Routes>
      </MemoryRouter>,
    )

    const createButton = await screen.findByRole('button', { name: 'Create and start workflow' })
    fireEvent.change(screen.getByLabelText('Case data (JSON)'), { target: { value: '{"amount":1500}' } })
    fireEvent.click(createButton)

    await waitFor(() => expect(api.createCase).toHaveBeenCalledWith({
      requestTypeCode: 'CONTRACT', payload: { amount: 1500 },
    }))
    expect(await screen.findByText('Case list')).toBeInTheDocument()
  })
})
