import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import type { ExecutionTimelineEvent, PageResponse } from '../api/types'
import { ExecutionTimeline } from './ExecutionTimeline'
import { readTimelineSteps, timelinePresentation } from './timelinePresentation'

const xml = '<definitions xmlns="http://www.omg.org/spec/BPMN/20100524/MODEL"><process id="approval"><userTask id="Activity_generated" name="Finance review" /></process></definitions>'
function event(overrides: Partial<ExecutionTimelineEvent> = {}): ExecutionTimelineEvent {
  return { id: 'audit-1', kind: 'AUDIT', eventType: 'TASK_REJECTED', processInstanceId: 'child-1',
    workflowKey: 'approvalFlow', workflowVersion: 3, activityId: 'Activity_generated',
    taskId: 'task-uuid', traceId: 'trace-uuid', actor: 'Alice', outcome: 'REJECTED',
    occurredAt: '2026-09-28T09:00:00Z', summary: 'User task rejected', details: {}, ...overrides }
}
function page(items: ExecutionTimelineEvent[], last = true): PageResponse<ExecutionTimelineEvent> {
  return { items, page: 0, size: 50, totalElements: items.length, totalPages: 1, first: true, last }
}
beforeEach(() => {
  vi.spyOn(HTMLElement.prototype, 'scrollHeight', 'get').mockReturnValue(2000)
  vi.spyOn(document.documentElement, 'clientHeight', 'get').mockReturnValue(500)
})
afterEach(() => { cleanup(); vi.restoreAllMocks() })

