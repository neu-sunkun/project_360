import type {
  DeadLetterJob,
  DirectoryUser,
  DirectoryPage,
  DecisionDefinition,
  DecisionDetail,
  DefinitionAuditEvent,
  DecisionValidationResult,
  DecisionVersion,
  ExecutionIncident,
  ExecutionIncidentDetail,
  ExecutionFilters,
  ExecutionSummary,
  ExecutionTimelineEvent,
  ProcessInstance,
  PublishedDecisionVersion,
  ReusableVersion,
  RuntimeDiagram,
  WorkflowTask,
  WorkflowTaskRole,
  ValidationResult,
  WorkflowDefinition,
  WorkflowDetail,
  WorkflowType,
  WorkflowVersion,
  DependencyReview,
  BusinessCase,
  ConfigurationAuditEvent,
  PageResponse,
  RequestType,
  WorkflowCatalogItem,
  BusinessCalendar,
  BusinessCalendarSummary,
  CalendarAuditEvent,
  CalendarImportPreview,
  CalendarVersion,
  BusinessDateCalculation,
  Weekday,
  CalendarExceptionType,
  NotificationTemplateSummary,
  NotificationTemplateVersion,
} from './types'
import { workflowPlatformRuntime } from '../platform/runtime'
import type { AuthoringKind, AuthoringAccess, PersonalSnapshot, AuthoringPage, DraftCandidate, DraftRevision, XmlExport, PersonalSummary } from './authoringTypes'

const authoringPath = (kind: AuthoringKind, id: string) => `/authoring/${kind}/${encodeURIComponent(id)}`
interface AwaitingPublicationItem {
  definitionId: string
  definitionName: string
  type: WorkflowType | 'DECISION'
  count: number
  latestSubmittedAt: string
}

// Reuse request() and the host fetcher: every call passes through Workbench Gateway.
export const authoringApi = {
  access: async (kind: AuthoringKind, signal?: AbortSignal) => {
    const access = await request<AuthoringAccess>(`/authoring/access?kind=${kind}`, { signal })
    if (kind === 'DECISION' && access.kind !== 'DECISION') throw new Error('Decision authoring permissions are unavailable. Contact your administrator.')
    return access
  },
  owned: (kind: AuthoringKind, page = 0, activeOnly = false, signal?: AbortSignal, definition?: string) => request<AuthoringPage<PersonalSummary>>(`/authoring/${kind}/owned?page=${page}&size=100&activeOnly=${activeOnly}${definition ? `&definition=${encodeURIComponent(definition)}` : ''}`, { signal }),
  mine: (kind: AuthoringKind, id: string, signal?: AbortSignal) => request<PersonalSnapshot>(`${authoringPath(kind, id)}/mine`, { signal }),
  open: (kind: AuthoringKind, id: string) => request<PersonalSnapshot>(`${authoringPath(kind, id)}/mine/open`, { method: 'POST' }),
  save: (kind: AuthoringKind, id: string, content: string, revision: number) => request<PersonalSnapshot>(`${authoringPath(kind, id)}/mine`, { method: 'PUT', body: JSON.stringify({ content, revision }) }),
  review: (kind: AuthoringKind, id: string, content: string, revision: number, reviewRevision: number, applyUpdates: boolean) => request<PersonalSnapshot>(`${authoringPath(kind, id)}/mine/review`, { method: 'POST', body: JSON.stringify({ content, revision, reviewRevision, applyUpdates }) }),
  validate: (kind: AuthoringKind, id: string) => request<{ valid: boolean; issues: string[] }>(`${authoringPath(kind, id)}/mine/validate`, { method: 'POST' }),
  action: (kind: AuthoringKind, id: string, action: 'submit' | 'withdraw' | 'discard', revision: number, note: string) => request<PersonalSnapshot>(`${authoringPath(kind, id)}/mine/${action}`, { method: 'POST', body: JSON.stringify({ revision, note }) }),
  restartLatest: (kind: AuthoringKind, id: string, revision: number, publishedVersion: number) => request<PersonalSnapshot>(`${authoringPath(kind, id)}/mine/restart-latest`, { method: 'POST', body: JSON.stringify({ revision, publishedVersion }) }),
  testDraft: (definition: string, draft: string, revision: number, contentSha256: string, businessKey: string | undefined, variables: Record<string, unknown>) => request<{ processInstanceId: string }>(`${authoringPath('WORKFLOW', definition)}/drafts/${encodeURIComponent(draft)}/revisions/${revision}/test-runs`, { method: 'POST', body: JSON.stringify({ contentSha256, businessKey, variables }) }),
  candidates: (kind: AuthoringKind, id: string, page: number, signal?: AbortSignal) => request<AuthoringPage<DraftCandidate>>(`${authoringPath(kind, id)}/drafts?page=${page}&size=25`, { signal }),
  awaitingPublication: async (kind: AuthoringKind, signal?: AbortSignal) => {
    const result = await request<{ items: AwaitingPublicationItem[] }>(`/authoring/${kind}/awaiting-publication`, { signal })
    if (!Array.isArray(result?.items)) throw new Error('Invalid awaiting publication response')
    return result
  },
  preview: (kind: AuthoringKind, id: string, draftId: string, revision: number, signal?: AbortSignal) => request<PersonalSnapshot>(`${authoringPath(kind, id)}/drafts/${encodeURIComponent(draftId)}/revisions/${revision}/preview`, { method: 'POST', signal }),
  history: (kind: AuthoringKind, id: string, draftId: string, page: number, signal?: AbortSignal) => request<AuthoringPage<DraftRevision>>(`${authoringPath(kind, id)}/drafts/${encodeURIComponent(draftId)}/history?page=${page}&size=25`, { signal }),
  publish: (kind: AuthoringKind, id: string, snapshot: PersonalSnapshot, note: string) => request<{ version: number }>(`${authoringPath(kind, id)}/drafts/${encodeURIComponent(snapshot.draft!.id)}/publish`, { method: 'POST', body: JSON.stringify({ revision: snapshot.draft!.revision, contentSha256: snapshot.contentSha256, baseVersion: snapshot.draft!.baseVersion, note }) }),
  exportDraft: (kind: AuthoringKind, id: string, draftId: string, revision: number) => request<XmlExport>(`${authoringPath(kind, id)}/drafts/${encodeURIComponent(draftId)}/revisions/${revision}/export`, { method: 'POST' }),
  exportPublished: (kind: AuthoringKind, id: string, version: number) => request<XmlExport>(`${authoringPath(kind, id)}/published/${version}/export`, { method: 'POST' }),
}

