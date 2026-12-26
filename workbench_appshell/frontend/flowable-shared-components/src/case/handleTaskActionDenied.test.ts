import { describe, expect, it, vi } from 'vitest'
import { handleTaskActionDenied } from './handleTaskActionDenied'

const refusal = Object.assign(new Error('Only the assignee can complete this task.'), { status: 403, code: 'TASK_NOT_ASSIGNEE' })

describe('task denial recovery', () => {
  it('reports the denial before refreshing', async () => {
    const calls: string[] = []
    expect(await handleTaskActionDenied(refusal, message => { calls.push(message) }, async () => { calls.push('refresh') })).toBe(true)
    expect(calls).toEqual([refusal.message, 'refresh'])
  })
  it('handles a failed refresh with safe guidance without exposing its error', async () => {
    const report = vi.fn()
    expect(await handleTaskActionDenied(refusal, report, async () => { throw new Error('Private refresh diagnostics') })).toBe(true)
    expect(report).toHaveBeenNthCalledWith(1, refusal.message)
    expect(report.mock.lastCall?.[0]).toMatch(/refresh/i)
    expect(report.mock.lastCall?.[0]).not.toContain('Private refresh diagnostics')
  })
  it.each([new Error('Other failure'), Object.assign(new Error('Denied'), { status: 403, code: 'OTHER_FORBIDDEN' }), Object.assign(new Error('Bad input'), { status: 400, code: 'TASK_NOT_ASSIGNEE' })])('leaves other errors to existing handling: %j', async (reason) => {
    const report = vi.fn(), refresh = vi.fn()
    expect(await handleTaskActionDenied(reason, report, refresh)).toBe(false)
    expect(report).not.toHaveBeenCalled()
    expect(refresh).not.toHaveBeenCalled()
  })
})
