import { cleanup, fireEvent, render, screen } from '@testing-library/react'
import { afterEach, describe, expect, it } from 'vitest'
import type { ExecutionTimelineEvent, WorkflowTask } from '../api/types'
import type { ApprovalPlan } from '../case/workflowView'
import { CaseApprovalProgress } from './CaseApprovalProgress'

const plan: ApprovalPlan = {
  routeDependent: false,
  steps: [
    { workflowKey: 'approvals', workflowVersion: 1, activityId: 'approval-1', name: 'Approval 1' },
    { workflowKey: 'approvals', workflowVersion: 1, activityId: 'approval-2', name: 'Approval 2' },
    { workflowKey: 'approvals', workflowVersion: 1, activityId: 'approval-3', name: 'Approval 3' },
  ],
}

const activeTask: WorkflowTask = {
  id: 'task-2', name: 'Approval 2', taskDefinitionKey: 'approval-2', processInstanceId: 'process-1',
  processDefinitionId: 'definition-1', assignee: 'approver.two', candidateGroups: [],
  createdAt: '2026-09-28T01:00:00Z', priority: 50,
}

function decision(eventType: 'TASK_APPROVED' | 'TASK_REJECTED', taskId: string): ExecutionTimelineEvent {
  return {
    id: `${eventType}-${taskId}`, kind: 'AUDIT', eventType, processInstanceId: 'process-1',
    workflowKey: 'approvals', workflowVersion: 1, activityId: taskId.replace('task-', 'approval-'), taskId,
    actor: 'approver.one', occurredAt: '2026-09-28T00:00:00Z', summary: eventType, details: {},
  }
}

afterEach(cleanup)

describe('CaseApprovalProgress', () => {
  it('shows two required approvals for the selected route and one pending after the first decision', () => {
    render(<CaseApprovalProgress plan={{ ...plan, steps: plan.steps.slice(0, 2), routeDependent: true, routeResolved: true }}
      tasks={[activeTask]} events={[decision('TASK_APPROVED', 'task-1')]} caseStatus="PENDING_APPROVAL" />)
    expect(screen.getByText('Required approvals').previousSibling).toHaveTextContent('2')
    expect(screen.getByText('Approved').previousSibling).toHaveTextContent('1')
    expect(screen.getByText('Pending').previousSibling).toHaveTextContent('1')
    fireEvent.click(screen.getByRole('button', { name: 'Show approval details' }))
    expect(screen.getByText(/Approvals on other routes are excluded/)).toBeInTheDocument()
  })

  it('does not display the sum of alternative routes before routing is known', () => {
    render(<CaseApprovalProgress plan={{ ...plan, routeDependent: true, routeResolved: false }}
      tasks={[activeTask]} events={[decision('TASK_APPROVED', 'task-1')]} caseStatus="PENDING_APPROVAL" />)
    expect(screen.getByText('Required approvals').previousSibling).toHaveTextContent('Route pending')
    expect(screen.getByText('Pending').previousSibling).toHaveTextContent('Route pending')
    expect(screen.getByText('Approved').previousSibling).toHaveTextContent('1')
  })

  it('keeps pending zero after rejection when a route total is unavailable', () => {
    render(<CaseApprovalProgress plan={{ ...plan, routeDependent: true, routeResolved: false }}
      tasks={[]} events={[decision('TASK_REJECTED', 'task-1')]} caseStatus="REJECTED" />)
    expect(screen.getByText('Required approvals').previousSibling).toHaveTextContent('Unavailable')
    expect(screen.getByText('Pending').previousSibling).toHaveTextContent('0')
  })

  it('counts every required decision still remaining, not only the active task', () => {
    render(<CaseApprovalProgress plan={plan} tasks={[activeTask]} events={[decision('TASK_APPROVED', 'task-1')]}
      caseStatus="PENDING_APPROVAL" />)

    expect(screen.getByText('Required approvals').previousSibling).toHaveTextContent('3')
    expect(screen.getByText('Approved').previousSibling).toHaveTextContent('1')
    expect(screen.getByText('Pending').previousSibling).toHaveTextContent('2')
    expect(screen.queryByText('approver.two')).not.toBeInTheDocument()
    const toggle = screen.getByRole('button', { name: 'Show approval details' })
    expect(toggle).toHaveAttribute('aria-expanded', 'false')

    fireEvent.click(toggle)

    expect(screen.getByText('approver.two')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Hide approval details' })).toHaveAttribute('aria-expanded', 'true')
  })

  it('shows no pending approvals after any approver rejects the case', () => {
    render(<CaseApprovalProgress plan={plan} tasks={[activeTask]} events={[
      decision('TASK_APPROVED', 'task-1'), decision('TASK_REJECTED', 'task-2'),
    ]} caseStatus="REJECTED" />)

    expect(screen.getByText('Pending').previousSibling).toHaveTextContent('0')
    expect(screen.queryByText('Rejected')).not.toBeInTheDocument()
    expect(screen.queryByText('No further approvals are pending because an approver rejected the case.')).not.toBeInTheDocument()

    fireEvent.click(screen.getByRole('button', { name: 'Show approval details' }))

    expect(screen.getByText('No further approvals are pending because an approver rejected the case.')).toBeInTheDocument()
    expect(screen.queryByText('approver.two')).not.toBeInTheDocument()
  })

  it('uses rejected case status when an older execution has no rejection audit event', () => {
    render(<CaseApprovalProgress plan={plan} tasks={[]} events={[decision('TASK_APPROVED', 'task-1')]}
      caseStatus="REJECTED" />)

    expect(screen.getByText('Pending').previousSibling).toHaveTextContent('0')
  })
})
