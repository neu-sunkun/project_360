import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react'
import { afterEach, expect, it, vi } from 'vitest'
import { DirectoryUserNames, DirectoryUserText } from './DirectoryUserName'
import { CaseApprovalProgress } from './CaseApprovalProgress'
import { CaseProcessTimeline } from './CaseProcessTimeline'
import { ExecutionTimeline } from './ExecutionTimeline'
import { DirectoryUserField } from './DirectoryUserField'
import { CaseTaskAssignee } from './CaseTaskAssignee'
import { DefinitionAuditTimeline } from './DefinitionAuditTimeline'
import type { ExecutionTimelineEvent, WorkflowTask } from '../api/types'

const api = vi.hoisted(() => ({ getDirectoryUser: vi.fn(), assignTask: vi.fn(),
  listDirectoryUsers: vi.fn().mockResolvedValue({ items: [], provider: 'entra' }) }))
vi.mock('../api/client', () => ({ api }))
const id = 'entra-11111111-1111-1111-1111-111111111111-22222222-2222-2222-2222-222222222222'
const task: WorkflowTask = { id: 'task', name: 'Finance review', taskDefinitionKey: 'review',
  processInstanceId: 'process', processDefinitionId: 'definition', assignee: id,
  candidateGroups: [], priority: 50, createdAt: '2026-10-06T00:00:00Z', completionAction: 'APPROVAL' }
const event: ExecutionTimelineEvent = { id: 'event', kind: 'AUDIT', eventType: 'TASK_APPROVED',
  actor: id, taskId: 'previous-task', activityId: 'review', occurredAt: task.createdAt,
  summary: `Approved by ${id}`, details: { assignee: id } }
const page = { items: [event], page: 0, size: 50, totalElements: 1, totalPages: 1, first: true, last: true }
afterEach(() => { cleanup(); vi.clearAllMocks() })

it('shares names across case approvals, histories and published assignee details while retaining IDs', async () => {
  api.getDirectoryUser.mockResolvedValue({ id, name: 'Tan Sin Hao' })
  const change = vi.fn()
  render(<DirectoryUserNames>
    <CaseApprovalProgress tasks={[task]} events={[event]} caseStatus="PENDING_APPROVAL" />
    <CaseProcessTimeline page={page} loading={false} onLoadMore={vi.fn()} />
    <ExecutionTimeline page={page} loading={false} onLoadMore={vi.fn()} />
    <DirectoryUserField label="Assignee" value={id} placeholder="" readOnly onChange={change} onSelect={change} />
    <CaseTaskAssignee task={task} onChanged={change} />
  </DirectoryUserNames>)
  fireEvent.click(screen.getByRole('button', { name: 'Show approval details' }))
  await waitFor(() => expect(screen.getAllByText('Tan Sin Hao').length).toBeGreaterThanOrEqual(8))
  expect(screen.getByRole('combobox')).toBeDisabled()
  expect(screen.getByRole('option', { name: 'Tan Sin Hao' })).toHaveValue(id)
  expect(api.getDirectoryUser).toHaveBeenCalledTimes(1)
  expect(screen.queryByText(id)).not.toBeInTheDocument()
  expect(change).not.toHaveBeenCalled()
  expect(task.assignee).toBe(id)
  expect(event.actor).toBe(id)
})

it('resolves audit actors and embedded identity values without interpreting arbitrary identifiers', async () => {
  api.getDirectoryUser.mockResolvedValue({ id, name: 'Tan Sin Hao' })
  render(<DirectoryUserNames><DirectoryUserText text={`User ${id} approved. ref-${id}-suffix`} />
    <DefinitionAuditTimeline events={[{ id: 1, definitionId: 'definition', definitionType: 'WORKFLOW', definitionKey: 'workflow',
      action: 'PUBLISHED', version: 1, actor: id, occurredAt: task.createdAt,
      summary: 'Version published', details: { approver: id } }]}
      last busy={false} onLoadOlder={vi.fn()} />
  </DirectoryUserNames>)
  await waitFor(() => expect(screen.getAllByText('Tan Sin Hao')).toHaveLength(3))
  expect(screen.getByText(`approved. ref-${id}-suffix`, { exact: false })).toBeInTheDocument()
  expect(api.getDirectoryUser).toHaveBeenCalledTimes(1)
})

it('submits the stable directory ID when a readable general-task selection is saved', async () => {
  const nextId = id.replace(/22222222/g, '33333333')
  api.getDirectoryUser.mockResolvedValue({ id, name: 'Tan Sin Hao' })
  api.listDirectoryUsers.mockResolvedValue({ items: [{ id: nextId, name: 'Next Assignee', email: 'next@example.com' }] })
  api.assignTask.mockResolvedValue({ ...task, assignee: nextId })
  const changed = vi.fn()
  render(<CaseTaskAssignee task={{ ...task, completionAction: 'COMPLETE', canReassign: true }} onChanged={changed} />)
  await screen.findByRole('option', { name: 'Tan Sin Hao' })
  fireEvent.change(screen.getByRole('combobox'), { target: { value: nextId } })
  fireEvent.click(screen.getByRole('button', { name: 'Save assignee' }))
  await waitFor(() => expect(changed).toHaveBeenCalledTimes(1))
  expect(api.assignTask).toHaveBeenCalledWith('task', nextId)
})
