import { act, cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { MemoryRouter } from 'react-router-dom'
import { CasesPage } from './CasesPage'
import { configureWorkflowPlatformRuntime } from '../../../frontend/flowable-shared-components/src/platform/runtime'

const api = vi.hoisted(() => ({
  listWorkflows: vi.fn(), listCases: vi.fn(), syncCaseWorkflow: vi.fn(), listProcessTreeTasks: vi.fn(), listCasePageTasks: vi.fn(),
  listDirectoryUsers: async () => ({ provider: 'local', page: 0, size: 100, totalElements: 6,
    items: ['Alice Tan', 'Bob Lim', 'Charlie Wong', 'Dana Lee', 'Evelyn Goh', 'Frank Chen'].map(name => ({
      id: 'local-' + name.split(' ')[0].toLowerCase(), name, email: name.split(' ')[0].toLowerCase() + '@example.com', enabled: true })) }),
  assignTask: vi.fn(), completeTask: vi.fn(), retryCaseWorkflow: vi.fn(),
}))
vi.mock('../../../frontend/flowable-shared-components/src/api/client', () => ({ api }))

beforeEach(() => {
  api.listWorkflows.mockResolvedValue([{ key: 'contract', name: 'Contract Approval' }])
  api.listCasePageTasks.mockRejectedValue(Object.assign(new Error('Older server'), { status: 404 }))
})

afterEach(() => { cleanup(); configureWorkflowPlatformRuntime({}); vi.clearAllMocks() })

function casePage(items: unknown[], page = 0, size = 25, totalElements = items.length) {
  const totalPages = totalElements === 0 ? 0 : Math.ceil(totalElements / size)
  return { items, page, size, totalElements, totalPages, first: page === 0, last: totalPages === 0 || page >= totalPages - 1 }
}

describe('case list approvals', () => {
  const running = (id: number) => ({ id, caseNumber: 'CA-FAST-' + id, requestTypeName: 'Contract',
    status: 'PENDING_APPROVAL', createdAt: '2026-10-23T00:00:00Z', workflow: {
      workflowDefinitionKey: 'contract', workflowInstanceId: 'process-' + id, status: 'RUNNING' } })
  const approval = (id: number, canApprove = true) => ({ id: 'task-' + id, name: 'Approval',
    processInstanceId: 'process-' + id, assignee: 'manager', candidateGroups: [], canApprove })

  it('external task row shows notice', async () => {
    api.listCases.mockResolvedValue({ ...casePage([running(1), running(2)]), snapshotToken: 'stable' })
    api.listCasePageTasks.mockResolvedValue([
      { processInstanceId: 'process-1', available: true, tasks: [{ ...approval(1, false), externalApplication: 'PIF', canComplete: false, canReassign: false,
        groupVoting: { stageId: 'external-stage', status: 'BLOCKED', canVote: true, canChangeGroup: true } }] },
      { processInstanceId: 'process-2', available: true, tasks: [approval(2)] },
    ])
    render(<MemoryRouter><CasesPage /></MemoryRouter>)
    expect(await screen.findByText('Handled in PIF')).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Approve CA-FAST-1' })).not.toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Reject CA-FAST-1' })).not.toBeInTheDocument()
    expect(screen.queryByRole('link', { name: 'Review approval' })).not.toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Approve CA-FAST-2' })).toBeEnabled()
  })

  it.each([false, true])('refreshes task permissions and preserves the server refusal message after a quick approval 403; refresh fails=%s', async (refreshFails) => {
    api.listCases.mockResolvedValue({ ...casePage([running(1)]), snapshotToken: 'stable' })
    api.listCasePageTasks.mockResolvedValue([{ processInstanceId: 'process-1', available: true, tasks: [approval(1)] }])
    api.completeTask.mockRejectedValueOnce(Object.assign(new Error('Case creators cannot approve their own case.'), { status: 403, code: 'TASK_SELF_APPROVAL_FORBIDDEN' }))
    render(<MemoryRouter><CasesPage /></MemoryRouter>)
    const approve = await screen.findByRole('button', { name: 'Approve CA-FAST-1' })
    if (refreshFails) api.listCases.mockRejectedValueOnce(new Error('Refresh failed'))
    fireEvent.click(approve)
    expect(await screen.findByText('Case creators cannot approve their own case.')).toBeInTheDocument()
    if (refreshFails) {
      await waitFor(() => expect(screen.getAllByRole('alert').map(alert => alert.textContent).join(' ')).toMatch(/couldn't load the cases/))
      expect(screen.getAllByRole('alert').map(alert => alert.textContent).join(' ')).toContain('Case creators cannot approve their own case.')
    } else await waitFor(() => expect(api.listCasePageTasks).toHaveBeenCalledTimes(2))
  })

  it('renders rows and permits paging while one batch permission lookup is still pending', async () => {
    let finish!: (value: unknown) => void
    api.listCases.mockImplementation(async (page = 0) => ({ ...casePage([running(page + 1)], page, 25, 60), snapshotToken: 'stable' }))
    api.listCasePageTasks.mockImplementationOnce(() => new Promise(resolve => { finish = resolve }))
      .mockResolvedValue([{ processInstanceId: 'process-2', available: true, tasks: [approval(2)] }])
    render(<MemoryRouter><CasesPage /></MemoryRouter>)
    await screen.findByText('CA-FAST-1')
    expect(screen.getByText('Checking task permissions…')).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Approve CA-FAST-1' })).not.toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Next Page' })).toBeEnabled()
    const firstSignal = api.listCasePageTasks.mock.calls[0][1] as AbortSignal
    fireEvent.click(screen.getByRole('button', { name: 'Next Page' }))
    await screen.findByRole('button', { name: 'Approve CA-FAST-2' })
    expect(firstSignal.aborted).toBe(true)
    await act(async () => { finish([{ processInstanceId: 'process-1', available: true, tasks: [approval(1)] }]) })
    expect(screen.getByRole('button', { name: 'Approve CA-FAST-2' })).toBeEnabled()
    expect(screen.queryByText('CA-FAST-1')).not.toBeInTheDocument()
    expect(api.listProcessTreeTasks).not.toHaveBeenCalled()
    expect(api.listCasePageTasks).toHaveBeenCalledTimes(2)
  })

  it('disables previously verified approval controls until fresh permissions arrive', async () => {
    // Keep live recovery from racing the task read triggered by Search.
    configureWorkflowPlatformRuntime({
      fetcher: async () => new Response(new ReadableStream(), {
        headers: { 'content-type': 'text/event-stream' },
      }),
    })
    let finish!: (value: unknown) => void
    api.listCases.mockResolvedValue({ ...casePage([running(1)]), snapshotToken: 'stable' })
    api.listCasePageTasks.mockResolvedValueOnce([{ processInstanceId: 'process-1', available: true, tasks: [approval(1)] }])
      .mockImplementationOnce(() => new Promise(resolve => { finish = resolve }))
    render(<MemoryRouter><CasesPage /></MemoryRouter>)
    await screen.findByRole('button', { name: 'Approve CA-FAST-1' })
    fireEvent.click(screen.getByRole('button', { name: 'Search' }))
    await screen.findByText('Checking task permissions…')
    expect(screen.getByRole('button', { name: 'Approve CA-FAST-1' })).toBeDisabled()
    fireEvent.click(screen.getByRole('button', { name: 'Approve CA-FAST-1' }))
    expect(api.completeTask).not.toHaveBeenCalled()
    await waitFor(() => expect(api.listCasePageTasks).toHaveBeenCalledTimes(2))
    await act(async () => { finish([{ processInstanceId: 'process-1', available: true, tasks: [approval(1, false)] }]) })
    expect(screen.queryByRole('button', { name: 'Approve CA-FAST-1' })).not.toBeInTheDocument()
  })

  it('keeps a failed row read-only while unrelated fresh rows remain actionable and offers Retry', async () => {
    api.listCases.mockResolvedValue({ ...casePage([running(1), running(2)]), snapshotToken: 'stable' })
    api.listCasePageTasks.mockResolvedValue([
      { processInstanceId: 'process-1', available: false, tasks: [] },
      { processInstanceId: 'process-2', available: true, tasks: [approval(2)] },
    ])
    render(<MemoryRouter><CasesPage /></MemoryRouter>)
    expect(await screen.findByRole('button', { name: 'Approve CA-FAST-2' })).toBeEnabled()
    expect(screen.queryByRole('button', { name: 'Approve CA-FAST-1' })).not.toBeInTheDocument()
    expect(screen.getByText(/Task information is unavailable/)).toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: 'Retry updates' }))
    await waitFor(() => expect(api.listCases).toHaveBeenLastCalledWith(0, 25, '', '', '', 'stable'))
  })

  it('reuses workflow names across pages, looks up unseen keys and reloads names on Refresh', async () => {
    api.listCases.mockImplementation(async (page = 0) => {
      if (page === 3) throw Object.assign(new Error('Expired'), { code: 'CASE_SNAPSHOT_EXPIRED' })
      return { ...casePage([{ ...running(page + 1), workflow: { workflowDefinitionKey: page === 2 ? 'other' : 'contract', status: 'COMPLETED' } }], page, 25, 100), snapshotToken: 'stable' }
    })
    api.listWorkflows.mockResolvedValueOnce([{ key: 'contract', name: 'Contract Approval' }])
      .mockResolvedValueOnce([{ key: 'contract', name: 'Premature rename' }, { key: 'other', name: 'Other Workflow' }])
      .mockResolvedValue([{ key: 'contract', name: 'Renamed Contract' }])
    render(<MemoryRouter><CasesPage /></MemoryRouter>)
    await screen.findByText('Contract Approval')
    fireEvent.click(screen.getByRole('button', { name: 'Next Page' }))
    await screen.findByText('CA-FAST-2')
    expect(api.listWorkflows).toHaveBeenCalledTimes(1)
    fireEvent.click(screen.getByRole('button', { name: 'Next Page' }))
    await screen.findByText('Other Workflow')
    expect(api.listWorkflows).toHaveBeenCalledTimes(2)
    fireEvent.click(screen.getByRole('button', { name: 'Previous Page' }))
    await screen.findByText('Contract Approval')
    expect(screen.queryByText('Premature rename')).not.toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: 'Next Page' }))
    await screen.findByText('Other Workflow')
    fireEvent.click(screen.getByRole('button', { name: 'Next Page' }))
    fireEvent.click(await screen.findByRole('button', { name: 'Refresh' }))
    await screen.findByText('Renamed Contract')
    expect(api.listWorkflows).toHaveBeenCalledTimes(3)
  })

  it('refreshes from page one without the old snapshot when case access changes', async () => {
    configureWorkflowPlatformRuntime({ fetcher: async () => new Response(new ReadableStream<Uint8Array>(), {
      headers: { 'content-type': 'text/event-stream' },
    }) })
    const completedCase = (id: number) => ({ ...running(id), workflow: { workflowDefinitionKey: 'contract', status: 'COMPLETED' } })
    api.listCases.mockResolvedValue({ ...casePage([completedCase(1)], 0, 25, 60), snapshotToken: 'before-access-change' })
    render(<MemoryRouter><CasesPage /></MemoryRouter>)
    await screen.findByText('CA-FAST-1')
    fireEvent.change(screen.getByLabelText('Search cases'), { target: { value: 'Contract' } })
    fireEvent.click(screen.getByRole('button', { name: 'Search' }))
    await waitFor(() => expect(screen.getByRole('button', { name: 'Next Page' })).toBeEnabled())

    api.listCases.mockRejectedValueOnce(Object.assign(new Error('Snapshot filters changed'), {
      status: 409, code: 'CASE_SNAPSHOT_FILTER_CHANGED',
    }))
    fireEvent.click(screen.getByRole('button', { name: 'Next Page' }))
    const refresh = await screen.findByRole('button', { name: 'Refresh' })
    expect(screen.getByRole('alert')).toHaveTextContent('Select Refresh to load current results.')
    expect(api.listCases).toHaveBeenLastCalledWith(1, 25, 'Contract', '', '', 'before-access-change')

    api.listCases.mockResolvedValue({ ...casePage([completedCase(2)]), snapshotToken: 'after-access-change' })
    fireEvent.click(refresh)
    expect(await screen.findByText('CA-FAST-2')).toBeInTheDocument()
    expect(api.listCases).toHaveBeenLastCalledWith(0, 25, 'Contract')
    expect(screen.queryByRole('alert')).not.toBeInTheDocument()
  })

  it.each(['', 'Contract'])('preserves the %s result set through page navigation until Refresh resets to page one', async search => {
    const a='a'.repeat(64), b='b'.repeat(64)
    let stream: ReadableStreamDefaultController<Uint8Array> | undefined, changed=false
    configureWorkflowPlatformRuntime({fetcher:async()=>new Response(new ReadableStream<Uint8Array>({start(controller){stream=controller}}),{headers:{'content-type':'text/event-stream'}})})
    api.listCases.mockImplementation(async (page=0,size=25,_search='',_from='',_to='',snapshot?:string)=>{
      const fresh=changed&&!snapshot
      const item={id:page+1,caseNumber:(fresh?'NEW':'OLD')+'-'+page,requestTypeName:'Contract',status:'COMPLETED',createdAt:'2026-10-23T00:00:00Z',workflow:{workflowDefinitionKey:'contract',status:'COMPLETED'}}
      return {...casePage([item],page,size,fresh?80:60),snapshotToken:fresh?'new-snapshot':'old-snapshot',liveRevision:fresh?b:a}
    })
    render(<MemoryRouter><CasesPage/></MemoryRouter>)
    await screen.findByText('OLD-0')
    if(search){fireEvent.change(screen.getByLabelText('Search cases'),{target:{value:search}});fireEvent.click(screen.getByRole('button',{name:'Search'}));await waitFor(()=>expect(api.listCases).toHaveBeenLastCalledWith(0,25,search))}
    await waitFor(()=>expect(screen.getByRole('button',{name:'Next Page'})).toBeEnabled())
    fireEvent.click(screen.getByRole('button',{name:'Next Page'}));await screen.findByText('OLD-1')
    const calls=api.listCases.mock.calls.length;changed=true
    await act(async()=>{stream!.enqueue(new TextEncoder().encode(`event: revision\ndata: {"protocol":2,"revision":"${b}"}\n\n`))})
    await screen.findByRole('button',{name:'Refresh'})
    expect(api.listCases.mock.calls).toHaveLength(calls);expect(screen.getByText('OLD-1')).toBeInTheDocument()
    fireEvent.click(screen.getByRole('button',{name:'Next Page'}));await screen.findByText('OLD-2')
    expect(api.listCases).toHaveBeenLastCalledWith(2,25,search,'','','old-snapshot')
    expect(screen.getByText('51–60 of 60 cases')).toBeInTheDocument()
    fireEvent.click(screen.getByRole('button',{name:'First'}));await screen.findByText('OLD-0')
    expect(screen.getByRole('button',{name:'Refresh'})).toBeInTheDocument()
    fireEvent.click(screen.getByRole('button',{name:'Refresh'}));await screen.findByText('NEW-0')
    expect(screen.getByText('Page 1 of 4')).toBeInTheDocument();expect(screen.getByText('1–25 of 80 cases')).toBeInTheDocument()
    expect(screen.queryByRole('button',{name:'Refresh'})).not.toBeInTheDocument()
    expect(screen.getByLabelText('Search cases')).toHaveValue(search)
  })
  it('combines created dates with text search, preserves them on paging and clears all filters', async () => {
    const item = { id: 1, caseNumber: 'CA-DATE', requestTypeName: 'Contract', status: 'COMPLETED',
      createdAt: '2026-10-10T16:00:00Z', workflow: { workflowDefinitionKey: 'contract', status: 'COMPLETED' } }
    api.listCases.mockImplementation(async (page, size) => casePage([item], page, size, 60))
    render(<MemoryRouter><CasesPage /></MemoryRouter>)
    await waitFor(() => expect(screen.getByRole('button', { name: 'Search' })).toBeEnabled())
    fireEvent.change(screen.getByLabelText('Search cases'), { target: { value: ' Contract ' } })
    fireEvent.change(screen.getByLabelText('Created from'), { target: { value: '2026-10-11' } })
    fireEvent.change(screen.getByLabelText('Created to'), { target: { value: '2026-10-12' } })
    expect(api.listCases).toHaveBeenCalledTimes(1)
    fireEvent.click(screen.getByRole('button', { name: 'Search' }))
    await waitFor(() => expect(api.listCases).toHaveBeenLastCalledWith(0, 25, 'Contract', '2026-10-11', '2026-10-12'))
    await waitFor(() => expect(screen.getByRole('button', { name: 'Next Page' })).toBeEnabled())
    fireEvent.click(screen.getByRole('button', { name: 'Next Page' }))
    await waitFor(() => expect(api.listCases).toHaveBeenLastCalledWith(1, 25, 'Contract', '2026-10-11', '2026-10-12'))
    await waitFor(() => expect(screen.getByLabelText('Rows per page')).toBeEnabled())
    fireEvent.change(screen.getByLabelText('Rows per page'), { target: { value: '50' } })
    await waitFor(() => expect(api.listCases).toHaveBeenLastCalledWith(0, 50, 'Contract', '2026-10-11', '2026-10-12'))
    await waitFor(() => expect(screen.getByRole('button', { name: 'Clear' })).toBeEnabled())
    fireEvent.click(screen.getByRole('button', { name: 'Clear' }))
    await waitFor(() => expect(api.listCases).toHaveBeenLastCalledWith(0, 50))
    expect(screen.getByLabelText('Created from')).toHaveValue('')
    expect(screen.getByLabelText('Created to')).toHaveValue('')
    expect(screen.getByLabelText('Search cases')).toHaveValue('')
    expect(screen.getByText(new Date(item.createdAt).toLocaleString('en-SG', { timeZone: 'Asia/Singapore' }))).toBeInTheDocument()
  })

  it.each([['2026-10-11', ''], ['', '2026-10-12'], ['2026-10-11', '2026-10-11']])(
    'supports an open-ended or single-day date search (%s to %s)', async (from, to) => {
      api.listCases.mockResolvedValue(casePage([]))
      render(<MemoryRouter><CasesPage /></MemoryRouter>)
      await waitFor(() => expect(screen.getByRole('button', { name: 'Search' })).toBeEnabled())
      fireEvent.change(screen.getByLabelText('Created from'), { target: { value: from } })
      fireEvent.change(screen.getByLabelText('Created to'), { target: { value: to } })
      fireEvent.click(screen.getByRole('button', { name: 'Search' }))
      await waitFor(() => expect(api.listCases).toHaveBeenLastCalledWith(0, 25, '', from, to))
      expect(await screen.findByText('No cases match your search.')).toBeInTheDocument()
    })

  it('explains an inverted date range without replacing the applied results', async () => {
    api.listCases.mockResolvedValue(casePage([]))
    render(<MemoryRouter><CasesPage /></MemoryRouter>)
    await waitFor(() => expect(screen.getByRole('button', { name: 'Search' })).toBeEnabled())
    fireEvent.change(screen.getByLabelText('Created from'), { target: { value: '2026-10-12' } })
    fireEvent.change(screen.getByLabelText('Created to'), { target: { value: '2026-10-11' } })
    fireEvent.click(screen.getByRole('button', { name: 'Search' }))
    expect(screen.getByRole('alert')).toHaveTextContent('on or after the Created from date')
    expect(api.listCases).toHaveBeenCalledTimes(1)
    fireEvent.click(screen.getByRole('button', { name: 'Clear' }))
    expect(screen.queryByRole('alert')).not.toBeInTheDocument()
  })

  it('submits server-side search and clears it without changing page size', async () => {
    api.listCases.mockResolvedValue(casePage([]));
    render(<MemoryRouter><CasesPage /></MemoryRouter>)
    await waitFor(() => expect(screen.getByRole('button', { name: 'Search' })).toBeEnabled())
    fireEvent.change(screen.getByLabelText('Search cases'), { target: { value: ' PI-202610 ' } })
    fireEvent.click(screen.getByRole('button', { name: 'Search' }))
    await waitFor(() => expect(api.listCases).toHaveBeenLastCalledWith(0, 25, 'PI-202610'))
    await waitFor(() => expect(screen.getByRole('button', { name: 'Clear' })).toBeEnabled())
    fireEvent.click(screen.getByRole('button', { name: 'Clear' }))
    await waitFor(() => expect(api.listCases).toHaveBeenLastCalledWith(0, 25))
    expect(screen.getByLabelText('Search cases')).toHaveValue('')
  })

  it('shows the workflow name for generated keys while retaining the pinned version', async () => {
    const key = 'contract_amendment_d81677ff4b4f414aae376d9734cba6d7'
    api.listWorkflows.mockResolvedValue([{ key, name: 'Contract Amendment' }])
    api.listCases.mockResolvedValue(casePage([{ id: 99, caseNumber: 'CA-202610-0000099',
      requestTypeName: 'Contract', requestTypeCode: 'CONTRACT', status: 'COMPLETED',
      createdAt: '2026-10-01T00:00:00Z', workflow: { workflowDefinitionKey: key,
        workflowDefinitionVersion: 1, status: 'COMPLETED' } }]))
    render(<MemoryRouter><CasesPage /></MemoryRouter>)
    expect(await screen.findByText('Contract Amendment v1')).toBeInTheDocument()
    expect(screen.queryByText(new RegExp(key))).not.toBeInTheDocument()
    expect(api.listWorkflows).toHaveBeenCalledWith('MAIN', expect.any(AbortSignal))
  })

  it('keeps stored cases visible when workflow names cannot be loaded', async () => {
    api.listWorkflows.mockRejectedValue(new Error('Service offline'))
    api.listCases.mockResolvedValue(casePage([{ id: 99, caseNumber: 'CA-202610-0000099',
      requestTypeName: 'Contract', requestTypeCode: 'CONTRACT', status: 'COMPLETED',
      createdAt: '2026-10-01T00:00:00Z', workflow: { workflowDefinitionKey: 'secret_internal_key',
        workflowDefinitionVersion: 1, status: 'COMPLETED' } }]))
    render(<MemoryRouter><CasesPage /></MemoryRouter>)
    expect(await screen.findByText('CA-202610-0000099')).toBeInTheDocument()
    expect(screen.getByText('Workflow name unavailable v1')).toBeInTheDocument()
    expect(screen.queryByText(/secret_internal_key/)).not.toBeInTheDocument()
  })

  it('opts the case list into labelled responsive rows without changing its table semantics', async () => {
    const item = {
      id: 6, caseNumber: 'CA-202609-0000006', requestTypeId: 1, requestTypeCode: 'CONTRACT',
      requestTypeName: 'Contract', numberingSchemeId: 1, numberingSchemeVersion: 1,
      status: 'COMPLETED', payload: {}, createdBy: 'tester', createdAt: '2026-09-17T00:00:00Z',
      updatedAt: '2026-09-17T00:00:00Z', workflow: { workflowDefinitionKey: 'contract',
        workflowDefinitionVersion: 2, workflowInstanceId: 'process-6', status: 'COMPLETED' },
    }
    api.listCases.mockResolvedValue(casePage([item]))

    render(<MemoryRouter><CasesPage /></MemoryRouter>)

    await screen.findByText('CA-202609-0000006')
    expect(screen.getByRole('main')).toHaveClass('responsive-page', 'cases-page')
    expect(screen.getByRole('table', { name: 'Cases' })).toHaveClass('responsive-data-list', 'case-table')
    expect(screen.getByRole('cell', { name: /CA-202609-0000006/ })).toHaveAttribute('data-label', 'Case')
    expect(screen.getByText('Contract', { selector: 'strong' }).closest('[role=cell]')).toHaveAttribute('data-label', 'Request type')
    expect(screen.queryByText('No active task')).not.toBeInTheDocument()
    expect(screen.getByRole('columnheader', { name: 'Assignee' })).toBeInTheDocument()
    expect(api.listProcessTreeTasks).not.toHaveBeenCalled()
    expect(screen.getByRole('cell', { name: 'COMPLETED' })).toHaveAttribute('data-label', 'Case status')
    expect(await screen.findByRole('cell', { name: /Contract Approval v2/ })).toHaveAttribute('data-label', 'Workflow')
  })

  it('synchronizes a running case and exposes its approval action', async () => {
    const item = {
      id: 7, caseNumber: 'CA-202609-0000007', requestTypeId: 1, requestTypeCode: 'CONTRACT',
      requestTypeName: 'Contract', numberingSchemeId: 1, numberingSchemeVersion: 1,
      status: 'IN_PROGRESS', payload: {}, createdBy: 'tester', createdAt: '2026-09-17T00:00:00Z',
      updatedAt: '2026-09-17T00:00:00Z', workflow: { workflowDefinitionKey: 'contract',
        workflowDefinitionVersion: 2, workflowInstanceId: 'process-7', status: 'RUNNING' },
    }
    api.listCases.mockResolvedValue(casePage([item], 0, 25, 6078))
    api.syncCaseWorkflow.mockResolvedValue({ ...item, status: 'PENDING_APPROVAL', currentStep: 'Manager Approval', workflow: { ...item.workflow, status: 'RUNNING' } })
    api.listProcessTreeTasks.mockResolvedValue([])

    render(<MemoryRouter><CasesPage /></MemoryRouter>)

    expect(await screen.findByRole('link', { name: 'View case' })).toHaveAttribute('href', '/workflow/cases/7')
    expect(api.listCases).toHaveBeenCalledWith(0, 25)
    expect(api.syncCaseWorkflow).toHaveBeenCalledWith(7)
    expect(screen.getByText('1–25 of 6,078 cases')).toBeInTheDocument()
    expect(screen.getByText('PENDING_APPROVAL')).toBeInTheDocument()
    expect(screen.queryByRole('link', { name: 'Open workflow' })).not.toBeInTheDocument()
  })

  it('directly approves one task whose exact assignee was resolved by the workflow', async () => {
    const item = {
      id: 8, caseNumber: 'CA-202609-0000008', requestTypeId: 1, requestTypeCode: 'CONTRACT',
      requestTypeName: 'Contract', numberingSchemeId: 1, numberingSchemeVersion: 1,
      status: 'PENDING_APPROVAL', payload: {}, createdBy: 'tester', createdAt: '2026-09-17T00:00:00Z',
      updatedAt: '2026-09-17T00:00:00Z', workflow: { workflowDefinitionKey: 'contract',
        workflowDefinitionVersion: 2, workflowInstanceId: 'process-8', status: 'RUNNING' },
    }
    const task = { id: 'task-8', name: 'Manager Approval', taskDefinitionKey: 'approvalTask',
      processInstanceId: 'process-8', processDefinitionId: 'definition-1', assignee: 'manager.one', canApprove: true,
      candidateGroups: [], createdAt: '2026-09-17T00:00:00Z', priority: 50 }
    api.listCases.mockResolvedValue(casePage([item]))
    api.syncCaseWorkflow.mockResolvedValue(item)
    api.listProcessTreeTasks.mockResolvedValue([task])
    api.completeTask.mockResolvedValue(undefined)

    render(<MemoryRouter><CasesPage /></MemoryRouter>)

    fireEvent.click(await screen.findByRole('button', { name: 'Approve CA-202609-0000008' }))
    await waitFor(() => expect(api.completeTask).toHaveBeenCalledWith('task-8', {
      approved: true,
      approvalComment: '',
      approvedBy: 'manager.one',
    }))
    expect(screen.getByRole('combobox', { name: 'Approver - Manager Approval' })).toBeDisabled()
    expect(screen.queryByRole('button', { name: 'Save assignee' })).not.toBeInTheDocument()
    expect(api.syncCaseWorkflow).toHaveBeenCalledWith(8)
  })

  it('directly rejects one task with the correct outcome variables', async () => {
    const item = {
      id: 10, caseNumber: 'CA-202609-0000010', requestTypeId: 1, requestTypeCode: 'CONTRACT',
      requestTypeName: 'Contract', numberingSchemeId: 1, numberingSchemeVersion: 1,
      status: 'PENDING_APPROVAL', payload: {}, createdBy: 'tester', createdAt: '2026-09-17T00:00:00Z',
      updatedAt: '2026-09-17T00:00:00Z', workflow: { workflowDefinitionKey: 'contract',
        workflowDefinitionVersion: 2, workflowInstanceId: 'process-10', status: 'RUNNING' },
    }
    const task = { id: 'task-10', name: 'Manager Approval', taskDefinitionKey: 'approvalTask',
      processInstanceId: 'process-10', processDefinitionId: 'definition-1', assignee: 'manager.one', canApprove: true,
      candidateGroups: [], createdAt: '2026-09-17T00:00:00Z', priority: 50 }
    api.listCases.mockResolvedValue(casePage([item]))
    api.syncCaseWorkflow.mockResolvedValue(item)
    api.listProcessTreeTasks.mockResolvedValue([task])
    api.completeTask.mockResolvedValue(undefined)

    render(<MemoryRouter><CasesPage /></MemoryRouter>)

    fireEvent.click(await screen.findByRole('button', { name: 'Reject CA-202609-0000010' }))
    await waitFor(() => expect(api.completeTask).toHaveBeenCalledWith('task-10', {
      approved: false,
      approvalComment: '',
      approvedBy: 'manager.one',
    }))
    expect(api.syncCaseWorkflow).toHaveBeenCalledWith(10)
  })

  it('opens the case when more than one approval is active', async () => {
    const item = {
      id: 9, caseNumber: 'CA-202609-0000009', requestTypeId: 1, requestTypeCode: 'CONTRACT',
      requestTypeName: 'Contract', numberingSchemeId: 1, numberingSchemeVersion: 1,
      status: 'PENDING_APPROVAL', payload: {}, createdBy: 'tester', createdAt: '2026-09-17T00:00:00Z',
      updatedAt: '2026-09-17T00:00:00Z', workflow: { workflowDefinitionKey: 'contract',
        workflowDefinitionVersion: 2, workflowInstanceId: 'process-9', status: 'RUNNING' },
    }
    api.listCases.mockResolvedValue(casePage([item]))
    api.syncCaseWorkflow.mockResolvedValue(item)
    api.listProcessTreeTasks.mockResolvedValue([
      { id: 'task-a', assignee: 'manager.one' },
      { id: 'task-b', assignee: 'risk.one' },
    ])

    render(<MemoryRouter><CasesPage /></MemoryRouter>)

    expect(await screen.findByRole('link', { name: 'View case' })).toHaveAttribute('href', '/workflow/cases/9')
    expect(screen.queryByRole('button', { name: /Approve CA-/ })).not.toBeInTheDocument()
  })

  it('loads the next page from the server instead of keeping every case in the browser', async () => {
    const first = {
      id: 1, caseNumber: 'CA-202609-0000001', requestTypeId: 1, requestTypeCode: 'CONTRACT',
      requestTypeName: 'Contract', numberingSchemeId: 1, numberingSchemeVersion: 1,
      status: 'COMPLETED', payload: {}, createdBy: 'tester', createdAt: '2026-09-17T00:00:00Z',
      updatedAt: '2026-09-17T00:00:00Z', workflow: { workflowDefinitionKey: 'contract',
        workflowDefinitionVersion: 2, workflowInstanceId: 'process-1', status: 'COMPLETED' },
    }
    const second = { ...first, id: 26, caseNumber: 'CA-202609-0000026' }
    api.listCases
      .mockResolvedValueOnce(casePage([first], 0, 25, 26))
      .mockResolvedValueOnce(casePage([second], 1, 25, 26))

    render(<MemoryRouter><CasesPage /></MemoryRouter>)

    expect(await screen.findByText('CA-202609-0000001')).toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: 'Next Page' }))

    expect(await screen.findByText('CA-202609-0000026')).toBeInTheDocument()
    expect(api.listCases).toHaveBeenLastCalledWith(1, 25)
    expect(screen.getByText('26–26 of 26 cases')).toBeInTheDocument()
    expect(screen.queryByText('CA-202609-0000001')).not.toBeInTheDocument()
  })
  it('assigns general work from the visible list and refreshes the task without approval controls', async () => {
    const item = { id: 11, caseNumber: 'CA-202610-0000011', requestTypeName: 'General work',
      status: 'IN_PROGRESS', createdAt: '2026-10-01T00:00:00Z', workflow: {
        workflowDefinitionKey: 'general', workflowDefinitionVersion: 1, workflowInstanceId: 'process-11', status: 'RUNNING' } }
    const task = { id: 'work-11', name: 'Prepare case', taskDefinitionKey: 'prepare',
      processInstanceId: 'child-11', processDefinitionId: 'definition-11', completionAction: 'COMPLETE', canReassign: true,
      assignee: 'alice', candidateGroups: [], priority: 50, createdAt: '2026-10-01T00:00:00Z' }
    api.listCases.mockResolvedValue(casePage([item]))
    api.syncCaseWorkflow.mockResolvedValue(item)
    api.listProcessTreeTasks.mockResolvedValue([task])
    api.assignTask.mockImplementation(async () => {
      api.listProcessTreeTasks.mockResolvedValue([{ ...task, assignee: 'local-bob' }])
      return { ...task, assignee: 'local-bob' }
    })
    render(<MemoryRouter><CasesPage /></MemoryRouter>)
    const input = await screen.findByRole('combobox', { name: 'Assignee - Prepare case' })
    await waitFor(() => expect(input).toBeEnabled())
    expect(screen.getByRole('columnheader', { name: 'Assignee' })).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: /Approve CA-/ })).not.toBeInTheDocument()
    await screen.findByRole('option', { name: 'Bob Lim' })
    fireEvent.change(input, { target: { value: 'local-bob' } })
    fireEvent.click(screen.getByRole('button', { name: 'Save assignee' }))
    await waitFor(() => expect(api.assignTask).toHaveBeenCalledWith('work-11', 'local-bob'))
    await waitFor(() => expect(input).toHaveValue('local-bob'))
    expect(api.syncCaseWorkflow.mock.calls.length).toBeGreaterThanOrEqual(2)
    expect(api.listProcessTreeTasks).toHaveBeenCalledWith('process-11')
  })

  it('shows separate general and approval assignments for concurrent current tasks', async () => {
    const item = { id: 12, caseNumber: 'CA-202610-0000012', requestTypeName: 'Mixed work',
      status: 'PENDING_APPROVAL', createdAt: '2026-10-01T00:00:00Z', workflow: {
        workflowDefinitionKey: 'mixed', workflowDefinitionVersion: 1, workflowInstanceId: 'process-12', status: 'RUNNING' } }
    api.listCases.mockResolvedValue(casePage([item]))
    api.syncCaseWorkflow.mockResolvedValue(item)
    api.listProcessTreeTasks.mockResolvedValue([
      { id: 'general-12', name: 'Prepare', completionAction: 'REVIEW', canReassign: true, assignee: 'alice', candidateGroups: [] },
      { id: 'approval-12', name: 'Manager approval', completionAction: 'APPROVAL', assignee: 'manager', candidateGroups: [] },
    ])
    render(<MemoryRouter><CasesPage /></MemoryRouter>)
    await waitFor(() => expect(screen.getByRole('combobox', { name: 'Assignee - Prepare' })).toBeEnabled())
    expect(screen.getByRole('combobox', { name: 'Approver - Manager approval' })).toBeDisabled()
    expect(screen.getAllByRole('button', { name: 'Save assignee' })).toHaveLength(1)
  })

})