describe('readable execution timeline', () => {
  it('uses the executing child step name, explains rejection and collapses IDs', () => {
    const steps = { 'child-1': readTimelineSteps(xml), 'parent-1': readTimelineSteps(xml.replace('Finance review', 'Manager review')) }
    const { container } = render(<ExecutionTimeline page={page([event()])} steps={steps} loading={false} onLoadMore={vi.fn()} />)
    expect(screen.getByText('Rejected: Finance review')).toBeInTheDocument()
    expect(screen.getByText('Alice recorded a rejection for this step.')).toBeInTheDocument()
    expect(screen.getByText('Approval flow · Version 3')).toBeInTheDocument()
    const technical = container.querySelector('details')!
    expect(technical.open).toBe(false)
    expect(screen.getByText('task-uuid').closest('details')).toBe(technical)
    expect(screen.getByText('Activity_generated').closest('details')).toBe(technical)
    fireEvent.click(screen.getByText('Technical details'))
    expect(technical.open).toBe(true)
  })
  it('shows the assigned approver separately from the account recording the action', () => {
    render(<ExecutionTimeline page={page([event({ actor: 'local-designer', details: { assignee: 'Alice' } })])} loading={false} onLoadMore={vi.fn()} />)
    expect(screen.getByText('local-designer recorded a rejection for this step.')).toBeInTheDocument()
    expect(screen.getByText('Alice')).toBeInTheDocument()
    expect(timelinePresentation(event({ eventType: 'TASK_CLAIMED', actor: 'local-designer', details: { assignee: 'Alice' } }), {}).description).toBe('This task was assigned to Alice for a decision.')
  })
  it('uses a plain step label if historic names are unavailable', () => {
    expect(timelinePresentation(event(), {}).title).toBe('Rejected: Approval step')
  })
  it('explains unnamed routing without generated IDs', () => {
    const result = timelinePresentation(event({ kind: 'ACTIVITY', eventType: 'ACTIVITY_COMPLETED',
      activityId: 'Flow_random', summary: 'Flow_random completed', details: { activityType: 'sequenceFlow' } }), {})
    expect(result.title).toBe('Workflow path followed')
    expect(result.description).toContain('connection between workflow steps')
  })
  it('keeps completion separate from approval and queueing separate from delivery', () => {
    expect(timelinePresentation(event({ eventType: 'PROCESS_COMPLETED' }), {}).description).toContain('Individual decisions')
    expect(timelinePresentation(event({ kind: 'ACTIVITY', eventType: 'ACTIVITY_COMPLETED', details: { activityType: 'userTask' } }), {}).description).toContain('recorded decision')
    expect(timelinePresentation(event({ eventType: 'REMINDER_TRIGGERED' }), {}).description).toContain('does not confirm email delivery')
  })
  it('shows 3, then 10, then 20 events and preserves them when moving to top', () => {
    const items = Array.from({ length: 23 }, (_, index) => event({ id: `event-${index}` }))
    const onLoadMore = vi.fn()
    const { container } = render(<ExecutionTimeline page={page(items)} loading={false} onLoadMore={onLoadMore} />)
    expect(screen.getAllByRole('article')).toHaveLength(3)
    expect(screen.queryByRole('link', { name: 'Move to top' })).not.toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: 'Show more events' }))
    expect(screen.getAllByRole('article')).toHaveLength(10)
    expect(screen.getByRole('link', { name: 'Move to top' })).toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: 'Show more events' }))
    expect(screen.getAllByRole('article')).toHaveLength(20)
    fireEvent.click(screen.getByRole('button', { name: 'Show more events' }))
    expect(screen.getAllByRole('article')).toHaveLength(23)
    expect(screen.queryByRole('button', { name: 'Show more events' })).not.toBeInTheDocument()
    const start = container.querySelector<HTMLDivElement>('.execution-history-list')!
    start.scrollIntoView = vi.fn()
    fireEvent.click(screen.getByRole('link', { name: 'Move to top' }))
    expect(start.scrollIntoView).toHaveBeenCalledWith({ block: 'start' })
    expect(document.activeElement).toBe(start)
    expect(screen.getAllByRole('article')).toHaveLength(23)
    expect(onLoadMore).not.toHaveBeenCalled()
  })
  it('fetches only at a page boundary and retries failures without skipping events', async () => {
    const items = Array.from({ length: 25 }, (_, index) => event({ id: `event-${index}` }))
    const onLoadMore = vi.fn().mockResolvedValueOnce(false).mockResolvedValueOnce(true)
    const { rerender } = render(<ExecutionTimeline page={page(items, false)} loading={false} onLoadMore={onLoadMore} />)
    fireEvent.click(screen.getByRole('button', { name: 'Show more events' }))
    fireEvent.click(screen.getByRole('button', { name: 'Show more events' }))
    expect(screen.getAllByRole('article')).toHaveLength(20)
    expect(onLoadMore).not.toHaveBeenCalled()
    fireEvent.click(screen.getByRole('button', { name: 'Show more events' }))
    await waitFor(() => expect(screen.getByRole('button', { name: 'Show more events' })).toBeEnabled())
    expect(screen.getAllByRole('article')).toHaveLength(20)
    fireEvent.click(screen.getByRole('button', { name: 'Show more events' }))
    await waitFor(() => expect(onLoadMore).toHaveBeenCalledTimes(2))
    rerender(<ExecutionTimeline page={page([...items, ...Array.from({ length: 13 }, (_, index) => event({ id: `older-${index}` }))])} loading={false} onLoadMore={onLoadMore} />)
    await waitFor(() => expect(screen.getAllByRole('article')).toHaveLength(30))
    fireEvent.click(screen.getByRole('button', { name: 'Show more events' }))
    expect(screen.getAllByRole('article')).toHaveLength(38)
  })
  it('keeps the move link hidden after failed initial expansion and prevents overlapping loads', async () => {
    let complete!: (success: boolean) => void
    const onLoadMore = vi.fn(() => new Promise<boolean>(resolve => { complete = resolve }))
    render(<ExecutionTimeline page={page([event()], false)} loading={false} onLoadMore={onLoadMore} />)
    fireEvent.click(screen.getByRole('button', { name: 'Show more events' }))
    fireEvent.click(screen.getByRole('button', { name: 'Loading…' }))
    expect(onLoadMore).toHaveBeenCalledOnce()
    complete(false)
    await waitFor(() => expect(screen.getByRole('button', { name: 'Show more events' })).toBeEnabled())
    expect(screen.queryByRole('link', { name: 'Move to top' })).not.toBeInTheDocument()
  })
  it('does not show an expansion control when there are at most three events and no older page', () => {
    render(<ExecutionTimeline page={page([event()])} loading={false} onLoadMore={vi.fn()} />)
    expect(screen.queryByRole('button', { name: 'Show more events' })).not.toBeInTheDocument()
    expect(screen.queryByRole('link', { name: 'Move to top' })).not.toBeInTheDocument()
  })
})
