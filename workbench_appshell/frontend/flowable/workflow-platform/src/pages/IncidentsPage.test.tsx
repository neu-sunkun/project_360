import { cleanup, fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import { MemoryRouter } from 'react-router-dom'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import type { ExecutionIncident } from '../../../../flowable-shared-components/src/api/types'
import { IncidentsPage } from './IncidentsPage'

const api = vi.hoisted(() => ({ listIncidents: vi.fn(), executionIncident: vi.fn() }))
vi.mock('../../../../flowable-shared-components/src/api/client', () => ({ api }))
const incident: ExecutionIncident = {
  id: 'start-failure', workflowKey: 'review', workflowVersion: 2, businessKey: 'CA-202610-0000001',
  category: 'PROCESS_START', severity: 'ERROR', errorCode: 'PROCESS_START_FAILED', safeMessage: 'A decision input is missing.',
  status: 'OPEN', attemptCount: 2, firstOccurredAt: '2026-10-10T00:00:00Z', lastOccurredAt: '2026-10-12T00:00:00Z',
}
const page = (items: ExecutionIncident[] = [incident], current = 0, total = items.length, pages = items.length ? 1 : 0) => ({
  items, page: current, size: 25, totalElements: total, totalPages: pages, first: current === 0, last: current + 1 >= pages,
})
function open() { render(<MemoryRouter initialEntries={['/workflow/dead-letters']}><IncidentsPage /></MemoryRouter>) }
beforeEach(() => { vi.resetAllMocks(); api.listIncidents.mockResolvedValue(page()) })
afterEach(() => { cleanup(); vi.useRealTimers() })

it('defaults to all categories and statuses, including resolved incidents without a process', async () => {
  api.listIncidents.mockResolvedValue(page([incident, { ...incident, id: 'resolved-failure', status: 'RESOLVED' }]))
  open()
  expect(await screen.findAllByText('2 recorded occurrences')).toHaveLength(2)
  expect(api.listIncidents).toHaveBeenCalledWith({ status: '', category: '', severity: '' }, 0, 25)
  expect(screen.getByLabelText('Status')).toHaveValue('')
  expect(within(screen.getByRole('table')).getByText('Resolved')).toBeInTheDocument()
  expect(screen.getAllByText('No process instance was created')).toHaveLength(2)
  const resolvedRow = screen.getAllByRole('row')[2]
  expect(within(resolvedRow).queryByRole('link', { name: /recovery/ })).not.toBeInTheDocument()
})

it('uses server paging, resets the page on filters, and clears all filters', async () => {
  api.listIncidents.mockResolvedValue(page([incident], 0, 60, 3))
  open()
  fireEvent.click(await screen.findByRole('button', { name: 'Next' }))
  await waitFor(() => expect(api.listIncidents).toHaveBeenLastCalledWith({ status: '', category: '', severity: '' }, 1, 25))
  fireEvent.change(screen.getByLabelText('Category'), { target: { value: 'ASYNC_JOB' } })
  fireEvent.change(screen.getByLabelText('Severity'), { target: { value: 'CRITICAL' } })
  fireEvent.change(screen.getByLabelText('Status'), { target: { value: 'OPEN' } })
  await waitFor(() => expect(api.listIncidents).toHaveBeenLastCalledWith({ status: 'OPEN', category: 'ASYNC_JOB', severity: 'CRITICAL' }, 0, 25))
  fireEvent.click(screen.getByRole('button', { name: 'Clear filters' }))
  await waitFor(() => expect(api.listIncidents).toHaveBeenLastCalledWith({ status: '', category: '', severity: '' }, 0, 25))
})

it('ignores a stale response after the user changes filters', async () => {
  let finish: (value: ReturnType<typeof page>) => void = () => {}
  api.listIncidents.mockReturnValueOnce(new Promise(resolve => { finish = resolve }))
  api.listIncidents.mockResolvedValue(page([{ ...incident, id: 'resolved', status: 'RESOLVED' }]))
  open()
  fireEvent.change(screen.getByLabelText('Status'), { target: { value: 'RESOLVED' } })
  await waitFor(() => expect(within(screen.getByRole('table')).getByText('Resolved')).toBeInTheDocument())
  finish(page([{ ...incident, errorCode: 'STALE_FAILURE' }]))
  await waitFor(() => expect(screen.queryByText('STALE_FAILURE')).not.toBeInTheDocument())
})

it('routes task, job and notification recovery to their owning screens', async () => {
  api.listIncidents.mockResolvedValue(page([
    { ...incident, id: 'task', category: 'TASK_COMPLETION', processInstanceId: 'child', rootProcessInstanceId: 'root' },
    { ...incident, id: 'job', category: 'DEAD_LETTER_JOB', processInstanceId: 'root', status: 'DEAD_LETTERED' },
    { ...incident, id: 'mail', category: 'NOTIFICATION', processInstanceId: 'root' },
    { ...incident, id: 'queued', category: 'ASYNC_JOB', processInstanceId: 'root', status: 'RETRY_QUEUED' },
  ]))
  open()
  expect(await screen.findByRole('link', { name: 'Open task execution' })).toHaveAttribute('href', '/workflow/processes/child?returnTo=%2Fworkflow%2Fdead-letters')
  expect(screen.getAllByRole('link', { name: 'View execution' })[0]).toHaveAttribute('href', '/workflow/processes/root?returnTo=%2Fworkflow%2Fdead-letters')
  expect(screen.getByRole('link', { name: 'Review recovery in Execution Monitor' })).toHaveAttribute('href', '/workflow/executions?incidentId=job&returnTo=%2Fworkflow%2Fdead-letters')
  expect(screen.getByText('Check Notification Service delivery status; workflow retry cannot recover email.')).toBeInTheDocument()
  expect(screen.queryByRole('link', { name: 'Open notification recovery' })).not.toBeInTheDocument()
  expect(screen.getByText('Waiting for retry outcome')).toBeInTheDocument()
  expect(screen.queryByRole('button', { name: /^Retry$|Restart workflow/ })).not.toBeInTheDocument()
})

it('shows recorded incident history and restores keyboard focus when closed', async () => {
  api.executionIncident.mockResolvedValue({ incident, events: [{ id: 1, action: 'RECURRED', attempt: 2, actor: 'Supervisor',
    occurredAt: incident.lastOccurredAt, summary: 'The task failed again.', traceId: 'trace-123', details: {} }] })
  open()
  const button = await screen.findByRole('button', { name: 'View details and history' })
  button.focus(); fireEvent.click(button)
  const dialog = screen.getByRole('dialog', { name: 'Incident details and history' })
  expect(await within(dialog).findByText('The task failed again.')).toBeInTheDocument()
  expect(api.executionIncident).toHaveBeenCalledExactlyOnceWith('start-failure')
  expect(within(dialog).getByText(/trace-123/)).toBeInTheDocument()
  fireEvent.keyDown(dialog, { key: 'Escape' })
  expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
  expect(button).toHaveFocus()
})

it('shows load errors and allows history fetch to be retried without a recovery mutation', async () => {
  api.executionIncident.mockRejectedValueOnce(new Error('History is unavailable.')).mockResolvedValueOnce({ incident, events: [] })
  open()
  fireEvent.click(await screen.findByRole('button', { name: 'View details and history' }))
  expect(await screen.findByRole('alert')).toHaveTextContent('History is unavailable.')
  fireEvent.click(screen.getByRole('button', { name: 'Retry loading history' }))
  expect(await screen.findByText('No history events were returned.')).toBeInTheDocument()
})

it('returns to the first page when the last matching records disappear', async () => {
  api.listIncidents.mockResolvedValueOnce(page([incident], 0, 26, 2)).mockResolvedValue(page([], 1, 0, 0))
  open()
  fireEvent.click(await screen.findByRole('button', { name: 'Next' }))
  await waitFor(() => expect(api.listIncidents).toHaveBeenLastCalledWith({ status: '', category: '', severity: '' }, 0, 25))
  expect(await screen.findByText('No workflow incidents found')).toBeInTheDocument()
})