it('shows workflow Error while preserving the underlying case business state', async () => {
  const failed = { id: 90, caseNumber: 'CA-ERROR', requestTypeName: 'Contract', requestTypeCode: 'CONTRACT',
    status: 'PENDING_APPROVAL', createdAt: '2026-10-06T00:00:00Z', workflow: { workflowDefinitionKey: 'contract',
    workflowDefinitionVersion: 1, status: 'FAILED', workflowInstanceId: 'process-error', lastError: 'FlowableException: Reminder failed [INTERNAL_ERROR] trace=private' } }
  api.listCases.mockResolvedValue(casePage([failed]))
  api.syncCaseWorkflow.mockResolvedValue(failed)
  api.listProcessTreeTasks.mockResolvedValue([])
  render(<MemoryRouter><CasesPage /></MemoryRouter>)
  expect(await screen.findByText('An error occurred while processing this case. Please contact support with the case number.')).toBeInTheDocument()
  expect(screen.queryByText(/FlowableException|INTERNAL_ERROR|trace=private/)).not.toBeInTheDocument()
  expect(screen.getAllByText('Error')).toHaveLength(2)
  expect(screen.queryByRole('link', { name: 'Review recovery' })).not.toBeInTheDocument()
  expect(api.retryCaseWorkflow).not.toHaveBeenCalled()
})

