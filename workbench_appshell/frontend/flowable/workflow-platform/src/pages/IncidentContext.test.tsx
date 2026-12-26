import { cleanup, fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import { MemoryRouter, Route, Routes, useLocation } from 'react-router-dom'
import { afterEach, expect, it, vi } from 'vitest'
import { configureWorkflowPlatformRuntime } from '../../../../flowable-shared-components/src/platform/runtime'
import type { ExecutionIncident } from '../../../../flowable-shared-components/src/api/types'
import { IncidentsPage } from './IncidentsPage'
import { ExecutionsPage } from './ExecutionsPage'

const incident: ExecutionIncident = {
  id: 'job-failure', workflowKey: 'reminderflow', workflowVersion: 1,
  businessKey: 'EM-202610-0000008', caseNumber: 'EM-202610-0000008',
  activityId: 'Event_16mkspt', activityName: 'Reminder — Manager approval', activityType: 'Reminder notification',
  processInstanceId: 'child', rootProcessInstanceId: 'root', category: 'DEAD_LETTER_JOB', severity: 'ERROR',
  errorCode: 'JOB_DEAD_LETTERED', safeMessage: 'An asynchronous workflow job exhausted its retries.',
  status: 'DEAD_LETTERED', attemptCount: 1, firstOccurredAt: '2026-10-15T00:00:00Z', lastOccurredAt: '2026-10-15T00:00:00Z',
}
const emptyPage = { items: [], page: 0, size: 25, totalElements: 0, totalPages: 0 }
function Location() { return <output aria-label="Current URL">{useLocation().pathname + useLocation().search}</output> }
function open(path = '/workflow/dead-letters', item = incident) {
  const fetcher = vi.fn(async (input: string) => {
    const url = new URL(input, 'http://localhost')
    const body = url.pathname === '/workflow-api/incidents' ? { ...emptyPage, items: [item], totalElements: 1, totalPages: 1 }
      : url.pathname === '/workflow-api/incidents/job-failure' ? { incident: item, events: [] } : emptyPage
    return new Response(JSON.stringify(body), { status: 200, headers: { 'Content-Type': 'application/json' } })
  })
  configureWorkflowPlatformRuntime({ fetcher, workflowApiBasePath: '/workflow-api' })
  render(<MemoryRouter initialEntries={[path]}><Location /><Routes>
    <Route path="/workflow/dead-letters" element={<IncidentsPage />} />
    <Route path="/workflow/executions" element={<ExecutionsPage />} />
  </Routes></MemoryRouter>)
  return fetcher
}
afterEach(() => { cleanup(); configureWorkflowPlatformRuntime({}) })

it('puts the correlated case in its own column and names the event while retaining the ID in details', async () => {
  open()
  const table = screen.getByRole('table', { name: 'Workflow incidents' })
  expect(within(table).getByRole('columnheader', { name: 'Case number' })).toBeInTheDocument()
  expect(await within(table).findByRole('cell', { name: 'EM-202610-0000008' })).toHaveAttribute('data-label', 'Case number')
  expect(within(table).getByText('Reminder — Manager approval')).toBeInTheDocument()
  expect(within(table).queryByText('Event_16mkspt')).not.toBeInTheDocument()
  fireEvent.click(screen.getByRole('button', { name: 'View details and history' }))
  const dialog = screen.getByRole('dialog')
  expect(await within(dialog).findByText('Event_16mkspt')).toBeInTheDocument()
  expect(within(dialog).getByText('Reminder — Manager approval')).toBeInTheDocument()
  expect(within(dialog).getByText('Reminder notification')).toBeInTheDocument()
})

it('opens recovery with the case filter applied on the first server request and allows clearing it', async () => {
  const fetcher = open()
  fireEvent.click(await screen.findByRole('link', { name: 'Review recovery in Execution Monitor' }))
  await screen.findByRole('heading', { name: 'Execution monitor' })
  expect(screen.getByRole('link', { name: '← Back to Workflow Incidents' })).toHaveAttribute('href', '/workflow/dead-letters')
  expect(screen.getByLabelText('Business key')).toHaveValue(incident.caseNumber)
  expect(screen.getByLabelText('Origin')).toHaveValue('CASE')
  await waitFor(() => expect(fetcher.mock.calls.some(([url]) => url === '/workflow-api/process-instances?page=0&size=25&businessKey=EM-202610-0000008&origin=CASE')).toBe(true))
  expect(fetcher.mock.calls.filter(([url]) => url.startsWith('/workflow-api/process-instances?'))).toHaveLength(1)
  fireEvent.click(screen.getByRole('button', { name: 'Clear' }))
  await waitFor(() => expect(fetcher.mock.calls.some(([url]) => url === '/workflow-api/process-instances?page=0&size=25')).toBe(true))
  expect(screen.getByLabelText('Business key')).toHaveValue('')
  expect(screen.getByLabelText('Current URL').textContent).toBe('/workflow/executions')
  expect(screen.queryByRole('link', { name: '← Back to Workflow Incidents' })).not.toBeInTheDocument()
})

it('returns to the original incident page before the monitor filters are changed', async () => {
  open('/workflow/dead-letters?status=OPEN#history')
  fireEvent.click(await screen.findByRole('link', { name: 'Review recovery in Execution Monitor' }))
  const back = await screen.findByRole('link', { name: '← Back to Workflow Incidents' })
  expect(back).toHaveAttribute('href', '/workflow/dead-letters?status=OPEN#history')
  fireEvent.click(back)
  expect(await screen.findByRole('heading', { name: 'Workflow Incidents' })).toBeInTheDocument()
  expect(screen.getByLabelText('Current URL').textContent).toBe('/workflow/dead-letters?status=OPEN')
})

it('restores the case filter on a direct URL and retains the selected page size when filters change', async () => {
  const fetcher = open('/workflow/executions?businessKey=EM-202610-0000008&origin=CASE')
  await screen.findByText('No executions found')
  expect(screen.getByLabelText('Business key')).toHaveValue(incident.caseNumber)
  expect(fetcher.mock.calls[0][0]).toContain('businessKey=EM-202610-0000008&origin=CASE')
  fireEvent.change(screen.getByLabelText('Rows'), { target: { value: '50' } })
  fireEvent.change(screen.getByLabelText('Status'), { target: { value: 'FAILED' } })
  fireEvent.click(screen.getByRole('button', { name: 'Apply filters' }))
  await waitFor(() => expect(screen.getByLabelText('Current URL')).toHaveTextContent('status=FAILED'))
  expect(screen.getByLabelText('Business key')).toHaveValue(incident.caseNumber)
  expect(screen.getByLabelText('Rows')).toHaveValue('50')
  await waitFor(() => expect(fetcher.mock.calls.some(([url]) => url.includes('size=50') && url.includes('status=FAILED'))).toBe(true))
})

it('keeps old API responses readable without treating arbitrary business references as cases', async () => {
  open('/workflow/dead-letters', { ...incident, caseNumber: undefined, activityName: undefined, activityType: undefined })
  const table = screen.getByRole('table')
  expect(await within(table).findByText('Workflow step name unavailable')).toBeInTheDocument()
  expect(within(table).getByRole('cell', { name: '—' })).toHaveAttribute('data-label', 'Case number')
  expect(within(table).getByText('EM-202610-0000008')).toBeInTheDocument()
  expect(within(table).queryByText('Event_16mkspt')).not.toBeInTheDocument()
})

it('retains the failed-start incident scope on Apply while removing the incident back link', async () => {
  const id = '4f894a50-7ddb-46d5-941e-cff9ad349001'
  const fetcher = open('/workflow/dead-letters', { ...incident, id, caseNumber: undefined, businessKey: undefined,
    processInstanceId: undefined, rootProcessInstanceId: undefined, activityId: undefined, activityName: undefined,
    category: 'PROCESS_START', status: 'OPEN' })
  const link = await screen.findByRole('link', { name: 'Review recovery in Execution Monitor' })
  expect(link).toHaveAttribute('href', `/workflow/executions?incidentId=${id}&returnTo=%2Fworkflow%2Fdead-letters`)
  fireEvent.click(link)
  await screen.findByRole('heading', { name: 'Execution monitor' })
  expect(screen.getByRole('link', { name: '← Back to Workflow Incidents' })).toHaveAttribute('href', '/workflow/dead-letters')
  expect(screen.getByText(/Showing only the execution related to the selected incident/)).toBeInTheDocument()
  await waitFor(() => expect(fetcher.mock.calls.some(([url]) => url === `/workflow-api/process-instances?page=0&size=25&incidentId=${id}`)).toBe(true))
  expect(fetcher.mock.calls.filter(([url]) => url.startsWith('/workflow-api/process-instances?'))).toHaveLength(1)
  fireEvent.change(screen.getByLabelText('Status'), { target: { value: 'FAILED' } })
  fireEvent.click(screen.getByRole('button', { name: 'Apply filters' }))
  await waitFor(() => expect(fetcher.mock.calls.some(([url]) => url.includes(`incidentId=${id}`) && url.includes('status=FAILED'))).toBe(true))
  expect(screen.getByLabelText('Current URL').textContent).toBe(`/workflow/executions?incidentId=${id}&status=FAILED`)
  expect(screen.queryByRole('link', { name: '← Back to Workflow Incidents' })).not.toBeInTheDocument()
  fireEvent.click(screen.getByRole('button', { name: 'Clear' }))
  await waitFor(() => expect(screen.queryByText(/Showing only the execution related to the selected incident/)).not.toBeInTheDocument())
  expect(screen.getByLabelText('Current URL').textContent).toBe('/workflow/executions')
  expect(screen.queryByRole('link', { name: '← Back to Workflow Incidents' })).not.toBeInTheDocument()
})

it('restores the exact incident scope when the monitor is opened directly', async () => {
  const id = '4f894a50-7ddb-46d5-941e-cff9ad349002'
  const fetcher = open(`/workflow/executions?incidentId=${id}`)
  await screen.findByText('No executions found')
  expect(screen.queryByRole('link', { name: '← Back to Workflow Incidents' })).not.toBeInTheDocument()
  expect(fetcher.mock.calls[0][0]).toBe(`/workflow-api/process-instances?page=0&size=25&incidentId=${id}`)
  expect(screen.getByLabelText('Current URL')).toHaveTextContent(`incidentId=${id}`)
})

it.each(['Apply filters', 'Clear'])('restores the incident back link from the URL and removes it after %s', async action => {
  const target = '/workflow/dead-letters?status=OPEN#history'
  const id = '4f894a50-7ddb-46d5-941e-cff9ad349003'
  open(`/workflow/executions?incidentId=${id}&returnTo=${encodeURIComponent(target)}`)
  await screen.findByText('No executions found')
  expect(screen.getByRole('link', { name: '← Back to Workflow Incidents' })).toHaveAttribute('href', target)
  fireEvent.click(screen.getByRole('button', { name: action }))
  await waitFor(() => expect(screen.queryByRole('link', { name: '← Back to Workflow Incidents' })).not.toBeInTheDocument())
  expect(screen.getByLabelText('Current URL').textContent).toBe(action === 'Clear'
    ? '/workflow/executions' : `/workflow/executions?incidentId=${id}`)
})

it.each([
  '/workflow/executions',
  '/workflow/executions?returnTo=%2Fworkflow%2Fworkflows',
  '/workflow/executions?returnTo=https%3A%2F%2Fexample.com%2Fworkflow%2Fdead-letters',
])('does not show an incident back link for direct or other entry points: %s', async path => {
  open(path)
  await screen.findByText('No executions found')
  expect(screen.queryByRole('link', { name: '← Back to Workflow Incidents' })).not.toBeInTheDocument()
})
