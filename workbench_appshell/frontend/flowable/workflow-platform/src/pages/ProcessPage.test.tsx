import { cleanup, fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { MemoryRouter, Route, Routes } from 'react-router-dom'
import { ProcessPage } from './ProcessPage'
import { IncidentsPage } from './IncidentsPage'
import { processExecutionPath } from './processNavigation'

const api = vi.hoisted(() => ({
  getProcess: vi.fn(),
  runtimeDiagram: vi.fn(),
  listTasks: vi.fn(),
  completeTask: vi.fn(),
  executionTimeline: vi.fn(),
  executionIncidents: vi.fn(),
  getDirectoryUser: vi.fn(),
  listIncidents: vi.fn(),
  executionIncident: vi.fn(),
}))

vi.mock('../../../../flowable-shared-components/src/api/client', () => ({ api }))
vi.mock('../../../../flowable-shared-components/src/components/RuntimeViewer', () => ({ RuntimeViewer: ({ interactive }: { interactive?: boolean }) => <div>Runtime diagram {interactive && 'with zoom controls'}</div> }))

afterEach(() => {
  cleanup()
  vi.clearAllMocks()
})

describe('process runtime navigation', () => {
  it('shows one default back link and the exact workflow version for this execution', async () => {
    api.getProcess.mockResolvedValue({
      processInstanceId: 'process-1',
      workflowDefinitionId: 'workflow-1',
      workflowKey: 'contractApproval',
      workflowVersion: 2,
      status: 'WAITING',
      variables: { approvalRoute: 'Settlement', amount: 600, approved: false, approverUser1: 'Settlement Approver 1', context: { requestType: 'PIF' }, tags: ['Review'] },
    })
    api.runtimeDiagram.mockResolvedValue({
      processInstanceId: 'process-1',
      bpmnXml: '<definitions />',
      completedActivityIds: [],
      activeActivityIds: [],
      childProcesses: [],
    })
    api.listTasks.mockResolvedValue([])

    render(<MemoryRouter initialEntries={['/workflow/processes/process-1']}><Routes><Route path="/workflow/processes/:id" element={<ProcessPage />} /></Routes></MemoryRouter>)

    expect(await screen.findByRole('link', { name: 'View workflow for this execution' }))
      .toHaveAttribute('href', '/workflow/workflows/workflow-1/versions/2?processInstanceId=process-1')
    const variables = screen.getByRole('table', { name: 'Process variables' })
    expect(variables).toHaveTextContent('Approval RouteSettlement')
    expect(variables).toHaveTextContent('Amount600')
    expect(variables).toHaveTextContent('ApprovedNo')
    expect(variables).toHaveTextContent('Approver User1Settlement Approver 1')
    expect(screen.getByRole('table', { name: 'Context details' })).toHaveTextContent('Request TypePIF')
    expect(variables).toHaveTextContent('Review')
    expect(screen.getByRole('link', { name: /Back to Execution Monitor/ })).toHaveAttribute('href', '/workflow/executions')
    expect(within(screen.getByRole('navigation', { name: 'Runtime navigation' })).getAllByRole('link')).toHaveLength(2)
    expect(screen.queryByRole('link', { name: /All workflows|Back to contractApproval workflow/ })).not.toBeInTheDocument()
    expect(screen.getByText('Runtime diagram with zoom controls')).toBeInTheDocument()
  })

  it('shows directory names for recorded process identities', async () => {
    const identity = 'entra-11111111-1111-1111-1111-111111111111-22222222-2222-2222-2222-222222222222'
    api.getProcess.mockResolvedValue({ processInstanceId: 'process-1', workflowDefinitionId: 'workflow-1',
      workflowKey: 'contract', workflowVersion: 1, status: 'COMPLETED', variables: { approvedBy: identity, approver1: identity } })
    api.runtimeDiagram.mockResolvedValue({ processInstanceId: 'process-1', bpmnXml: '<definitions />', completedActivityIds: [], activeActivityIds: [], childProcesses: [] })
    api.listTasks.mockResolvedValue([])
    api.getDirectoryUser.mockResolvedValue({ id: identity, name: 'Tan Sin Hao' })
    render(<MemoryRouter initialEntries={['/workflow/processes/process-1']}><Routes><Route path="/workflow/processes/:id" element={<ProcessPage />} /></Routes></MemoryRouter>)
    await waitFor(() => expect(screen.getAllByText('Tan Sin Hao')).toHaveLength(2))
    expect(screen.queryByText(identity)).not.toBeInTheDocument()
    expect(api.getDirectoryUser).toHaveBeenCalledTimes(1)
  })

  it('loads the merged timeline only when its tab is opened', async () => {
    api.getProcess.mockResolvedValue({
      processInstanceId: 'process-1', workflowDefinitionId: 'workflow-1', workflowKey: 'approval',
      workflowVersion: 1, status: 'WAITING', variables: {},
    })
    api.runtimeDiagram.mockResolvedValue({
      processInstanceId: 'process-1', bpmnXml: '<definitions />', completedActivityIds: [],
      activeActivityIds: [], childProcesses: [],
    })
    api.listTasks.mockResolvedValue([])
    api.executionTimeline.mockResolvedValue({
      items: [{ id: 'audit-1', kind: 'AUDIT', eventType: 'PROCESS_STARTED',
        processInstanceId: 'process-1', occurredAt: '2026-09-23T00:00:00Z',
        summary: 'Process instance started', details: {} }],
      page: 0, size: 50, totalElements: 1, totalPages: 1, first: true, last: true,
    })

    render(<MemoryRouter initialEntries={['/workflow/processes/process-1']}><Routes><Route path="/workflow/processes/:id" element={<ProcessPage />} /></Routes></MemoryRouter>)
    await screen.findByRole('tab', { name: 'Timeline' })
    expect(api.executionTimeline).not.toHaveBeenCalled()
    expect(screen.getByText('No process variables have been recorded.')).toBeInTheDocument()

    fireEvent.click(screen.getByRole('tab', { name: 'Timeline' }))

    expect(await screen.findByText('Workflow started')).toBeInTheDocument()
    await waitFor(() => expect(api.executionTimeline).toHaveBeenCalledWith('process-1', 0))
  })
  it('resolves audit names from the exact child execution diagram and survives unavailable history', async () => {
    api.getProcess.mockResolvedValue({ processInstanceId: 'process-1', workflowDefinitionId: 'workflow-1', workflowKey: 'approval', workflowVersion: 1, status: 'COMPLETED', variables: {} })
    api.runtimeDiagram.mockImplementation(async (id: string) => {
      if (id === 'unavailable-child') throw new Error('Historical diagram unavailable')
      return { processInstanceId: id, bpmnXml: id === 'child-1'
        ? '<definitions xmlns="http://www.omg.org/spec/BPMN/20100524/MODEL"><process id="child"><userTask id="Activity_generated" name="Historical finance review" /></process></definitions>'
        : '<definitions />', completedActivityIds: [], activeActivityIds: [], childProcesses: [] }
    })
    api.listTasks.mockResolvedValue([])
    api.executionTimeline.mockResolvedValue({ items: ['child-1', 'unavailable-child'].map((id) => ({
      id, kind: 'AUDIT', eventType: 'TASK_REJECTED', processInstanceId: id, activityId: 'Activity_generated',
      occurredAt: '2026-09-23T00:00:00Z', summary: 'User task rejected', details: {},
    })), page: 0, size: 50, totalElements: 2, totalPages: 1, first: true, last: true })
    render(<MemoryRouter initialEntries={['/workflow/processes/process-1']}><Routes><Route path="/workflow/processes/:id" element={<ProcessPage />} /></Routes></MemoryRouter>)
    fireEvent.click(await screen.findByRole('tab', { name: 'Timeline' }))
    expect(await screen.findByText('Rejected: Historical finance review')).toBeInTheDocument()
    expect(screen.getByText('Rejected: Approval step')).toBeInTheDocument()
    expect(api.runtimeDiagram).toHaveBeenCalledWith('child-1')
    expect(screen.queryByText('Historical diagram unavailable')).not.toBeInTheDocument()
  })
})

it('shows unresolved execution Error and queued recovery outside the timeline', async () => {
  api.getProcess.mockResolvedValue({ processInstanceId: 'process-error', workflowDefinitionId: 'workflow', workflowKey: 'reminder',
    workflowVersion: 1, status: 'FAILED', failureMessage: 'Reminder failed', recoveryStatus: 'RETRY_QUEUED', variables: {} })
  api.runtimeDiagram.mockResolvedValue({ bpmnXml: '<definitions/>', completedActivityIds: [], activeActivityIds: [], childProcesses: [] })
  api.listTasks.mockResolvedValue([])
  render(<MemoryRouter initialEntries={['/workflow/processes/process-error']}><Routes><Route path="/workflow/processes/:id" element={<ProcessPage />} /></Routes></MemoryRouter>)
  expect(await screen.findByText('Error')).toBeInTheDocument()
  expect(screen.getByText('Error — retry queued')).toBeInTheDocument()
  expect(screen.getByText('Reminder failed')).toBeInTheDocument()
})


function arrangeNavigation(children: object[] = []) {
  api.getProcess.mockResolvedValue({ processInstanceId: 'process-1', workflowDefinitionId: 'workflow-1',
    workflowKey: 'approval', workflowVersion: 2, status: 'COMPLETED', variables: {} })
  api.runtimeDiagram.mockResolvedValue({ processInstanceId: 'process-1', bpmnXml: '<definitions />',
    completedActivityIds: [], activeActivityIds: [], childProcesses: children })
  api.listTasks.mockResolvedValue([])
}

it('returns from task execution to Workflow Incidents through the actual incident link', async () => {
  arrangeNavigation()
  api.listIncidents.mockResolvedValue({ items: [{ id: 'task-failure', category: 'TASK_COMPLETION', severity: 'ERROR',
    status: 'OPEN', processInstanceId: 'process-1', errorCode: 'TASK_FAILED', safeMessage: 'The task needs review.',
    firstOccurredAt: '2026-10-14T00:00:00Z', lastOccurredAt: '2026-10-14T00:00:00Z', attemptCount: 1 }],
    page: 0, size: 25, totalElements: 1, totalPages: 1, first: true, last: true })
  render(<MemoryRouter initialEntries={['/workflow/dead-letters?status=OPEN#history']}><Routes>
    <Route path="/workflow/dead-letters" element={<IncidentsPage />} />
    <Route path="/workflow/processes/:id" element={<ProcessPage />} />
  </Routes></MemoryRouter>)
  fireEvent.click(await screen.findByRole('link', { name: 'Open task execution' }))
  const back = await screen.findByRole('link', { name: /Back to Workflow Incidents/ })
  expect(back).toHaveAttribute('href', '/workflow/dead-letters?status=OPEN#history')
  await screen.findByRole('link', { name: 'View workflow for this execution' })
  expect(within(screen.getByRole('navigation', { name: 'Runtime navigation' })).getAllByRole('link')).toHaveLength(2)
  fireEvent.click(back)
  expect(await screen.findByRole('heading', { name: 'Workflow Incidents' })).toBeInTheDocument()
})

it.each([
  ['/workflow/executions?status=FAILED', 'Back to Execution Monitor'],
  ['/workflow/workflows/workflow-1/edit?mode=test', 'Back to Workflow Editor'],
  ['/workflow/cases/42', 'Back to case'],
])('uses the source destination after direct loading or refresh: %s', async (source, label) => {
  arrangeNavigation()
  render(<MemoryRouter initialEntries={[processExecutionPath('process-1', source)]}><Routes>
    <Route path="/workflow/processes/:id" element={<ProcessPage />} />
  </Routes></MemoryRouter>)
  expect(await screen.findByRole('link', { name: new RegExp(label) })).toHaveAttribute('href', source)
  await screen.findByRole('link', { name: 'View workflow for this execution' })
  expect(within(screen.getByRole('navigation', { name: 'Runtime navigation' })).getAllByRole('link')).toHaveLength(2)
})

it('keeps the original module destination when opening a reusable child execution', async () => {
  arrangeNavigation([{ processInstanceId: 'child-1', workflowKey: 'reusableApproval', workflowVersion: 1,
    status: 'COMPLETED', callActivityId: 'call-1' }])
  render(<MemoryRouter initialEntries={[processExecutionPath('process-1', '/workflow/dead-letters')]}><Routes>
    <Route path="/workflow/processes/:id" element={<ProcessPage />} />
  </Routes></MemoryRouter>)
  const child = await screen.findByRole('link', { name: /reusableApproval v1/ })
  expect(child).toHaveAttribute('href', '/workflow/processes/child-1?returnTo=%2Fworkflow%2Fdead-letters')
  fireEvent.click(child)
  expect(await screen.findByRole('link', { name: /Back to Workflow Incidents/ })).toHaveAttribute('href', '/workflow/dead-letters')
})

it('uses the Execution Monitor fallback for an unknown or external return destination', async () => {
  arrangeNavigation()
  render(<MemoryRouter initialEntries={['/workflow/processes/process-1?returnTo=https%3A%2F%2Fexample.invalid']}><Routes>
    <Route path="/workflow/processes/:id" element={<ProcessPage />} />
  </Routes></MemoryRouter>)
  expect(await screen.findByRole('link', { name: /Back to Execution Monitor/ })).toHaveAttribute('href', '/workflow/executions')
})

it.each([false, true])('retains a task refusal when process refresh fails=%s without losing load errors', async (refreshFails) => {
  api.getProcess.mockResolvedValue({ processInstanceId: 'denial-process', workflowDefinitionId: 'workflow-1', workflowKey: 'fixture', workflowVersion: 1, status: 'WAITING', variables: {} })
  api.runtimeDiagram.mockResolvedValue({ processInstanceId: 'denial-process', bpmnXml: '<definitions />', completedActivityIds: [], activeActivityIds: [], childProcesses: [] })
  api.listTasks.mockResolvedValue([{ id: 'denial-task', name: 'Prepare work', taskDefinitionKey: 'prepare', processInstanceId: 'denial-process', processDefinitionId: 'definition', assignee: 'worker', candidateGroups: [], priority: 50, createdAt: '', completionAction: 'COMPLETE', canComplete: true }])
  api.completeTask.mockRejectedValueOnce(Object.assign(new Error('You cannot complete this task.'), { status: 403, code: 'TASK_NOT_ASSIGNEE' }))
  render(<MemoryRouter initialEntries={['/workflow/processes/denial-process']}><Routes><Route path="/workflow/processes/:id" element={<ProcessPage />} /></Routes></MemoryRouter>)
  const complete = await screen.findByRole('button', { name: 'Complete work' })
  api.listTasks.mockResolvedValue([])
  if (refreshFails) api.getProcess.mockRejectedValueOnce(new Error('Could not reload the process'))
  fireEvent.click(complete)
  expect(await screen.findByRole('alert')).toHaveTextContent('You cannot complete this task.')
  if (refreshFails) {
    expect(await screen.findByText('Could not reload the process')).toBeInTheDocument()
    await waitFor(() => expect(screen.getByRole('button', { name: 'Complete work' })).toBeEnabled())
  } else {
    await waitFor(() => expect(screen.queryByRole('button', { name: 'Complete work' })).not.toBeInTheDocument())
    expect(screen.getByRole('alert')).toHaveTextContent('You cannot complete this task.')
  }
})
