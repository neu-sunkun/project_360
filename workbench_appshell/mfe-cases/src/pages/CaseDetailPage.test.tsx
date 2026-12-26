import { cleanup, fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { MemoryRouter, Route, Routes } from 'react-router-dom'
import { CaseDetailPage } from './CaseDetailPage'
import { configureWorkflowPlatformRuntime, workflowPlatformRuntime } from '../../../frontend/flowable-shared-components/src/platform/runtime'

const api = vi.hoisted(() => ({
  getCase: vi.fn(), syncCaseWorkflow: vi.fn(), listProcessTreeTasks: vi.fn(),
  getProcess: vi.fn(), runtimeDiagram: vi.fn(), executionTimeline: vi.fn(),
  listWorkflows: vi.fn(), caseWorkflowVersion: vi.fn(), groupVotingStages: vi.fn(async () => []),
  approvalGroups: vi.fn(), changePausedApprovalGroup: vi.fn(),
  claimTask: vi.fn(), completeTask: vi.fn(), listDirectoryUsers: async () => ({ provider: 'local', page: 0, size: 100, totalElements: 6,
    items: ['Alice Tan', 'Bob Lim', 'Charlie Wong', 'Dana Lee', 'Evelyn Goh', 'Frank Chen'].map(name => ({
      id: 'local-' + name.split(' ')[0].toLowerCase(), name, email: name.split(' ')[0].toLowerCase() + '@example.com', enabled: true })) }),
  assignTask: vi.fn(),
}))
vi.mock('../../../frontend/flowable-shared-components/src/api/client', () => ({ api }))
vi.mock('../../../frontend/flowable-shared-components/src/components/RuntimeViewer', () => ({ RuntimeViewer: ({ childProcesses = [], onChildProcessSelect }: {
  childProcesses?: Array<{ callActivityId: string; processInstanceId: string }>
  onChildProcessSelect?: (child: { callActivityId: string; processInstanceId: string }) => void
}) => <div>Fixed workflow diagram{childProcesses.map((child) => <button type="button" key={child.processInstanceId}
  onClick={() => onChildProcessSelect?.(child)}>Select {child.callActivityId}</button>)}</div> }))

beforeEach(() => {
  configureWorkflowPlatformRuntime({ fetcher: async () => new Response(new ReadableStream<Uint8Array>(), {
    headers: { 'content-type': 'text/event-stream' },
  }) })
})

afterEach(() => { cleanup(); configureWorkflowPlatformRuntime({}); vi.clearAllMocks() })

describe('external case tasks', () => {
  const item = { id: 51, caseNumber: 'PIF-51', requestTypeName: 'PIF request', requestTypeCode: 'PIF',
    status: 'IN_PROGRESS', createdBy: 'local-alice', payload: {}, createdAt: '2026-10-21T00:00:00Z',
    workflow: { workflowDefinitionKey: 'fixture', workflowDefinitionVersion: 1, workflowInstanceId: 'process-51', status: 'RUNNING' } }
  const review = { id: 'pif-task', name: 'PIF review', taskDefinitionKey: 'review', completionAction: 'REVIEW',
    processInstanceId: 'process-51', processDefinitionId: 'definition', assignee: 'local-alice', candidateGroups: [],
    priority: 50, createdAt: '', externalApplication: 'PIF', canApprove: false, canComplete: false, canReassign: false }
  const vote = { ...review, completionAction: 'APPROVAL', groupVoting: {
    stageId: 'pif-stage', groupName: 'PIF approvers', status: 'BLOCKED',
    approvalsRequired: 2, rejectionsRequired: 1, approvals: 0, rejections: 0,
    canVote: false, canChangeGroup: true,
  } }
  const refusal = () => Object.assign(new Error('Handled in PIF. Act from there.'), { status: 403, code: 'CASE_HANDLED_EXTERNALLY' })

  beforeEach(() => {
    const bpmnXml = '<definitions xmlns="http://www.omg.org/spec/BPMN/20100524/MODEL"><process id="fixture"><userTask id="review" name="PIF review" /></process></definitions>'
    api.getCase.mockResolvedValue(item)
    api.syncCaseWorkflow.mockResolvedValue(item)
    api.getProcess.mockResolvedValue({ processInstanceId: 'process-51', workflowDefinitionId: 'definition', workflowKey: 'fixture', workflowVersion: 1, status: 'WAITING', variables: {} })
    api.listWorkflows.mockResolvedValue([{ id: 'definition', name: 'Fixture workflow' }])
    api.runtimeDiagram.mockResolvedValue({ processInstanceId: 'process-51', bpmnXml, completedActivityIds: [], activeActivityIds: ['review'], childProcesses: [] })
    api.executionTimeline.mockResolvedValue({ items: [], page: 0, size: 50, totalElements: 0, totalPages: 0, first: true, last: true })
  })

  function openCase() {
    render(<MemoryRouter initialEntries={['/workflow/cases/51']}><Routes><Route path="/workflow/cases/:id" element={<CaseDetailPage />} /></Routes></MemoryRouter>)
  }

  it('external task shows notice and no action buttons', async () => {
    api.listProcessTreeTasks.mockResolvedValue([review])
    openCase()
    expect(await screen.findByText('Handled in PIF')).toBeInTheDocument()
    expect(screen.getByRole('combobox', { name: 'Assignee - PIF review' })).toBeDisabled()
    expect(screen.queryByRole('button', { name: /^(approve|reject|complete|claim|review|save assignee)/i })).not.toBeInTheDocument()
  })

  it('admin sees reassign on external task', async () => {
    api.listProcessTreeTasks.mockResolvedValue([{ ...review, canReassign: true }])
    openCase()
    expect(await screen.findByText('Handled in PIF')).toBeInTheDocument()
    const assignee = screen.getByRole('combobox', { name: 'Assignee - PIF review' })
    await waitFor(() => expect(assignee).toBeEnabled())
    fireEvent.change(assignee, { target: { value: 'local-bob' } })
    expect(screen.getByRole('button', { name: 'Save assignee' })).toBeEnabled()
    expect(screen.queryByRole('button', { name: 'Review' })).not.toBeInTheDocument()
  })

  it('shows an external voting group without vote or group change actions', async () => {
    api.listProcessTreeTasks.mockResolvedValue([{ ...vote, groupVoting: { ...vote.groupVoting, canVote: true } }])
    openCase()
    expect(await screen.findByText('Handled in PIF')).toBeInTheDocument()
    expect(screen.getByText('Approval group - PIF approvers')).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: /^(Approve|Reject|Change approval group)$/ })).not.toBeInTheDocument()
  })

  it('shows the external refusal and refreshes a stale group editor', async () => {
    api.listProcessTreeTasks.mockResolvedValueOnce([{ ...vote, externalApplication: null }]).mockResolvedValue([vote])
    api.approvalGroups.mockResolvedValue([{ id: 'other-group', name: 'Other approval group', members: ['local-bob'] }])
    api.changePausedApprovalGroup.mockRejectedValueOnce(refusal())
    openCase()
    fireEvent.click(await screen.findByRole('button', { name: 'Change approval group' }))
    await screen.findByRole('option', { name: 'Other approval group (1 members)' })
    fireEvent.change(screen.getByRole('combobox', { name: 'Approval group' }), { target: { value: 'other-group' } })
    fireEvent.change(screen.getByLabelText('Reason for changing the group'), { target: { value: 'Fix assignment' } })
    fireEvent.click(screen.getByRole('button', { name: 'Change group and resume voting' }))
    expect(await screen.findByRole('alert')).toHaveTextContent('Handled in PIF. Act from there.')
    expect(await screen.findByText('Handled in PIF')).toBeInTheDocument()
    expect(screen.getAllByRole('alert')).toHaveLength(1)
    expect(screen.queryByRole('button', { name: 'Change group and resume voting' })).not.toBeInTheDocument()
    expect(api.changePausedApprovalGroup).toHaveBeenCalledTimes(1)
  })

  it('server refusal is shown', async () => {
    const task = { ...review, name: 'PIF work', completionAction: 'COMPLETE' }
    api.listProcessTreeTasks.mockResolvedValueOnce([{ ...task, externalApplication: null, canComplete: true }])
      .mockResolvedValue([task])
    api.completeTask.mockRejectedValueOnce(refusal())
    openCase()
    const complete = await screen.findByRole('button', { name: 'Complete work' })
    await waitFor(() => expect(complete).toBeEnabled())
    fireEvent.click(complete)
    expect(await screen.findByRole('alert')).toHaveTextContent('Handled in PIF. Act from there.')
    expect(await screen.findByText('Handled in PIF')).toBeInTheDocument()
    expect(screen.getByRole('combobox', { name: 'Assignee - PIF work' })).toHaveValue('local-alice')
    expect(screen.queryByRole('button', { name: 'Complete work' })).not.toBeInTheDocument()
    expect(api.completeTask).toHaveBeenCalledTimes(1)
  })
})

