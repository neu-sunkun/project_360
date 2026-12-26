import { afterEach, expect, it } from 'vitest'
import { configureWorkflowPlatformRuntime } from '../../frontend/flowable-shared-components/src/platform/runtime'
import type { BusinessCase } from '../../frontend/flowable-shared-components/src/api/types'
import { casePageTasks } from './casePageTasks'

afterEach(() => configureWorkflowPlatformRuntime({}))
const items = Array.from({ length: 25 }, (_, index) => ({ id: index + 1,
  workflow: { workflowInstanceId: 'process-' + index, status: 'RUNNING' } })) as BusinessCase[]
const json = (value: unknown, status = 200) => new Response(JSON.stringify(value), { status, headers: { 'content-type': 'application/json' } })

it('loads 25 process trees in one HTTP request and maps child tasks to the requested case', async () => {
  const urls: string[] = []
  configureWorkflowPlatformRuntime({ fetcher: async url => {
    urls.push(String(url))
    return json(items.map((item, index) => ({ processInstanceId: item.workflow.workflowInstanceId, available: true,
      tasks: [{ id: 'task-' + index, processInstanceId: 'child-' + index, canApprove: index === 0 }] })))
  } })
  const result = await casePageTasks(items, new AbortController().signal)
  expect(urls).toHaveLength(1)
  expect(urls[0]).toContain('/tasks/case-page?processInstanceIds=')
  expect(result.tasks[1][0]).toMatchObject({ id: 'task-0', processInstanceId: 'child-0', canApprove: true })
  expect(result.failed.size).toBe(0)
})

it('keeps unavailable and omitted processes stale without disabling unrelated fresh rows', async () => {
  configureWorkflowPlatformRuntime({ fetcher: async () => json([
    { processInstanceId: 'process-0', available: true, tasks: [{ id: 'fresh', canApprove: true }] },
    { processInstanceId: 'process-1', available: false, tasks: [{ id: 'must-not-expose', canApprove: true }] },
  ]) })
  const result = await casePageTasks(items.slice(0, 3), new AbortController().signal)
  expect(result.tasks[1][0].id).toBe('fresh')
  expect(result.tasks[2]).toEqual([])
  expect([...result.failed]).toEqual([2, 3])
})

it.each([401, 403, 503])('does not fan out into legacy requests after HTTP %s', async status => {
  let calls = 0
  configureWorkflowPlatformRuntime({ fetcher: async () => { calls++; return json({ message: 'Unavailable' }, status) } })
  await expect(casePageTasks(items, new AbortController().signal)).rejects.toMatchObject({ status })
  expect(calls).toBe(1)
})

it('supports an older server only when its batch endpoint is absent', async () => {
  const urls: string[] = []
  configureWorkflowPlatformRuntime({ fetcher: async url => {
    const path = String(url); urls.push(path)
    if (path.includes('/case-page')) return json({}, 404)
    if (path.includes('/diagram')) return json({ childProcesses: [{ processInstanceId: 'child' }] })
    return json([{ id: 'legacy-task' }])
  } })
  const result = await casePageTasks(items.slice(0, 1), new AbortController().signal)
  expect(urls).toHaveLength(4)
  expect(result.failed.size).toBe(0)
  expect(result.tasks[1]).toHaveLength(2)
})
