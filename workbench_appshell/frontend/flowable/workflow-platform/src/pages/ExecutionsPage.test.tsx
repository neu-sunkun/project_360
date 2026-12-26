import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { MemoryRouter } from 'react-router-dom'
import { ExecutionsPage } from './ExecutionsPage'
import { configureWorkflowPlatformRuntime } from '../../../../flowable-shared-components/src/platform/runtime'

const api = vi.hoisted(() => ({ listExecutions: vi.fn(), restartExecution: vi.fn(), retryCaseWorkflow: vi.fn() }))
vi.mock('../../../../flowable-shared-components/src/api/client', () => ({ api }))

afterEach(() => { cleanup(); vi.clearAllMocks(); configureWorkflowPlatformRuntime({}) })

describe('execution monitor', () => {
  it('shows a responsive paged execution list and links to runtime history', async () => {
    api.listExecutions.mockResolvedValue({
      items: [{
        processInstanceId: 'process-42', workflowDefinitionId: 'workflow-1', workflowKey: 'contractApproval',
        workflowName: 'Contract approval', workflowVersion: 3, businessKey: 'CA-202609-0000042',
        origin: 'CASE', originReference: '42', status: 'WAITING', currentStep: 'Manager approval',
        startedAt: '2026-09-23T01:00:00Z', durationMillis: 120000, activeIncidentCount: 2,
        highestIncidentSeverity: 'ERROR',
      }],
      page: 0, size: 25, totalElements: 1, totalPages: 1, first: true, last: true,
    })

    render(<MemoryRouter><ExecutionsPage /></MemoryRouter>)

    expect(await screen.findByText('Contract approval')).toBeInTheDocument()
    expect(screen.getByRole('main')).toHaveClass('responsive-page', 'executions-page')
    expect(screen.getByRole('table', { name: 'Workflow executions' })).toHaveClass('responsive-data-list')
    expect(screen.getByText('CA-202609-0000042')).toBeInTheDocument()
    expect(screen.getByText('Manager approval')).toBeInTheDocument()
    expect(screen.getByText('2 active')).toBeInTheDocument()
    expect(screen.getByRole('link', { name: 'View execution' })).toHaveAttribute('href', '/workflow/processes/process-42?returnTo=%2Fworkflow%2Fexecutions')
    expect(screen.getByText('1–1 of 1 executions')).toBeInTheDocument()
    expect(api.listExecutions).toHaveBeenCalledWith({}, 0, 25)
  })

  it('applies operational filters through the server-paged API', async () => {
    api.listExecutions.mockResolvedValue({ items: [], page: 0, size: 25, totalElements: 0,
      totalPages: 0, first: true, last: true })
    render(<MemoryRouter><ExecutionsPage /></MemoryRouter>)
    await screen.findByText('No executions found')

    fireEvent.change(screen.getByLabelText('Business key'), { target: { value: 'CASE-42' } })
    fireEvent.change(screen.getByLabelText('Origin'), { target: { value: 'CASE' } })
    fireEvent.click(screen.getByLabelText('Active incidents only'))
    fireEvent.click(screen.getByRole('button', { name: 'Apply filters' }))

    await waitFor(() => expect(api.listExecutions).toHaveBeenLastCalledWith({
      businessKey: 'CASE-42', origin: 'CASE', hasActiveIncident: true,
      workflowKey: undefined, status: undefined, startedFrom: undefined, startedTo: undefined,
    }, 0, 25))
  })

  function failedPage(action = 'START', origin = 'TEST', processInstanceId?: string) {
    api.listExecutions.mockResolvedValue({ items: [{ processInstanceId, failureId: 'failure-1', workflowDefinitionId: 'workflow-1',
      workflowKey: 'contract', workflowName: 'Failed contract', workflowVersion: 18, businessKey: 'TEST-1',
      origin, originReference: origin === 'CASE' ? '42' : undefined, status: 'FAILED', currentStep: 'Start failed',
      failureMessage: 'Amount validation had no matching decision rule.', recoveryAction: action,
      activeIncidentCount: 1, highestIncidentSeverity: 'ERROR', startedAt: '2026-10-06T01:00:00Z' }],
      page: 0, size: 25, totalElements: 1, totalPages: 1 })
    configureWorkflowPlatformRuntime({ roles: ['superadmin'] })
  }

  it('shows failed starts without broken process links and restarts with corrected JSON', async () => {
    failedPage()
    api.restartExecution.mockResolvedValue({ processInstanceId: 'recovered-1' })
    render(<MemoryRouter><ExecutionsPage /></MemoryRouter>)
    expect(await screen.findByText('Failed contract')).toBeInTheDocument()
    expect(screen.getByText('Amount validation had no matching decision rule.')).toBeInTheDocument()
    expect(screen.queryByRole('link', { name: 'View execution' })).not.toBeInTheDocument()
    expect(screen.getByRole('link', { name: 'View workflow' })).toHaveAttribute('href', '/workflow/workflows/workflow-1/versions/18')
    fireEvent.click(screen.getByRole('button', { name: 'Restart' }))
    fireEvent.change(screen.getByLabelText('Workflow variables (JSON)'), { target: { value: '{"amount":3001}' } })
    fireEvent.click(screen.getByRole('button', { name: 'Restart workflow' }))
    await waitFor(() => expect(api.restartExecution).toHaveBeenCalledWith('failure-1', { amount: 3001 }, false))
    expect(await screen.findByText('Workflow restarted on its original published version.')).toBeInTheDocument()
  })

  it('rejects arrays and retains input and the safe error when restart fails', async () => {
    failedPage()
    api.restartExecution.mockRejectedValue(new Error('Check the decision input mappings.'))
    render(<MemoryRouter><ExecutionsPage /></MemoryRouter>)
    fireEvent.click(await screen.findByRole('button', { name: 'Restart' }))
    fireEvent.change(screen.getByLabelText('Workflow variables (JSON)'), { target: { value: '[]' } })
    fireEvent.click(screen.getByRole('button', { name: 'Restart workflow' }))
    expect(await screen.findByRole('alert')).toHaveTextContent('JSON object')
    expect(api.restartExecution).not.toHaveBeenCalled()
    fireEvent.change(screen.getByLabelText('Workflow variables (JSON)'), { target: { value: '{"amount":100}' } })
    fireEvent.click(screen.getByRole('button', { name: 'Restart workflow' }))
    expect(await screen.findByRole('alert')).toHaveTextContent('Check the decision input mappings.')
    expect(screen.getByLabelText('Workflow variables (JSON)')).toHaveValue('{"amount":100}')
  })

  it('retries case starts through Case API and does not submit replacement case data', async () => {
    failedPage('CASE_START', 'CASE')
    api.retryCaseWorkflow.mockResolvedValue({ workflow: { workflowInstanceId: 'case-process' } })
    render(<MemoryRouter><ExecutionsPage /></MemoryRouter>)
    fireEvent.click(await screen.findByRole('button', { name: 'Restart' }))
    expect(screen.queryByLabelText('Workflow variables (JSON)')).not.toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: 'Restart workflow' }))
    await waitFor(() => expect(api.retryCaseWorkflow).toHaveBeenCalledWith(42, 'failure-1'))
    expect(api.restartExecution).not.toHaveBeenCalled()
  })

  it('retries native workflow jobs in Execution Monitor without the notification module', async () => {
    failedPage('JOB', 'CASE')
    api.restartExecution.mockResolvedValue({ status: 'RETRY_QUEUED' })
    render(<MemoryRouter><ExecutionsPage /></MemoryRouter>)
    fireEvent.click(await screen.findByRole('button', { name: 'Retry workflow step' }))
    expect(screen.queryByLabelText('Workflow variables (JSON)')).not.toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: 'Resume failed step' }))
    await waitFor(() => expect(api.restartExecution).toHaveBeenCalledWith('failure-1', {}, false))
    expect(await screen.findByText('The failed job was queued for retry in the existing execution.')).toBeInTheDocument()
    expect(screen.queryByRole('link', { name: 'Retry in DLQ' })).not.toBeInTheDocument()
  })

  it('requires explicit legacy-origin confirmation and hides restart from non-supervisors', async () => {
    failedPage('LEGACY_START', 'UNKNOWN')
    render(<MemoryRouter><ExecutionsPage /></MemoryRouter>)
    fireEvent.click(await screen.findByRole('button', { name: 'Restart' }))
    expect(screen.getByRole('button', { name: 'Restart workflow' })).toBeDisabled()
    fireEvent.click(screen.getByLabelText('I confirm this was a test or API start'))
    expect(screen.getByRole('button', { name: 'Restart workflow' })).toBeEnabled()
    fireEvent.click(screen.getByRole('button', { name: 'Cancel' }))
    cleanup()
    configureWorkflowPlatformRuntime({ roles: ['tr'] })
    render(<MemoryRouter><ExecutionsPage /></MemoryRouter>)
    await screen.findByText('Failed contract')
    expect(screen.queryByRole('button', { name: 'Restart' })).not.toBeInTheDocument()
  })

  it.each(['NOTIFICATION_DLQ', 'NOTIFICATION_DELIVERY'])('keeps %s errors visible without workflow restart controls', async (action) => {
    failedPage(action, 'CASE', 'completed-process')
    render(<MemoryRouter><ExecutionsPage /></MemoryRouter>)
    await screen.findByText('Failed contract')
    expect(screen.getByText('Error', { selector: 'span' })).toBeInTheDocument()
    expect(screen.getByRole('link', { name: 'View execution' })).toHaveAttribute('href', '/workflow/processes/completed-process?returnTo=%2Fworkflow%2Fexecutions')
    expect(screen.queryByRole('button', { name: 'Restart' })).not.toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Retry workflow step' })).not.toBeInTheDocument()
    expect(screen.queryByRole('link', { name: 'Open Notification DLQ' })).not.toBeInTheDocument()
    expect(screen.getByText('Check Notification Service intake and delivery status.')).toBeInTheDocument()
  })
})
