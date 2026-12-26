import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { TestRunPanel } from './TestRunPanel'

const api = vi.hoisted(() => ({ startProcess: vi.fn() }))
vi.mock('../api/client', () => ({ api }))

afterEach(() => {
  cleanup()
  vi.clearAllMocks()
})

describe('workflow test run panel', () => {
  it('starts the selected published version with parsed variables', async () => {
    api.startProcess.mockResolvedValue({ processInstanceId: 'process-1' })
    const onStarted = vi.fn()
    render(<TestRunPanel workflowKey="amountApproval" workflowVersion={2} onCancel={vi.fn()} onStarted={onStarted} />)

    fireEvent.change(screen.getByLabelText('Business key'), { target: { value: 'TEST-42' } })
    fireEvent.change(screen.getByLabelText('Workflow variables (JSON)'), { target: { value: '{"amount":1500}' } })
    fireEvent.click(screen.getByRole('button', { name: 'Start test run' }))

    await waitFor(() => expect(api.startProcess).toHaveBeenCalledWith({
      workflowKey: 'amountApproval', workflowVersion: 2, businessKey: 'TEST-42', variables: { amount: 1500 },
      origin: 'TEST', originReference: 'TEST-42',
    }))
    expect(onStarted).toHaveBeenCalledWith('process-1')
  })

  it('rejects invalid variable JSON without starting a process', async () => {
    api.startProcess.mockClear()
    render(<TestRunPanel workflowKey="amountApproval" workflowVersion={1} onCancel={vi.fn()} onStarted={vi.fn()} />)
    fireEvent.change(screen.getByLabelText('Workflow variables (JSON)'), { target: { value: 'not-json' } })
    fireEvent.click(screen.getByRole('button', { name: 'Start test run' }))
    expect(await screen.findByText(/Unexpected token|valid JSON/i)).toBeInTheDocument()
    expect(api.startProcess).not.toHaveBeenCalled()
  })
})