export class ApiClientError extends Error {
  constructor(
    message: string,
    public readonly code: string,
    public readonly status: number,
  ) {
    super(message)
  }
}

async function request<T>(path: string, init?: RequestInit): Promise<T> {
  const runtime = workflowPlatformRuntime()
  const response = await runtime.fetcher(`${runtime.workflowApiBasePath}${path}`, {
    ...init,
    ...((!init?.method || init.method === 'GET') && !init?.signal ? { signal: AbortSignal.timeout(20_000) } : {}),
    headers: {
      'Content-Type': 'application/json',
      ...init?.headers,
    },
  })
  if (!response.ok) {
    const error = await response.json().catch(() => ({ message: response.statusText, code: 'HTTP_ERROR' }))
    throw new ApiClientError(error.message, error.code, response.status)
  }
  if (response.status === 204) return undefined as T
  return response.json() as Promise<T>
}

async function caseRequest<T>(path: string, init?: RequestInit): Promise<T> {
  const runtime = workflowPlatformRuntime()
  const response = await runtime.fetcher(`${runtime.caseApiBasePath}${path}`, {
    ...init,
    ...((!init?.method || init.method === 'GET' || path.endsWith('/workflow/sync')) && !init?.signal ? { signal: AbortSignal.timeout(20_000) } : {}),
    headers: { 'Content-Type': 'application/json', ...init?.headers },
  })
  if (!response.ok) {
    const error = await response.json().catch(() => ({ message: response.statusText, code: 'HTTP_ERROR' }))
    throw new ApiClientError(error.message, error.code, response.status)
  }
  if (response.status === 204) return undefined as T
  const data = await response.json()
  const revision = response.headers.get('x-case-revision')
  if (revision && data && typeof data === 'object' && !Array.isArray(data)) data.liveRevision = revision
  return data as T
}

async function caseUpload<T>(path: string, body: FormData): Promise<T> {
  const runtime = workflowPlatformRuntime()
  const response = await runtime.fetcher(`${runtime.caseApiBasePath}${path}`, {
    method: 'POST', body,
  })
  if (!response.ok) {
    const error = await response.json().catch(() => ({ message: response.statusText, code: 'HTTP_ERROR' }))
    throw new ApiClientError(error.message, error.code, response.status)
  }
  return response.json() as Promise<T>
}

