import { api } from '../../frontend/flowable-shared-components/src/api/client'
import type { BusinessCase, WorkflowTask } from '../../frontend/flowable-shared-components/src/api/types'

export async function casePageTasks(items: BusinessCase[], signal: AbortSignal) {
  const tasks: Record<number, WorkflowTask[]> = Object.fromEntries(items.map(item => [item.id, []]))
  const failed = new Set<number>()
  const active = items.filter(item => item.workflow.workflowInstanceId && item.workflow.status !== 'COMPLETED')
  if (!active.length) return { tasks, failed }
  const ids = [...new Set(active.map(item => item.workflow.workflowInstanceId!))]
  try {
    const result = await api.listCasePageTasks(ids, signal)
    const byProcess = new Map(result.map(summary => [summary.processInstanceId, summary]))
    for (const item of active) {
      const summary = byProcess.get(item.workflow.workflowInstanceId!)
      if (summary?.available) tasks[item.id] = summary.tasks
      else failed.add(item.id)
    }
  } catch (reason) {
    if (signal.aborted) throw reason
    const status = reason && typeof reason === 'object' && 'status' in reason ? reason.status : undefined
    // Rolling-release compatibility only: never fan out after authorization or transient server failures.
    if (status !== 404 && status !== 405 && status !== 501) throw reason
    for (let offset = 0; offset < active.length; offset += 5) {
      signal.throwIfAborted()
      await Promise.all(active.slice(offset, offset + 5).map(async item => {
        try { tasks[item.id] = await api.listProcessTreeTasks(item.workflow.workflowInstanceId!) }
        catch (error) {
          const denied = error && typeof error === 'object' && 'status' in error && (error.status === 401 || error.status === 403)
          if (denied) throw error
          failed.add(item.id)
        }
      }))
    }
  }
  return { tasks, failed }
}
