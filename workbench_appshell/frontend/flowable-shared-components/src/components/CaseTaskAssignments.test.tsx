import { cleanup, render, screen, within } from '@testing-library/react'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import type { WorkflowTask } from '../api/types'
import { configureWorkflowPlatformRuntime } from '../platform/runtime'
import { CaseTaskAssignments } from './CaseTaskAssignments'

const prefix = 'entra-11111111-1111-4111-8111-111111111111-'
const first = prefix + 'aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa'
const second = prefix + 'bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb'
const names = new Map([[first, 'Fixture voter one'], [second, 'Fixture voter two']])
const fetcher = vi.fn(async (url: string) => {
  if (url.includes('/directory/users/')) {
    const id = decodeURIComponent(url.slice(url.lastIndexOf('/') + 1))
    return new Response(JSON.stringify({ id, name: names.get(id), enabled: true }))
  }
  if (url.includes('/directory/users?')) return new Response(JSON.stringify({ provider: 'local', items: [] }))
  throw new Error(`Unexpected fixture request: ${url}`)
})
function task(id: string, assignee: string, stageId = 'stage-one'): WorkflowTask {
  return { id, assignee, name: 'Group approval task', taskDefinitionKey: 'approval', processInstanceId: 'process',
    processDefinitionId: 'definition', candidateGroups: [], createdAt: '', priority: 50, completionAction: 'APPROVAL',
    groupVoting: { stageId, status: 'PENDING', approvalsRequired: 2, rejectionsRequired: 1, approvals: 0,
      rejections: 0, groupName: 'Fixture approval group', groupId: 'local-fixture', canChangeGroup: false } }
}
beforeEach(() => { fetcher.mockClear(); configureWorkflowPlatformRuntime({ fetcher, workflowApiBasePath: '/workflow' }) })
afterEach(() => { cleanup(); configureWorkflowPlatformRuntime({}) })

it('shows one group heading and aligned voter list for a voting invocation', async () => {
  render(<CaseTaskAssignments tasks={[task('one', first), task('two', second)]} onChanged={vi.fn()} compact />)
  expect(screen.getAllByText('Approval group - Fixture approval group')).toHaveLength(1)
  expect(screen.getAllByText('Approvers:')).toHaveLength(1)
  const list = screen.getByRole('list', { name: 'Approvers' })
  expect(await within(list).findByText('Fixture voter one')).toBeInTheDocument()
  expect(await within(list).findByText('Fixture voter two')).toBeInTheDocument()
  expect(within(list).getAllByRole('listitem')).toHaveLength(2)
  expect(screen.queryByText('Group approval task')).not.toBeInTheDocument()
  expect(screen.queryByRole('button')).not.toBeInTheDocument()
  expect(fetcher).toHaveBeenCalledTimes(2)
})

it('does not merge separate voting stages that use the same configured group', async () => {
  render(<CaseTaskAssignments tasks={[task('one', first), task('two', second, 'stage-two')]} onChanged={vi.fn()} />)
  expect(screen.getAllByText('Approval group - Fixture approval group')).toHaveLength(2)
  expect(screen.getAllByRole('list', { name: 'Approvers' })).toHaveLength(2)
  await screen.findByText('Fixture voter two')
})

it('keeps ordinary approval assignments separate and read-only', async () => {
  const tasks = [task('one', first), task('two', second)].map(item => ({ ...item, groupVoting: undefined }))
  render(<CaseTaskAssignments tasks={tasks} onChanged={vi.fn()} />)
  const selects = screen.getAllByRole('combobox', { name: 'Approver - Group approval task' })
  expect(selects).toHaveLength(2)
  for (const select of selects) expect(select).toBeDisabled()
  await screen.findByRole('option', { name: 'Fixture voter one' })
})

it('updates the combined list as individual voter tasks finish', async () => {
  const { rerender } = render(<CaseTaskAssignments tasks={[task('one', first), task('two', second)]} onChanged={vi.fn()} />)
  await screen.findByText('Fixture voter one')
  rerender(<CaseTaskAssignments tasks={[task('two', second)]} onChanged={vi.fn()} />)
  expect(await screen.findByText('Fixture voter two')).toBeInTheDocument()
  expect(screen.queryByText('Fixture voter one')).not.toBeInTheDocument()
  expect(screen.getAllByRole('listitem')).toHaveLength(1)
})