it('explains a pending workflow start without exposing diagnostics or offering retry', async () => {
  api.listCases.mockResolvedValue(casePage([{ id: 91, caseNumber: 'CA-PENDING', requestTypeName: 'Contract',
    status: 'SUBMITTED', createdAt: '2026-10-12T00:00:00Z', workflow: { workflowDefinitionKey: 'contract',
    status: 'PENDING_START', lastError: 'DECISION_NO_MATCH: missing approverGroup. Retry through Case API.' } }]))
  render(<MemoryRouter><CasesPage /></MemoryRouter>)
  expect(await screen.findByText('Your case has been saved, but the workflow has not started. Please contact support with the case number.')).toBeInTheDocument()
  expect(screen.queryByText(/DECISION_NO_MATCH|approverGroup|Retry/)).not.toBeInTheDocument()
  expect(screen.queryByRole('button', { name: /retry/i })).not.toBeInTheDocument()
  expect(api.retryCaseWorkflow).not.toHaveBeenCalled()
})

it('uses a simple accessible message when the case list request fails', async () => {
  api.listCases.mockRejectedValueOnce(new Error('HTTP 502: upstream java.net.ConnectException'))
  render(<MemoryRouter><CasesPage /></MemoryRouter>)
  expect(await screen.findByRole('alert')).toHaveTextContent("We couldn't load the cases.")
  expect(screen.queryByText(/ConnectException|HTTP 502/)).not.toBeInTheDocument()
})

it.each([
  [401, 'Your session has expired. Please sign in again to continue.'],
  [403, "You don't have permission to perform this action."],
  [404, 'The requested information is no longer available.'],
  [409, 'This case has changed.'],
])('explains a %s response without showing backend details', async (status, message) => {
  api.listCases.mockRejectedValueOnce(Object.assign(new Error('private backend configuration'), { status }))
  render(<MemoryRouter><CasesPage /></MemoryRouter>)
  expect(await screen.findByRole('alert')).toHaveTextContent(message)
  expect(screen.queryByText('private backend configuration')).not.toBeInTheDocument()
})
