const taskPermissionCodes = new Set([
  'TASK_NOT_ASSIGNEE', 'TASK_NOT_CANDIDATE', 'TASK_SELF_APPROVAL_FORBIDDEN',
  'TASK_CLAIM_FOR_OTHER_FORBIDDEN', 'TASK_REASSIGN_FORBIDDEN',
  'CASE_HANDLED_EXTERNALLY',
])

export function taskActionDenied(reason: unknown): reason is Error & { status: number; code: string } {
  return reason instanceof Error && 'status' in reason && reason.status === 403
    && 'code' in reason && typeof reason.code === 'string' && taskPermissionCodes.has(reason.code)
}