it('ignores focus and clears a previously visible case when explicit refresh loses access', async () => {
  const item = { id: 51, caseNumber: 'LOST-ACCESS-51', requestTypeName: 'Fixture request', requestTypeCode: 'FIXTURE',
    status: 'SUBMITTED', createdBy: 'fixture-creator', payload: {}, createdAt: '2026-10-21T00:00:00Z', workflow: { status: 'PENDING_START' } }
  api.getCase.mockResolvedValueOnce(item).mockRejectedValue({ status: 404 })
  render(<MemoryRouter initialEntries={['/workflow/cases/51']}><Routes><Route path="/workflow/cases/:id" element={<CaseDetailPage />} /></Routes></MemoryRouter>)
  await screen.findByText('LOST-ACCESS-51')
  fireEvent.focus(window)
  expect(api.getCase).toHaveBeenCalledTimes(1)
  fireEvent.click(screen.getByRole('button', { name: 'Refresh status' }))
  await waitFor(() => expect(screen.queryByText('LOST-ACCESS-51')).not.toBeInTheDocument())
  expect(screen.getByRole('alert')).toHaveTextContent('no longer available')
})

it.each([
  { group: true, allowed: true }, { group: true, allowed: false },
  { group: false, allowed: true }, { group: false, allowed: true, denied: true }, { group: false, allowed: true, denied: true, refreshFails: true }, { group: false, allowed: false }, { group: false, allowed: undefined },
].map(test => ({ denied: false, refreshFails: false, ...test })))('shows Case approval only for the assigned viewer: %j', async ({ group, allowed, denied, refreshFails }) => {
  const item = { id: 51, caseNumber: 'FIXTURE-51', requestTypeName: 'Fixture request', requestTypeCode: 'FIXTURE',
    status: 'PENDING_APPROVAL', createdBy: 'fixture-creator', payload: {}, createdAt: '2026-10-21T00:00:00Z',
    workflow: { workflowDefinitionKey: 'fixture', workflowDefinitionVersion: 1, workflowInstanceId: 'process-51', status: 'RUNNING' } }
  const xml = '<definitions xmlns="http://www.omg.org/spec/BPMN/20100524/MODEL"><process id="fixture"><userTask id="approval" name="Fixture approval" /></process></definitions>'
  const base = { id: 'mine', name: 'Fixture approval', taskDefinitionKey: 'approval', processInstanceId: 'process-51',
    processDefinitionId: 'definition', assignee: 'fixture-assignee', candidateGroups: [], priority: 50, createdAt: '', canApprove: allowed }
  const voting = { stageId: 'stage', groupName: 'Fixture group', status: 'PENDING', approvalsRequired: 2,
    rejectionsRequired: 1, approvals: 0, rejections: 0, canVote: allowed }
  api.getCase.mockResolvedValue(item); api.syncCaseWorkflow.mockResolvedValue(item)
  api.listProcessTreeTasks.mockResolvedValue([
    { ...base, groupVoting: group ? voting : undefined },
    { ...base, id: 'another-person', assignee: 'fixture-other', canApprove: false, groupVoting: group ? { ...voting, canVote: false } : undefined },
  ])
  api.getProcess.mockResolvedValue({ processInstanceId: 'process-51', workflowDefinitionId: 'workflow-51', workflowKey: 'fixture', workflowVersion: 1, status: 'WAITING', variables: {} })
  api.listWorkflows.mockResolvedValue([{ id: 'workflow-51', name: 'Fixture workflow' }])
  api.runtimeDiagram.mockResolvedValue({ processInstanceId: 'process-51', bpmnXml: xml, completedActivityIds: [], activeActivityIds: ['approval'], childProcesses: [] })
  api.executionTimeline.mockResolvedValue({ items: [], page: 0, size: 50, totalElements: 0, totalPages: 0, first: true, last: true })
  render(<MemoryRouter initialEntries={['/workflow/cases/51']}><Routes><Route path="/workflow/cases/:id" element={<CaseDetailPage />} /></Routes></MemoryRouter>)
  await screen.findByRole('heading', { name: 'Approval progress' })
  if (allowed) {
    const section = screen.getByRole('heading', { name: 'Case approval' }).closest('section')!
    expect(within(section).getAllByRole('button', { name: 'Approve' })).toHaveLength(1)
    expect(within(section).getByText('fixture-assignee')).toBeInTheDocument()
    expect(within(section).queryByText('fixture-other')).not.toBeInTheDocument()
  } else {
    expect(screen.queryByRole('heading', { name: 'Case approval' })).not.toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Approve' })).not.toBeInTheDocument()
  }
  expect(screen.getByText('Approval progress')).toBeInTheDocument()
  if (denied) {
    api.completeTask.mockRejectedValueOnce(Object.assign(new Error('Case creators cannot approve their own case.'), { status: 403, code: 'TASK_SELF_APPROVAL_FORBIDDEN' }))
    api.listProcessTreeTasks.mockResolvedValue([{ ...base, canApprove: false }, { ...base, id: 'remaining', name: 'Other work', completionAction: 'COMPLETE', canComplete: true }])
    if (refreshFails) api.getCase.mockRejectedValueOnce(new Error('Refresh failed'))
    fireEvent.click(screen.getByRole('button', { name: 'Approve' }))
    if (refreshFails) {
      await waitFor(() => expect(screen.getAllByRole('alert').map(alert => alert.textContent).join(' ')).toMatch(/couldn't load this case/))
      expect(screen.getAllByRole('alert').map(alert => alert.textContent).join(' ')).toContain('Case creators cannot approve their own case.')
    } else {
      await waitFor(() => expect(screen.queryByRole('button', { name: 'Approve' })).not.toBeInTheDocument())
      expect(screen.getByRole('alert')).toHaveTextContent('Case creators cannot approve their own case.')
      expect(screen.getByRole('button', { name: 'Complete work' })).toBeEnabled()
    }
  }
})

it.each(['PENDING_START', 'FAILED'])('explains %s without technical errors or recovery controls', async (status) => {
  api.getCase.mockResolvedValue({ id: 91, caseNumber: 'CA-PENDING', requestTypeName: 'Contract',
    requestTypeCode: 'CONTRACT', status: 'SUBMITTED', createdBy: 'tester', payload: {},
    createdAt: '2026-10-12T00:00:00Z', workflow: { workflowDefinitionKey: 'contract', status,
    lastError: 'DECISION_NO_MATCH: missing approverGroup. Retry queued.' } })
  render(<MemoryRouter initialEntries={['/workflow/cases/91']}><Routes><Route path="/workflow/cases/:id" element={<CaseDetailPage />} /></Routes></MemoryRouter>)
  expect(await screen.findByRole('status')).toHaveTextContent(status === 'PENDING_START'
    ? 'Your case has been saved, but the workflow has not started.'
    : 'Your case has been saved, but the workflow could not start.')
  expect(screen.getByRole('status')).toHaveTextContent('Please contact support with the case number.')
  expect(screen.getByText('Workflow not started')).toBeInTheDocument()
  expect(screen.queryByText(/DECISION_NO_MATCH|approverGroup|Retry queued/)).not.toBeInTheDocument()
  expect(screen.queryByRole('link', { name: /Execution Monitor|recovery/i })).not.toBeInTheDocument()
  expect(screen.queryByRole('button', { name: /retry/i })).not.toBeInTheDocument()
})

it('keeps the workflow error understandable when execution details are unavailable', async () => {
  api.getCase.mockResolvedValue({ id: 92, caseNumber: 'CA-FAILED', requestTypeName: 'Contract',
    requestTypeCode: 'CONTRACT', status: 'APPROVED', createdBy: 'tester', payload: {},
    createdAt: '2026-10-12T00:00:00Z', workflow: { workflowDefinitionKey: 'contract', status: 'FAILED',
    workflowInstanceId: 'process-92', lastError: 'SMTP 550 server.internal / FlowableException' } })
  api.syncCaseWorkflow.mockRejectedValueOnce(new Error('HTTP 503 upstream details'))
  render(<MemoryRouter initialEntries={['/workflow/cases/92']}><Routes><Route path="/workflow/cases/:id" element={<CaseDetailPage />} /></Routes></MemoryRouter>)
  expect(await screen.findByRole('status')).toHaveTextContent('An error occurred while processing this case.')
  expect(await screen.findByRole('alert')).toHaveTextContent("We couldn't load the latest workflow information.")
  expect(screen.queryByText(/SMTP 550|server.internal|FlowableException|HTTP 503/)).not.toBeInTheDocument()
})

describe('case approval detail', () => {
  it('excludes the unselected three-approval branch and refreshes progress on the two-approval route', async () => {
    const item = { id: 12, caseNumber: 'BRANCH-12', requestTypeName: 'Branch approval', requestTypeCode: 'BRANCH',
      status: 'PENDING_APPROVAL', payload: {}, createdBy: 'tester', createdAt: '2026-10-13T00:00:00Z',
      workflow: { workflowDefinitionKey: 'branch', workflowDefinitionVersion: 4, workflowInstanceId: 'branch-process', status: 'RUNNING' } }
    const flows = [['start', 'route'], ['route', 'short1'], ['route', 'long1'], ['short1', 'short2'], ['short2', 'end'],
      ['long1', 'long2'], ['long2', 'long3'], ['long3', 'end']]
    const xml = `<definitions xmlns="http://www.omg.org/spec/BPMN/20100524/MODEL"><process id="branch"><startEvent id="start"/><exclusiveGateway id="route"/>
      ${['short1', 'short2', 'long1', 'long2', 'long3'].map((id) => `<userTask id="${id}" name="${id}"/>`).join('')}<endEvent id="end"/>
      ${flows.map(([from, to]) => `<sequenceFlow id="${from}_${to}" sourceRef="${from}" targetRef="${to}"/>`).join('')}</process></definitions>`
    api.getCase.mockResolvedValue(item)
    api.syncCaseWorkflow.mockResolvedValue(item)
    api.getProcess.mockResolvedValue({ processInstanceId: 'branch-process', workflowDefinitionId: 'branch-definition',
      workflowKey: 'branch', workflowVersion: 4, status: 'WAITING', variables: {} })
    api.listWorkflows.mockResolvedValue([{ id: 'branch-definition', name: 'Branch workflow' }])
    api.runtimeDiagram.mockResolvedValue({ processInstanceId: 'branch-process', bpmnXml: xml,
      completedActivityIds: ['start', 'route'], activeActivityIds: ['short1'], childProcesses: [] })
    const task = { id: 'branch-task-1', name: 'short1', taskDefinitionKey: 'short1', processInstanceId: 'branch-process',
      processDefinitionId: 'branch-definition', assignee: 'local-alice', canApprove: true, candidateGroups: [], createdAt: '2026-10-13T00:00:00Z', priority: 50 }
    api.listProcessTreeTasks.mockResolvedValue([task])
    api.executionTimeline.mockResolvedValue({ items: [], page: 0, size: 50, totalElements: 0, totalPages: 0, first: true, last: true })
    render(<MemoryRouter initialEntries={['/workflow/cases/12']}><Routes><Route path="/workflow/cases/:id" element={<CaseDetailPage />} /></Routes></MemoryRouter>)
    await screen.findByRole('heading', { name: 'Case approval' })
    expect(screen.getByText('Required approvals').previousSibling).toHaveTextContent('2')
    expect(screen.getByText('Pending').previousSibling).toHaveTextContent('2')

    api.runtimeDiagram.mockResolvedValue({ processInstanceId: 'branch-process', bpmnXml: xml,
      completedActivityIds: ['start', 'route', 'short1'], activeActivityIds: ['short2'], childProcesses: [] })
    api.listProcessTreeTasks.mockResolvedValue([{ ...task, id: 'branch-task-2', name: 'short2', taskDefinitionKey: 'short2' }])
    api.executionTimeline.mockResolvedValue({ items: [{ id: 'branch-approved-1', kind: 'AUDIT', eventType: 'TASK_APPROVED',
      processInstanceId: 'branch-process', workflowKey: 'branch', workflowVersion: 4, activityId: 'short1', taskId: 'branch-task-1',
      actor: 'local-alice', occurredAt: '2026-10-13T00:01:00Z', summary: 'Approved', details: {} }],
      page: 0, size: 50, totalElements: 1, totalPages: 1, first: true, last: true })
    fireEvent.click(screen.getByRole('button', { name: 'Refresh status' }))
    await waitFor(() => expect(screen.getByText('Approved').previousSibling).toHaveTextContent('1'))
    expect(screen.getByText('Required approvals').previousSibling).toHaveTextContent('2')
    expect(screen.getByText('Pending').previousSibling).toHaveTextContent('1')
  })

  it('shows the running workflow, understandable timeline and complete approval progress', async () => {
    const item = {
      id: 7, caseNumber: 'CA-202609-0000007', requestTypeId: 1, requestTypeCode: 'CONTRACT',
      requestTypeName: 'Contract', numberingSchemeId: 1, numberingSchemeVersion: 1,
      status: 'PENDING_APPROVAL', currentStep: 'Manager Approval', payload: { amount: 12000 },
      createdBy: 'tester', createdAt: '2026-09-17T00:00:00Z', updatedAt: '2026-09-17T00:00:00Z',
      workflow: { workflowDefinitionKey: 'contract', workflowDefinitionVersion: 2,
        workflowInstanceId: 'process-7', status: 'RUNNING' },
    }
    api.getCase.mockResolvedValue(item)
    api.syncCaseWorkflow.mockResolvedValue(item)
    api.listProcessTreeTasks.mockResolvedValue([{ id: 'task-7', name: 'Manager Approval', taskDefinitionKey: 'managerApproval',
      processInstanceId: 'process-child', processDefinitionId: 'definition-child', assignee: 'manager.one', canApprove: true,
      candidateGroups: ['MANAGERS'], createdAt: '2026-09-17T00:00:00Z', priority: 50 }])
    api.getProcess.mockImplementation(async (processId: string) => processId === 'process-7' ? {
      processInstanceId: 'process-7', workflowDefinitionId: 'workflow-main', workflowKey: 'contract',
      workflowVersion: 2, status: 'WAITING', variables: {},
    } : {
      processInstanceId: 'process-child', workflowDefinitionId: 'workflow-child', workflowKey: 'approvalFlow',
      workflowVersion: 1, status: 'WAITING', variables: {},
    })
    const mainXml = `<?xml version="1.0"?><bpmn:definitions xmlns:bpmn="http://www.omg.org/spec/BPMN/20100524/MODEL" xmlns:app="https://uobkh.example/workflow-platform/bpmn"><bpmn:process id="contract"><bpmn:callActivity id="approvalFlow" name="Approval flow" calledElement="approvalFlow" app:reusableWorkflowId="workflow-child" app:reusableWorkflowVersion="1" /></bpmn:process></bpmn:definitions>`
    const childXml = `<?xml version="1.0"?><bpmn:definitions xmlns:bpmn="http://www.omg.org/spec/BPMN/20100524/MODEL" xmlns:app="https://uobkh.example/workflow-platform/bpmn"><bpmn:process id="approvalFlow"><bpmn:userTask id="firstApproval" name="Initial review" /><bpmn:userTask id="managerApproval" name="Manager Approval" /><bpmn:callActivity id="finalReview" calledElement="finalReview" app:reusableWorkflowId="workflow-final" app:reusableWorkflowVersion="3" /></bpmn:process></bpmn:definitions>`
    const finalXml = `<definitions xmlns="http://www.omg.org/spec/BPMN/20100524/MODEL"><process id="finalReview"><userTask id="finalApproval" name="Final sign-off" /></process></definitions>`
    api.runtimeDiagram.mockImplementation(async (processId: string) => processId === 'process-7' ? {
      processInstanceId: 'process-7', bpmnXml: mainXml, completedActivityIds: [], activeActivityIds: ['approvalFlow'],
      childProcesses: [{ callActivityId: 'approvalFlow', processInstanceId: 'process-child', workflowKey: 'approvalFlow', workflowVersion: 1, status: 'RUNNING' }],
    } : {
      processInstanceId: 'process-child', bpmnXml: childXml, completedActivityIds: ['firstApproval'],
      activeActivityIds: ['managerApproval'], childProcesses: [],
    })
    api.listWorkflows.mockResolvedValue([
      { id: 'workflow-main', workflowType: 'MAIN', name: 'Contract Approval' },
      { id: 'workflow-child', workflowType: 'REUSABLE', name: 'Approval Flow' },
    ])
    api.caseWorkflowVersion.mockImplementation(async (_processId: string, definitionId: string) => ({
      bpmnXml: definitionId === 'workflow-child' ? childXml : finalXml,
    })).mockRejectedValueOnce({ status: 503, code: 'CASE_ACCESS_UNAVAILABLE' })
    api.executionTimeline.mockResolvedValue({
      items: [{ id: 'audit-approved', kind: 'AUDIT', eventType: 'TASK_APPROVED',
        processInstanceId: 'process-child', workflowKey: 'approvalFlow', workflowVersion: 1,
        activityId: 'firstApproval', taskId: 'task-first', actor: 'local-user', outcome: 'APPROVED',
        occurredAt: '2026-09-16T04:00:00Z', summary: 'User task approved', details: { assignee: 'lead.one' } },
      { id: 'activity-manager', kind: 'ACTIVITY', eventType: 'ACTIVITY_STARTED', processInstanceId: 'process-child',
        workflowKey: 'approvalFlow', workflowVersion: 1, activityId: 'managerApproval', taskId: 'task-7',
        actor: 'manager.one', outcome: 'ACTIVE', occurredAt: '2026-09-17T00:00:00Z',
        summary: 'Manager Approval started', details: { activityType: 'userTask', activityName: 'Manager Approval' } }],
      page: 0, size: 50, totalElements: 2, totalPages: 1, first: true, last: true,
    })

    render(<MemoryRouter initialEntries={['/workflow/cases/7']}><Routes><Route path="/workflow/cases/:id" element={<CaseDetailPage />} /></Routes></MemoryRouter>)

    expect(await screen.findByRole('alert')).toHaveTextContent("We couldn't load the latest workflow information.")
    expect(screen.getByRole('alert')).not.toHaveTextContent(/no longer available|CASE_ACCESS_UNAVAILABLE/)
    fireEvent.click(screen.getByRole('button', { name: 'Refresh status' }))

    expect(await screen.findByRole('combobox', { name: 'Approver - Manager Approval' })).toBeDisabled()
    expect(await screen.findByRole('heading', { name: 'Case approval' })).toBeInTheDocument()
    expect(screen.queryByText('lead.one')).not.toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: 'Show approval details' }))
    expect(screen.getAllByText('manager.one').filter((element) => element.tagName !== 'OPTION')).toHaveLength(2)
    expect(screen.getByText('MANAGERS')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Approve' })).toBeEnabled()
    expect(screen.queryByLabelText('Test user')).not.toBeInTheDocument()
    expect(screen.queryByRole('link', { name: 'View execution history' })).not.toBeInTheDocument()
    expect(screen.getByText('Contract Approval v2')).toBeInTheDocument()
    expect(screen.getByText('Approval Flow v1')).toBeInTheDocument()
    expect(screen.getByText('Required approvals').previousSibling).toHaveTextContent('3')
    expect(screen.getByText('Approved').previousSibling).toHaveTextContent('1')
    expect(screen.getByText('Pending').previousSibling).toHaveTextContent('2')
    expect(screen.getByText('Pending counts all remaining required decisions. Later sequential approval steps will appear below when they become active.')).toBeInTheDocument()
    expect(screen.getByText('lead.one')).toBeInTheDocument()
    expect(screen.getByText('lead.one approved')).toBeInTheDocument()
    expect(screen.getByText('Waiting for approval: Manager Approval')).toBeInTheDocument()
    expect(screen.getByRole('table', { name: 'Case data' })).toHaveTextContent('Amount12,000')
    expect(screen.getByText('Fixed workflow diagram')).toBeInTheDocument()
    expect(screen.getByText('The diagram is fixed and cannot be dragged. Select a reusable workflow step to view its diagram.')).toBeInTheDocument()
    const diagramSection = screen.getByRole('heading', { name: 'Main workflow diagram' }).closest('section')
    expect(diagramSection?.previousElementSibling).toContainElement(screen.getByRole('heading', { name: 'Case data' }))
    expect(diagramSection?.previousElementSibling?.previousElementSibling).toHaveClass('case-summary')
    expect(diagramSection?.nextElementSibling).toContainElement(screen.getByRole('heading', { name: 'Approval progress' }))
    expect(within(diagramSection!).getByText(/Contract Approval v2/)).toBeInTheDocument()

    fireEvent.click(screen.getByRole('button', { name: 'Open Approval Flow v1' }))
    expect(await screen.findByRole('heading', { name: 'Reusable workflow diagram' })).toBeInTheDocument()
    expect(within(diagramSection!).getByText(/Approval Flow v1/)).toBeInTheDocument()
    expect(api.runtimeDiagram).toHaveBeenCalledWith('process-child')
    expect(api.listWorkflows.mock.calls).toEqual([[], []])
    expect(api.caseWorkflowVersion.mock.calls).toEqual([
      ['process-7', 'workflow-child', 1], ['process-7', 'workflow-child', 1], ['process-7', 'workflow-final', 3],
    ])

    fireEvent.click(screen.getByRole('button', { name: /Back to main workflow/ }))
    await waitFor(() => expect(screen.getByRole('heading', { name: 'Main workflow diagram' })).toBeInTheDocument())
    expect(within(diagramSection!).getByText(/Contract Approval v2/)).toBeInTheDocument()
  })

  it.each([
    ['case-user', false], ['workflow-editor', true], ['workflow-publisher', true],
  ])('shows the diagram without approval information and gates the version link for %s', async (role, canViewVersion) => {
    configureWorkflowPlatformRuntime({ ...workflowPlatformRuntime(), roles: [role] })
    const item = {
      id: 8, caseNumber: 'EM-202609-0000008', requestTypeId: 2, requestTypeCode: 'EMAIL_TEST',
      requestTypeName: 'Email Notification Test', numberingSchemeId: 2, numberingSchemeVersion: 1,
      status: 'COMPLETED', currentStep: 'Completed', payload: {},
      createdBy: 'tester', createdAt: '2026-09-28T00:00:00Z', updatedAt: '2026-09-28T00:00:00Z',
      workflow: { workflowDefinitionKey: 'testemail', workflowDefinitionVersion: 2,
        workflowInstanceId: 'process-8', status: 'COMPLETED' },
    }
    const xml = `<?xml version="1.0"?><bpmn:definitions xmlns:bpmn="http://www.omg.org/spec/BPMN/20100524/MODEL"><bpmn:process id="testemail"><bpmn:startEvent id="start" /><bpmn:endEvent id="end" /></bpmn:process></bpmn:definitions>`
    api.getCase.mockResolvedValue(item)
    api.syncCaseWorkflow.mockResolvedValue(item)
    api.listProcessTreeTasks.mockResolvedValue([])
    api.getProcess.mockResolvedValue({ processInstanceId: 'process-8', workflowDefinitionId: 'workflow-email',
      workflowKey: 'testemail', workflowVersion: 2, status: 'COMPLETED', variables: {} })
    api.runtimeDiagram.mockResolvedValue({ processInstanceId: 'process-8', bpmnXml: xml,
      completedActivityIds: ['start', 'end'], activeActivityIds: [], childProcesses: [] })
    api.listWorkflows.mockResolvedValue([{ id: 'workflow-email', name: 'Test Email' }])
    api.executionTimeline.mockResolvedValue({ items: [], page: 0, size: 50, totalElements: 0,
      totalPages: 0, first: true, last: true })

    render(<MemoryRouter initialEntries={['/workflow/cases/8']}><Routes><Route path="/workflow/cases/:id" element={<CaseDetailPage />} /></Routes></MemoryRouter>)

    const diagramHeading = await screen.findByRole('heading', { name: 'Main workflow diagram' })
    const versionLink = screen.queryByRole('link', { name: 'View workflow for this case' })
    if (canViewVersion) expect(versionLink).toHaveAttribute('href', '/workflow/workflows/workflow-email/versions/2?processInstanceId=process-8')
    else expect(versionLink).not.toBeInTheDocument()
    expect(diagramHeading.closest('section')?.previousElementSibling).toContainElement(screen.getByRole('heading', { name: 'Case data' }))
    expect(screen.queryByText('Task assignment')).not.toBeInTheDocument()
    expect(screen.queryByRole('heading', { name: 'Approval progress' })).not.toBeInTheDocument()
    expect(screen.queryByRole('heading', { name: 'Case approval' })).not.toBeInTheDocument()
    expect(screen.getByRole('heading', { name: 'Current process timeline' })).toBeInTheDocument()
    expect(screen.getByText('No case data was provided.')).toBeInTheDocument()
  })
  it('edits the active general-task assignee from the case summary and refreshes after saving', async () => {
    const item = {
      id: 8, caseNumber: 'EM-202609-0000008', requestTypeId: 2, requestTypeCode: 'EMAIL_TEST',
      requestTypeName: 'Email Notification Test', numberingSchemeId: 2, numberingSchemeVersion: 1,
      status: 'COMPLETED', currentStep: 'Completed', payload: {},
      createdBy: 'tester', createdAt: '2026-09-28T00:00:00Z', updatedAt: '2026-09-28T00:00:00Z',
      workflow: { workflowDefinitionKey: 'testemail', workflowDefinitionVersion: 2,
        workflowInstanceId: 'process-8', status: 'COMPLETED' },
    }
    const xml = `<?xml version="1.0"?><bpmn:definitions xmlns:bpmn="http://www.omg.org/spec/BPMN/20100524/MODEL"><bpmn:process id="testemail"><bpmn:startEvent id="start" /><bpmn:endEvent id="end" /></bpmn:process></bpmn:definitions>`
    api.getCase.mockResolvedValue(item)
    api.syncCaseWorkflow.mockResolvedValue(item)
    const currentTask = { id: 'general-1', name: 'Prepare case', taskDefinitionKey: 'prepare',
      processInstanceId: 'process-8', processDefinitionId: 'definition-8', assignee: 'alice',
      completionAction: 'REVIEW', canReassign: true, candidateGroups: [], priority: 50, createdAt: '2026-10-01T00:00:00Z' }
    api.listProcessTreeTasks.mockResolvedValue([currentTask])
    api.assignTask.mockImplementation(async () => {
      api.listProcessTreeTasks.mockResolvedValue([{ ...currentTask, assignee: 'local-bob' }])
      return { ...currentTask, assignee: 'local-bob' }
    })
    api.getProcess.mockResolvedValue({ processInstanceId: 'process-8', workflowDefinitionId: 'workflow-email',
      workflowKey: 'testemail', workflowVersion: 2, status: 'COMPLETED', variables: {} })
    api.runtimeDiagram.mockResolvedValue({ processInstanceId: 'process-8', bpmnXml: xml,
      completedActivityIds: ['start', 'end'], activeActivityIds: [], childProcesses: [] })
    api.listWorkflows.mockResolvedValue([{ id: 'workflow-email', name: 'Test Email' }])
    api.executionTimeline.mockResolvedValue({ items: [], page: 0, size: 50, totalElements: 0,
      totalPages: 0, first: true, last: true })

    render(<MemoryRouter initialEntries={['/workflow/cases/8']}><Routes><Route path="/workflow/cases/:id" element={<CaseDetailPage />} /></Routes></MemoryRouter>)

    const diagramHeading = await screen.findByRole('heading', { name: 'Main workflow diagram' })
    expect(diagramHeading.closest('section')?.previousElementSibling).toContainElement(screen.getByRole('heading', { name: 'Case data' }))
    const input = screen.getByRole('combobox', { name: 'Assignee - Prepare case' })
    await waitFor(() => expect(input).toBeEnabled())
    await screen.findByRole('option', { name: 'Bob Lim' })
    fireEvent.change(input, { target: { value: 'local-bob' } })
    fireEvent.click(screen.getByRole('button', { name: 'Save assignee' }))
    await waitFor(() => expect(api.assignTask).toHaveBeenCalledWith('general-1', 'local-bob'))
    await waitFor(() => expect(input).toHaveValue('local-bob'))
    expect(api.syncCaseWorkflow.mock.calls.length).toBeGreaterThanOrEqual(2)
    expect(screen.queryByRole('heading', { name: 'Approval progress' })).not.toBeInTheDocument()
    expect(screen.queryByRole('heading', { name: 'Case approval' })).not.toBeInTheDocument()
    expect(screen.getByRole('heading', { name: 'Current process timeline' })).toBeInTheDocument()
    expect(screen.getByText('No case data was provided.')).toBeInTheDocument()
  })
})
