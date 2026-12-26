import type { BusinessCase } from '../../frontend/flowable-shared-components/src/api/types'

export const CASE_SUPPORT = 'Please contact support with the case number.'
export const CASE_ACTION_ERROR = `We couldn't confirm this action. Please refresh the case status before taking further action. If the issue continues, contact support with the case number.`
export const CASE_USERS_ERROR = "We couldn't load the list of users. Please contact support if the issue continues."
export const CASE_ASSIGNEE_ERROR = `We couldn't confirm the assignee change. Please refresh the case status. If the issue continues, contact support with the case number.`

// Use case state, never diagnostic text, to explain the business impact.
export function caseWorkflowMessage(item: BusinessCase): string | undefined {
  if (item.workflow.status === 'PENDING_START') {
    return `Your case has been saved, but the workflow has not started. ${CASE_SUPPORT}`
  }
  if (item.workflow.status === 'FAILED') {
    return item.workflow.workflowInstanceId
      ? `An error occurred while processing this case. ${CASE_SUPPORT}`
      : `Your case has been saved, but the workflow could not start. ${CASE_SUPPORT}`
  }
  if (item.workflow.lastError) return `This case needs attention. ${CASE_SUPPORT}`
  return undefined
}

export function caseRequestMessage(reason: unknown, fallback: string): string {
  const status = reason && typeof reason === 'object' && 'status' in reason ? reason.status : undefined
  if (status === 400 && reason && typeof reason === 'object' && 'code' in reason && reason.code === 'UNDEFINED_CASE_FIELD')
    return 'Some case data fields are not allowed. Use only the case data fields defined for this request type.'
  if (status === 401) return 'Your session has expired. Please sign in again to continue.'
  if (status === 403) return "You don't have permission to perform this action. Please contact support if you need access."
  if (status === 404) return 'The requested information is no longer available. Please refresh the case list.'
  if (status === 409) return 'This case has changed. Please refresh its status before taking further action.'
  return fallback
}

export function caseReadDenied(reason: unknown): boolean {
  const status = reason && typeof reason === 'object' && 'status' in reason ? reason.status : undefined
  return status === 401 || status === 403 || status === 404
}
