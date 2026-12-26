import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import type { ExecutionTimelineEvent, PageResponse } from '../api/types'
import { CaseProcessTimeline } from './CaseProcessTimeline'

function approval(id: number): ExecutionTimelineEvent {
  return {
    id: `event-${id}`, kind: 'AUDIT', eventType: 'TASK_APPROVED', processInstanceId: 'process-1',
    workflowKey: 'approvalFlow', workflowVersion: 1, activityId: `approval-${id}`, taskId: `task-${id}`,
    actor: `Approver ${id}`, occurredAt: '2026-09-28T05:00:00Z', summary: `Approval ${id}`,
    details: { activityName: `Approval ${id}` },
  }
}

beforeEach(() => {
  vi.spyOn(HTMLElement.prototype, 'scrollHeight', 'get').mockReturnValue(2000)
  vi.spyOn(document.documentElement, 'clientHeight', 'get').mockReturnValue(500)
})
afterEach(() => { cleanup(); vi.restoreAllMocks() })

describe('CaseProcessTimeline', () => {
  it('resolves assigned task names from the exact process and displays local user names', () => {
    const assigned = { ...approval(1), eventType: 'TASK_ASSIGNED', activityId: 'Activity_07sjp8s',
      processInstanceId: 'child-1', details: { activityName: 'Activity_07sjp8s', assignee: 'alice@example.test' } }
    const page: PageResponse<ExecutionTimelineEvent> = { items: [assigned], page: 0, size: 50,
      totalElements: 1, totalPages: 1, first: true, last: true }
    const { container } = render(<CaseProcessTimeline page={page} loading={false} onLoadMore={vi.fn()}
      steps={{ 'child-1': { Activity_07sjp8s: { name: 'Prepare settlement', type: 'userTask', completionAction: 'COMPLETE' } },
        'parent-1': { Activity_07sjp8s: { name: 'Wrong parent task', type: 'userTask' } } }} />)
    expect(screen.getByText('Task assigned: Prepare settlement')).toBeInTheDocument()
    expect(screen.getByText('Assigned to Alice Tan.')).toBeInTheDocument()
    expect(container).not.toHaveTextContent('Activity_07sjp8s')
    expect(container).not.toHaveTextContent('alice@example.test')
  })

  it('uses a readable fallback when an unnamed historical task has no diagram', () => {
    const assigned = { ...approval(1), eventType: 'TASK_ASSIGNED', activityId: 'Activity_07sjp8s', details: {} }
    const page: PageResponse<ExecutionTimelineEvent> = { items: [assigned], page: 0, size: 50,
      totalElements: 1, totalPages: 1, first: true, last: true }
    render(<CaseProcessTimeline page={page} loading={false} onLoadMore={vi.fn()} />)
    expect(screen.getByText('Task assigned: User task')).toBeInTheDocument()
  })

  it('shows only the three newest events until the user expands the timeline', () => {
    const page: PageResponse<ExecutionTimelineEvent> = {
      items: [approval(1), approval(2), approval(3), approval(4), approval(5)],
      page: 0, size: 50, totalElements: 5, totalPages: 1, first: true, last: true,
    }
    const { container } = render(<CaseProcessTimeline page={page} loading={false} onLoadMore={vi.fn()} />)

    expect(screen.getByText('Approver 1 approved')).toBeInTheDocument()
    expect(screen.getByText('Approver 2 approved')).toBeInTheDocument()
    expect(screen.getByText('Approver 3 approved')).toBeInTheDocument()
    expect(screen.queryByText('Approver 4 approved')).not.toBeInTheDocument()
    expect(screen.queryByText('Approver 5 approved')).not.toBeInTheDocument()
    const toggle = screen.getByRole('button', { name: 'Show more events' })
    expect(toggle).toHaveAttribute('aria-expanded', 'false')
    expect(screen.queryByRole('link', { name: 'Move to top' })).not.toBeInTheDocument()

    fireEvent.click(toggle)

    expect(screen.getByText('Approver 4 approved')).toBeInTheDocument()
    expect(screen.getByText('Approver 5 approved')).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Show more events' })).not.toBeInTheDocument()
    const start = container.querySelector<HTMLDivElement>('.case-process-timeline')!
    start.scrollIntoView = vi.fn()
    fireEvent.click(screen.getByRole('link', { name: 'Move to top' }))
    expect(start.scrollIntoView).toHaveBeenCalledWith({ block: 'start' })
    expect(document.activeElement).toBe(start)
    expect(screen.getAllByRole('article')).toHaveLength(5)
  })

  it('can expand and load earlier pages when fewer than three friendly events are loaded', async () => {
    const onLoadMore = vi.fn().mockResolvedValue({ items: [approval(3), approval(4), approval(5)], page: 1, last: true })
    const page: PageResponse<ExecutionTimelineEvent> = {
      items: [approval(1), approval(2)],
      page: 0, size: 2, totalElements: 5, totalPages: 3, first: true, last: false,
    }
    render(<CaseProcessTimeline page={page} loading={false} onLoadMore={onLoadMore} />)

    fireEvent.click(screen.getByRole('button', { name: 'Show more events' }))
    await waitFor(() => expect(screen.getByRole('link', { name: 'Move to top' })).toBeInTheDocument())
    expect(onLoadMore).toHaveBeenCalledWith(1)
  })

  it('can load earlier pages when the first page contains no business milestones', async () => {
    const onLoadMore = vi.fn().mockResolvedValue({ items: [approval(2)], page: 1, last: true })
    const page: PageResponse<ExecutionTimelineEvent> = {
      items: [{ ...approval(1), kind: 'ACTIVITY', eventType: 'ACTIVITY_STARTED', details: { activityType: 'startEvent' } }],
      page: 0, size: 1, totalElements: 2, totalPages: 2, first: true, last: false,
    }
    render(<CaseProcessTimeline page={page} loading={false} onLoadMore={onLoadMore} />)

    expect(screen.getByText('No process milestones in the loaded events. Earlier events are available.')).toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: 'Show more events' }))
    await waitFor(() => expect(screen.getByRole('link', { name: 'Move to top' })).toBeInTheDocument())
    expect(onLoadMore).toHaveBeenCalledWith(1)
  })

  it('reveals 3, 10, 20, 30 milestones and a final partial batch', () => {
    const items = Array.from({ length: 31 }, (_, index) => approval(index + 1))
    const onLoadMore = vi.fn()
    render(<CaseProcessTimeline page={{ items, page: 0, size: 50, totalElements: 31, totalPages: 1, first: true, last: true }} loading={false} onLoadMore={onLoadMore} />)
    expect(screen.getAllByRole('article')).toHaveLength(3)
    fireEvent.click(screen.getByRole('button', { name: 'Show more events' }))
    expect(screen.getAllByRole('article')).toHaveLength(10)
    fireEvent.click(screen.getByRole('button', { name: 'Show more events' }))
    expect(screen.getAllByRole('article')).toHaveLength(20)
    fireEvent.click(screen.getByRole('button', { name: 'Show more events' }))
    expect(screen.getAllByRole('article')).toHaveLength(30)
    fireEvent.click(screen.getByRole('button', { name: 'Show more events' }))
    expect(screen.getAllByRole('article')).toHaveLength(31)
    expect(screen.queryByRole('button', { name: 'Show more events' })).not.toBeInTheDocument()
    expect(screen.getByRole('link', { name: 'Move to top' })).toBeInTheDocument()
    expect(onLoadMore).not.toHaveBeenCalled()
  })

  it('skips engine-only pages to fill a batch and retries failed paging without advancing', async () => {
    const items = [approval(1), approval(2), approval(3)]
    const engine = { ...approval(99), kind: 'ACTIVITY' as const, eventType: 'ACTIVITY_COMPLETED', details: { activityType: 'sequenceFlow' } }
    const initial = { items, page: 0, size: 50, totalElements: 20, totalPages: 3, first: true, last: false }
    const hidden = { ...initial, items: [engine], page: 1, first: false }
    const older = { ...initial, items: Array.from({ length: 12 }, (_, index) => approval(index + 4)), page: 2, first: false, last: true }
    const onLoadMore = vi.fn().mockResolvedValueOnce(undefined).mockResolvedValueOnce(hidden).mockResolvedValueOnce(older)
    const { rerender } = render(<CaseProcessTimeline page={initial} loading={false} onLoadMore={onLoadMore} />)
    fireEvent.click(screen.getByRole('button', { name: 'Show more events' }))
    await waitFor(() => expect(screen.getByRole('button', { name: 'Show more events' })).toBeEnabled())
    expect(screen.getAllByRole('article')).toHaveLength(3)
    expect(screen.queryByRole('link', { name: 'Move to top' })).not.toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: 'Show more events' }))
    await waitFor(() => expect(onLoadMore).toHaveBeenCalledTimes(3))
    expect(onLoadMore.mock.calls.map(call => call[0])).toEqual([1, 1, 2])
    rerender(<CaseProcessTimeline page={{ ...older, items: [...items, engine, ...older.items] }} loading={false} onLoadMore={onLoadMore} />)
    await waitFor(() => expect(screen.getAllByRole('article')).toHaveLength(10))
    fireEvent.click(screen.getByRole('button', { name: 'Show more events' }))
    expect(screen.getAllByRole('article')).toHaveLength(15)
  })
})