async function listProcessTreeTasks(processInstanceId: string) {
  const diagram = await request<RuntimeDiagram>(`/process-instances/${processInstanceId}/diagram`)
  const processIds = [processInstanceId, ...diagram.childProcesses.map((child) => child.processInstanceId)]
  const taskLists = await Promise.all(processIds.map((id) =>
    request<WorkflowTask[]>(`/tasks?processInstanceId=${encodeURIComponent(id)}`)))
  return taskLists.flat()
}

export const api = {
  listDirectoryUsers(search = '', page = 0, size = 25, cursor?: string) {
    return request<DirectoryPage>(`/directory/users?search=${encodeURIComponent(search)}&page=${page}&size=${size}${cursor ? `&cursor=${encodeURIComponent(cursor)}` : ''}`)
  },
  getDirectoryUser(id: string) {
    return request<DirectoryUser>(`/directory/users/${encodeURIComponent(id)}`)
  },
  listNotificationTemplates() {
    return request<NotificationTemplateSummary[]>('/notification-templates')
  },
  listNotificationTemplateVersions() {
    return request<NotificationTemplateVersion[]>('/notification-templates/versions')
  },
  listWorkflows(type?: WorkflowType, signal?: AbortSignal) {
    const query = type ? `?type=${type}` : ''
    return request<WorkflowDefinition[]>(`/workflow-definitions${query}`, signal ? { signal: AbortSignal.any([signal, AbortSignal.timeout(20_000)]) } : undefined)
  },
  async approvalGroups(signal?: AbortSignal, search = '', page = 0) {
    const suffix = search || page ? `?search=${encodeURIComponent(search)}&page=${page}&size=50` : ''
    const groups = await request<Array<import('./types').ApprovalGroup & { memberCount?: number }>>('/approval-groups' + suffix, { signal })
    return groups.map(group => ({ ...group, id: /^(local-|rbac-)/.test(group.id) ? group.id : 'rbac-' + group.id, members: group.members ?? [] }))
  },
  approvalGroupSummary(id: string, signal?: AbortSignal) {
    return request<import('./types').ApprovalGroupSummary>('/approval-groups/' + encodeURIComponent(id), { signal })
  },
  workflowTaskRoles(signal?: AbortSignal) {
    return request<WorkflowTaskRole[]>('/workflow-task-roles', {
      signal: signal ? AbortSignal.any([signal, AbortSignal.timeout(20_000)]) : undefined,
    })
  },
  groupVotingStages(id: string, signal?: AbortSignal) {
    return request<import('./types').GroupVotingStage[]>(`/process-instances/${encodeURIComponent(id)}/group-voting`, { signal })
  },
  getWorkflow(id: string) {
    return request<WorkflowDetail>(`/workflow-definitions/${id}`)
  },
  createWorkflow(body: { name: string; key?: string; workflowType: WorkflowType; description?: string }) {
    return request<WorkflowDetail>('/workflow-definitions', { method: 'POST', body: JSON.stringify(body) })
  },
  copyWorkflow(id: string, body: { name: string }) {
    return request<WorkflowDetail>(`/workflow-definitions/${id}/copies`, {
      method: 'POST', body: JSON.stringify(body),
    })
  },
  createDraft(id: string) {
    return request<WorkflowVersion>(`/workflow-definitions/${id}/drafts`, { method: 'POST' })
  },
  deleteWorkflow(id: string) {
    return request<void>(`/workflow-definitions/${id}`, { method: 'DELETE' })
  },
  saveDraft(id: string, bpmnXml: string, lockVersion: number) {
    return request<WorkflowVersion>(`/workflow-definitions/${id}/draft`, {
      method: 'PUT',
      body: JSON.stringify({ bpmnXml, lockVersion }),
    })
  },
  validate(id: string) {
    return request<ValidationResult>(`/workflow-definitions/${id}/validate`, { method: 'POST' })
  },
  publish(id: string, lockVersion?: number, reviewRevision = 0) {
    return request<WorkflowVersion>(`/workflow-definitions/${id}/publish`, { method: 'POST',
      ...(lockVersion === undefined ? {} : { body: JSON.stringify({ lockVersion, reviewRevision }) }),
    })
  },
  openWorkflowDraft: (id: string) => request<DependencyReview>(`/workflow-definitions/${id}/draft/open`, { method: 'POST' }),
  dependencyReview: (id: string, signal?: AbortSignal) => request<DependencyReview>(`/workflow-definitions/${id}/dependency-review`, { signal }),
  reviewDependencies: (id: string, bpmnXml: string, lockVersion: number, reviewRevision: number, applyUpdates: boolean) =>
    request<DependencyReview>(`/workflow-definitions/${id}/dependency-review`, { method: 'POST', body: JSON.stringify({ bpmnXml, lockVersion, reviewRevision, applyUpdates }) }),
  versions(id: string) {
    return request<WorkflowVersion[]>(`/workflow-definitions/${id}/versions`)
  },
  workflowVersion(id: string, version: number) {
    return request<WorkflowVersion>(`/workflow-definitions/${id}/versions/${version}`)
  },
  workflowAudit(id: string, page = 0, size = 25) {
    return request<PageResponse<DefinitionAuditEvent>>(`/workflow-definitions/${id}/audit?page=${page}&size=${size}`)
  },
  reusableVersions() {
    return request<ReusableVersion[]>('/workflow-definitions/reusable-versions')
  },
  runtimeDiagram(id: string) {
    return request<RuntimeDiagram>(`/process-instances/${id}/diagram`)
  },
  caseWorkflowVersion(processInstanceId: string, definitionId: string, version: number) {
    return request<Pick<WorkflowVersion, 'bpmnXml'>>(
      `/process-instances/${encodeURIComponent(processInstanceId)}/workflow-versions/${encodeURIComponent(definitionId)}/${version}`)
  },
  getProcess(id: string) {
    return request<ProcessInstance>(`/process-instances/${id}`)
  },
  listExecutions(filters: ExecutionFilters = {}, page = 0, size = 25) {
    const query = new URLSearchParams({ page: String(page), size: String(size) })
    if (filters.incidentId) query.set('incidentId', filters.incidentId)
    if (filters.workflowKey) query.set('workflowKey', filters.workflowKey)
    if (filters.businessKey) query.set('businessKey', filters.businessKey)
    if (filters.status) query.set('status', filters.status)
    if (filters.origin) query.set('origin', filters.origin)
    if (filters.startedFrom) query.set('startedFrom', filters.startedFrom)
    if (filters.startedTo) query.set('startedTo', filters.startedTo)
    if (filters.hasActiveIncident) query.set('hasActiveIncident', 'true')
    return request<PageResponse<ExecutionSummary>>(`/process-instances?${query}`)
  },
  executionTimeline(id: string, page = 0, size = 50, includeChildren = true) {
    return request<PageResponse<ExecutionTimelineEvent>>(`/process-instances/${id}/timeline?page=${page}&size=${size}&includeChildren=${includeChildren}`)
  },
  executionIncidents(id: string, page = 0, size = 25, includeChildren = true) {
    return request<PageResponse<ExecutionIncident>>(`/process-instances/${id}/incidents?page=${page}&size=${size}&includeChildren=${includeChildren}`)
  },
  executionIncident(id: string) {
    return request<ExecutionIncidentDetail>(`/incidents/${id}`)
  },
  listIncidents(filters: { status?: string; category?: string; severity?: string } = {}, page = 0, size = 25) {
    const query = new URLSearchParams({ page: String(page), size: String(size) })
    if (filters.status) query.set('status', filters.status)
    if (filters.category) query.set('category', filters.category)
    if (filters.severity) query.set('severity', filters.severity)
    return request<PageResponse<ExecutionIncident>>(`/incidents?${query}`)
  },
  restartExecution(failureId: string, variables: Record<string, unknown> = {}, confirmLegacyTestApi = false) {
    return request<ProcessInstance>(`/process-instances/failures/${failureId}/restart`, {
      method: 'POST', body: JSON.stringify({ variables, confirmLegacyTestApi }),
    })
  },
  listDeadLetterJobs(status = 'ACTIVE', page = 0, size = 25) {
    return request<{ items: DeadLetterJob[]; totalElements: number; totalPages: number }>(`/dead-letter-jobs?status=${status}&page=${page}&size=${size}`)
  },
  startProcess(body: { workflowKey: string; workflowVersion?: number; businessKey?: string;
    variables: Record<string, unknown>; origin?: 'CASE' | 'TEST' | 'API'; originReference?: string }) {
    return request<ProcessInstance>('/process-instances', { method: 'POST', body: JSON.stringify(body) })
  },
  listTasks(processInstanceId: string) {
    return request<WorkflowTask[]>(`/tasks?processInstanceId=${encodeURIComponent(processInstanceId)}`)
  },
  listProcessTreeTasks,
  listCasePageTasks(processInstanceIds: string[], signal: AbortSignal) {
    return request<Array<{ processInstanceId: string; available: boolean; tasks: WorkflowTask[] }>>(
      '/tasks/case-page?processInstanceIds=' + processInstanceIds.map(encodeURIComponent).join(','),
      { signal: AbortSignal.any([signal, AbortSignal.timeout(20_000)]) })
  },
  assignTask(id: string, assignee: string) {
    return request<WorkflowTask>(`/tasks/${id}/assignee`, { method: 'PUT', body: JSON.stringify({ assignee }) })
  },
  changePausedApprovalGroup(id: string, stageId: string, groupId: string, reason: string) {
    return request<void>(`/tasks/${encodeURIComponent(id)}/approval-group`, {
      method: 'PUT', body: JSON.stringify({ stageId, groupId, reason }),
    })
  },
  claimTask(id: string, assignee: string) {
    return request<WorkflowTask>(`/tasks/${id}/claim`, { method: 'POST', body: JSON.stringify({ assignee }) })
  },
  completeTask(id: string, variables: Record<string, unknown>) {
    return request<void>(`/tasks/${id}/complete`, { method: 'POST', body: JSON.stringify({ variables }) })
  },
  listDecisions(signal?: AbortSignal) {
    return request<DecisionDefinition[]>('/decision-definitions', signal ? { signal: AbortSignal.any([signal, AbortSignal.timeout(20_000)]) } : undefined)
  },
  getDecision(id: string) { return request<DecisionDetail>(`/decision-definitions/${id}`) },
  createDecision(body: { name: string; description?: string }) {
    return request<DecisionDetail>('/decision-definitions', { method: 'POST', body: JSON.stringify(body) })
  },
  createDecisionDraft(id: string) {
    return request<DecisionVersion>(`/decision-definitions/${id}/drafts`, { method: 'POST' })
  },
  deleteDecision(id: string) {
    return request<void>(`/decision-definitions/${id}`, { method: 'DELETE' })
  },
  saveDecisionDraft(id: string, dmnXml: string, lockVersion: number) {
    return request<DecisionVersion>(`/decision-definitions/${id}/draft`, {
      method: 'PUT', body: JSON.stringify({ dmnXml, lockVersion }),
    })
  },
  validateDecision(id: string) {
    return request<DecisionValidationResult>(`/decision-definitions/${id}/validate`, { method: 'POST' })
  },
  publishDecision(id: string) {
    return request<DecisionVersion>(`/decision-definitions/${id}/publish`, { method: 'POST' })
  },
  decisionVersions(id: string) { return request<DecisionVersion[]>(`/decision-definitions/${id}/versions`) },
  decisionVersion(id: string, version: number) {
    return request<DecisionVersion>(`/decision-definitions/${id}/versions/${version}`)
  },
  decisionAudit(id: string, page = 0, size = 25) {
    return request<PageResponse<DefinitionAuditEvent>>(`/decision-definitions/${id}/audit?page=${page}&size=${size}`)
  },
  publishedDecisionVersions() { return request<PublishedDecisionVersion[]>('/decision-definitions/published-versions') },
  listCases(page = 0, size = 25, search = '', createdFrom = '', createdTo = '', snapshot?: string) {
    return caseRequest<PageResponse<BusinessCase>>(`/cases/page?page=${page}&size=${size}&stable=true${snapshot ? `&snapshot=${encodeURIComponent(snapshot)}` : ''}${search ? `&search=${encodeURIComponent(search)}` : ''}${createdFrom ? `&createdFrom=${encodeURIComponent(createdFrom)}` : ''}${createdTo ? `&createdTo=${encodeURIComponent(createdTo)}` : ''}`)
  },
  getCase(id: number) { return caseRequest<BusinessCase>(`/cases/${id}`) },
  createCase(body: { requestTypeCode: string; payload: Record<string, unknown> }) {
    return caseRequest<BusinessCase>('/cases', { method: 'POST', body: JSON.stringify(body) })
  },
  retryCaseWorkflow(id: number, failureId?: string) {
    return caseRequest<BusinessCase>(`/cases/${id}/workflow/retry${failureId ? `?failureId=${encodeURIComponent(failureId)}` : ''}`, { method: 'POST' })
  },
  syncCaseWorkflow(id: number) {
    return caseRequest<BusinessCase>(`/cases/${id}/workflow/sync`, { method: 'POST' })
  },
  listRequestTypes() { return caseRequest<RequestType[]>('/request-types') },
  getRequestType(id: number) { return caseRequest<RequestType>(`/request-types/${id}`) },
  configurationAudit(id: number, page = 0, size = 25) {
    return caseRequest<PageResponse<ConfigurationAuditEvent>>(`/request-types/${id}/audit?page=${page}&size=${size}`)
  },
  workflowCatalog() { return caseRequest<WorkflowCatalogItem[]>('/workflow-catalog/main') },
  createRequestType(body: {
    code: string; name: string; description?: string; workflowDefinitionKey: string
    prefix: string; effectiveFrom: string; effectiveTo?: string; changeReason?: string
    payloadFields?: string[] | null
  }) {
    return caseRequest<RequestType>('/request-types', { method: 'POST', body: JSON.stringify(body) })
  },
  addNumberingScheme(id: number, body: { prefix: string; effectiveFrom: string; effectiveTo?: string; changeReason?: string }) {
    return caseRequest<RequestType>(`/request-types/${id}/numbering-schemes`, { method: 'POST', body: JSON.stringify(body) })
  },
  updateWorkflowRoute(id: number, body: { workflowDefinitionKey: string; changeReason: string }) {
    return caseRequest<RequestType>(`/request-types/${id}/workflow-route`, { method: 'PUT', body: JSON.stringify(body) })
  },
  listBusinessCalendars() { return caseRequest<BusinessCalendarSummary[]>('/business-calendars') },
  getBusinessCalendar(id: number) { return caseRequest<BusinessCalendar>(`/business-calendars/${id}`) },
  getBusinessCalendarVersion(id: number, version: number) {
    return caseRequest<CalendarVersion>(`/business-calendars/${id}/versions/${version}`)
  },
  createBusinessCalendar(body: { name: string; description?: string; timeZone: string;
    workingDays: Weekday[]; effectiveFrom: string }) {
    return caseRequest<BusinessCalendar>('/business-calendars', { method: 'POST', body: JSON.stringify(body) })
  },
  createBusinessCalendarDraft(id: number, body: { effectiveFrom: string; changeReason: string }) {
    return caseRequest<CalendarVersion>(`/business-calendars/${id}/drafts`, { method: 'POST', body: JSON.stringify(body) })
  },
  updateBusinessCalendarDraft(id: number, body: { effectiveFrom: string; workingDays: Weekday[]; changeReason: string }) {
    return caseRequest<CalendarVersion>(`/business-calendars/${id}/draft`, { method: 'PUT', body: JSON.stringify(body) })
  },
  addCalendarException(id: number, body: { date: string; name: string; type: CalendarExceptionType; notes?: string }) {
    return caseRequest<CalendarVersion>(`/business-calendars/${id}/draft/exceptions`, { method: 'POST', body: JSON.stringify(body) })
  },
  deleteCalendarException(id: number, exceptionId: number) {
    return caseRequest<void>(`/business-calendars/${id}/draft/exceptions/${exceptionId}`, { method: 'DELETE' })
  },
  previewCalendarImport(id: number, file: File, sourceName?: string, sourceUrl?: string) {
    const body = new FormData()
    body.append('file', file)
    if (sourceName) body.append('sourceName', sourceName)
    if (sourceUrl) body.append('sourceUrl', sourceUrl)
    return caseUpload<CalendarImportPreview>(`/business-calendars/${id}/imports`, body)
  },
  confirmCalendarImport(id: number, importId: number, replaceConflicts: boolean) {
    return caseRequest<CalendarImportPreview>(`/business-calendars/${id}/imports/${importId}/confirm`, {
      method: 'POST', body: JSON.stringify({ replaceConflicts }),
    })
  },
  publishBusinessCalendar(id: number) {
    return caseRequest<CalendarVersion>(`/business-calendars/${id}/draft/publish`, { method: 'POST' })
  },
  businessCalendarAudit(id: number, page = 0, size = 25) {
    return caseRequest<PageResponse<CalendarAuditEvent>>(`/business-calendars/${id}/audit?page=${page}&size=${size}`)
  },
  calculateBusinessDate(id: number, body: { startDate: string; businessDays: number; version?: number }) {
    return caseRequest<BusinessDateCalculation>(`/business-calendars/${id}/calculate`, {
      method: 'POST', body: JSON.stringify(body),
    })
  },
}
