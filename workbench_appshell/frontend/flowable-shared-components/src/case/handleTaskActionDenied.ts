import { taskActionDenied } from './taskActionDenied'

export async function handleTaskActionDenied(
  reason: unknown,
  report: (message: string) => void,
  refresh: () => Promise<unknown> | void,
): Promise<boolean> {
  if (!taskActionDenied(reason)) return false
  report(reason.message)
  try { await refresh() }
  catch { report(`${reason.message} Task information could not be refreshed. Please refresh before trying again.`) }
  return true
}
