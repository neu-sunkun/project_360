export type WorkflowType = 'MAIN' | 'REUSABLE'
export type WorkflowStatus = 'DRAFT' | 'PUBLISHED' | 'ARCHIVED'
export type WorkflowVersionStatus = 'DRAFT' | 'PUBLISHED'

export interface WorkflowDefinition {
  needsReview?: boolean
  id: string
  key: string
  name: string
  description?: string
  workflowType: WorkflowType
  status: WorkflowStatus
  latestDraftVersion?: number
  latestPublishedVersion?: number
  createdAt: string
  updatedAt: string
  lockVersion: number
}

export interface WorkflowVersion {
  id: string
  workflowDefinitionId: string
  version: number
  bpmnXml: string
  status: WorkflowVersionStatus
  createdAt: string
  createdBy: string
  publishedAt?: string
  publishedBy?: string
  flowableDeploymentId?: string
  flowableProcessDefinitionId?: string
  lockVersion: number
}

export interface DependencyUpdate {
  elementId: string
  kind: 'DMN' | 'REUSABLE' | 'EMAIL_TEMPLATE' | 'EMAIL_FINAL' | 'EMAIL_OVERRIDE'
  dependencyId: string
  name: string
  previousVersion: number
  targetVersion: number
}
export interface DependencyReview {
  revision: number
  draft: WorkflowVersion | null
  updates: DependencyUpdate[]
}

export interface WorkflowDetail {
  definition: WorkflowDefinition
  draft?: WorkflowVersion
}

export interface ReusableVersion {
  workflowDefinitionId: string
  workflowKey: string
  workflowName: string
  version: number
  flowableProcessDefinitionId: string
}

export interface ValidationIssue {
  code: string
  message: string
  elementId?: string
}

export interface ValidationResult {
  valid: boolean
  issues: ValidationIssue[]
}

export interface ChildProcess {
  callActivityId: string
  processInstanceId: string
  workflowKey: string
  workflowVersion: number
  status: string
}

export interface RuntimeDiagram {
  processInstanceId: string
  bpmnXml: string
  completedActivityIds: string[]
  activeActivityIds: string[]
  childProcesses: ChildProcess[]
}

export interface ProcessInstance {
  processInstanceId: string
  workflowDefinitionId: string
  workflowKey: string
  workflowVersion: number
  businessKey?: string
  origin: ExecutionOrigin
  originReference?: string
  status: string
  variables: Record<string, unknown>
  failureId?: string
  failureMessage?: string
  recoveryAction?: string
  recoveryStatus?: string
  engineStatus?: string
}

export type ExecutionOrigin = 'CASE' | 'TEST' | 'API' | 'UNKNOWN'

export interface ExecutionSummary {
  processInstanceId?: string
  workflowDefinitionId: string
  workflowKey: string
  workflowName: string
  workflowVersion: number
  businessKey?: string
  origin: ExecutionOrigin
  originReference?: string
  status: 'RUNNING' | 'WAITING' | 'COMPLETED' | 'FAILED'
  currentStep?: string
  startedAt: string
  endedAt?: string
  durationMillis?: number
  activeIncidentCount: number
  highestIncidentSeverity?: 'WARNING' | 'ERROR' | 'CRITICAL'
  failureId?: string
  failureMessage?: string
  recoveryAction?: 'START' | 'LEGACY_START' | 'CASE_START' | 'JOB' | 'TASK_OR_RUNNING_JOB' | 'NOTIFICATION_DLQ' | 'NOTIFICATION_DELIVERY'
  recoveryStatus?: string
}

export interface DeadLetterJob {
  failureId: string
  rootProcessInstanceId: string
  processInstanceId: string
  workflowDefinitionId: string
  workflowName: string
  workflowKey: string
  workflowVersion: number
  businessKey?: string
  origin?: string
  originReference?: string
  failedStep?: string
  failureMessage: string
  failureCount: number
  lastOccurredAt: string
  resolvedAt?: string
  recoveryStatus: 'AWAITING_RETRY' | 'RETRY_QUEUED' | 'RESOLVED' | 'UNAVAILABLE'
  canRetry: boolean
}

export interface ExecutionFilters {
  incidentId?: string
  workflowKey?: string
  businessKey?: string
  status?: 'ACTIVE' | 'COMPLETED' | 'FAILED'
  origin?: Exclude<ExecutionOrigin, 'UNKNOWN'>
  startedFrom?: string
  startedTo?: string
  hasActiveIncident?: boolean
}

export interface WorkflowTask {
  id: string
  name: string
  taskDefinitionKey: string
  processInstanceId: string
  processDefinitionId: string
  assignee?: string
  candidateGroups: string[]
  createdAt: string
  priority: number
  formKey?: string
  completionAction?: string
  canApprove?: boolean
  canComplete?: boolean
  canReassign?: boolean
  externalApplication?: string | null
  groupVoting?: {
    stageId: string; status: string; approvalsRequired: number; rejectionsRequired: number
    approvals: number; rejections: number; blockedReason?: string; canVote?: boolean
    groupId?: string; groupName?: string; canChangeGroup?: boolean
  }
}

export interface ApprovalGroup { id: string; name: string; members: string[] }
export interface ApprovalGroupSummary { id: string; name: string; memberCount: number }
export interface WorkflowTaskRole { code: string; label: string }
export interface GroupVotingStage {
  id: string; processInstanceId: string; activityId: string; name: string; groupName: string
  status: 'PENDING' | 'BLOCKED' | 'APPROVED' | 'REJECTED'
  approvalsRequired: number; rejectionsRequired: number; approvals: number; rejections: number
  blockedReason?: string
  members: { userId: string; name: string; taskId?: string; approved?: boolean | null; votedAt?: string }[]
}

export interface ExecutionTimelineEvent {
  id: string
  kind: 'ACTIVITY' | 'AUDIT' | 'INCIDENT'
  eventType: string
  processInstanceId?: string
  workflowKey?: string
  workflowVersion?: number
  activityId?: string
  taskId?: string
  actor?: string
  outcome?: string
  occurredAt: string
  traceId?: string
  completedAt?: string
  durationMillis?: number
  summary: string
  details: Record<string, unknown>
}

export interface ExecutionIncident {
  id: string
  rootProcessInstanceId?: string
  processInstanceId?: string
  workflowDefinitionId?: string
  workflowKey?: string
  workflowVersion?: number
  businessKey?: string
  caseNumber?: string
  activityName?: string
  activityType?: string
  activityId?: string
  taskId?: string
  jobId?: string
  category: string
  severity: 'WARNING' | 'ERROR' | 'CRITICAL'
  errorCode: string
  safeMessage: string
  exceptionClass?: string
  status: 'OPEN' | 'RESOLVED' | 'DEAD_LETTERED' | 'RETRY_QUEUED'
  attemptCount: number
  firstOccurredAt: string
  lastOccurredAt: string
  lastTraceId?: string
  resolvedAt?: string
  resolvedBy?: string
}

export interface ExecutionIncidentEvent {
  id: number
  action: 'OPENED' | 'RECURRED' | 'RESOLVED' | 'DEAD_LETTERED' | 'RETRY_REQUESTED'
  attempt: number
  actor: string
  occurredAt: string
  traceId?: string
  summary: string
  details: Record<string, unknown>
}

export interface ExecutionIncidentDetail {
  incident: ExecutionIncident
  events: ExecutionIncidentEvent[]
}

export type DecisionStatus = 'DRAFT' | 'PUBLISHED' | 'ARCHIVED'
export type DecisionVersionStatus = 'DRAFT' | 'PUBLISHED'

export interface DecisionDefinition {
  id: string
  key: string
  name: string
  description?: string
  status: DecisionStatus
  latestDraftVersion?: number
  latestPublishedVersion?: number
  createdAt: string
  updatedAt: string
  lockVersion: number
}

export interface DecisionVersion {
  id: string
  decisionDefinitionId: string
  version: number
  dmnXml: string
  status: DecisionVersionStatus
  createdAt: string
  createdBy: string
  publishedAt?: string
  publishedBy?: string
  flowableDeploymentId?: string
  flowableDecisionId?: string
  flowableDecisionKey?: string
  lockVersion: number
}

export interface DecisionDetail { definition: DecisionDefinition; draft?: DecisionVersion }
export interface PublishedDecisionVersion {
  decisionDefinitionId: string
  decisionKey: string
  decisionName: string
  version: number
}
export interface DecisionValidationResult { valid: boolean; issues: string[] }

export type DefinitionAuditAction = 'CREATED' | 'COPIED' | 'METADATA_UPDATED' |
  'DRAFT_CREATED' | 'DRAFT_SAVED' | 'PUBLISHED' | 'DELETED'

export interface DefinitionAuditEvent {
  id: number
  definitionType: 'WORKFLOW' | 'DECISION'
  definitionId: string
  definitionKey: string
  version?: number
  action: DefinitionAuditAction | string
  actor: string
  occurredAt: string
  summary: string
  details: Record<string, unknown>
}

export interface WorkflowCatalogItem {
  workflowDefinitionId: string
  workflowKey: string
  workflowName: string
  version: number
}

export interface NumberingScheme {
  id: number
  version: number
  prefix: string
  sequenceLength: number
  resetFrequency: 'YEARLY'
  effectiveFrom: string
  effectiveTo?: string
  previousVersionId?: number
  changeReason?: string
  createdAt: string
}

export interface RequestType {
  id: number
  code: string
  name: string
  description?: string
  workflowDefinitionKey: string
  active: boolean
  numberingSchemes: NumberingScheme[]
  payloadFields: string[]
  createdAt: string
  updatedAt: string
}

export type ConfigurationAuditAction = 'CREATED' | 'VERSION_CREATED' | 'WORKFLOW_ROUTE_CHANGED'

export interface ConfigurationAuditEvent {
  id: number
  requestTypeId: number
  entityType: 'REQUEST_TYPE' | 'NUMBERING_SCHEME'
  entityId: number
  action: ConfigurationAuditAction | string
  actor: string
  changedAt: string
  summary: string
  details: Record<string, unknown>
}

export interface CaseWorkflowAssociation {
  workflowDefinitionKey: string
  workflowDefinitionVersion?: number
  workflowInstanceId?: string
  status: 'PENDING_START' | 'RUNNING' | 'SUSPENDED' | 'COMPLETED' | 'FAILED'
  lastError?: string
  startedAt?: string
}

export interface BusinessCase {
  liveRevision?: string
  id: number
  caseNumber: string
  requestTypeId: number
  requestTypeCode: string
  requestTypeName: string
  numberingSchemeId: number
  numberingSchemeVersion: number
  status: 'SUBMITTED' | 'PENDING_APPROVAL' | 'APPROVED' | 'PENDING_CLIENT_RESPONSE' |
    'PROCESSING' | 'IN_PROGRESS' | 'COMPLETED' | 'REJECTED' | 'CANCELLED' | 'RETURNED'
  currentStep?: string
  payload: Record<string, unknown>
  workflow: CaseWorkflowAssociation
  createdBy: string
  createdAt: string
  updatedAt: string
}

export interface PageResponse<T> {
  snapshotToken?: string
  snapshotRevision?: string
  liveRevision?: string
  items: T[]
  page: number
  size: number
  totalElements: number
  totalPages: number
  first: boolean
  last: boolean
}

export type CalendarVersionStatus = 'DRAFT' | 'PUBLISHED'
export type CalendarExceptionType = 'PUBLIC_HOLIDAY' | 'COMPANY_CLOSURE' | 'WORKING_DAY_OVERRIDE'
export type Weekday = 'MONDAY' | 'TUESDAY' | 'WEDNESDAY' | 'THURSDAY' | 'FRIDAY' | 'SATURDAY' | 'SUNDAY'

export interface NotificationTemplateSummary {
  key: string
  latestVersion: number
  description?: string
  updatedAt: string
}

export interface NotificationTemplateVersion {
  key: string
  version: number
  channel: string
  description?: string
  subject: string
  textBody: string
  htmlBody?: string
  createdBy: string
  createdAt: string
}

export interface BusinessCalendarSummary {
  id: number
  code: string
  name: string
  description?: string
  timeZone: string
  latestPublishedVersion?: number
  draftVersion?: number
  createdAt: string
  updatedAt: string
}

export interface CalendarException {
  id: number
  date: string
  name: string
  type: CalendarExceptionType
  workingDay: boolean
  notes?: string
  sourceUid?: string
  importId?: number
  createdBy: string
  createdAt: string
}

export interface CalendarVersion {
  id: number
  version: number
  status: CalendarVersionStatus
  effectiveFrom: string
  workingDays: Weekday[]
  previousVersionId?: number
  changeReason?: string
  createdBy: string
  createdAt: string
  publishedBy?: string
  publishedAt?: string
  exceptions: CalendarException[]
}

export interface BusinessCalendar {
  id: number
  code: string
  name: string
  description?: string
  timeZone: string
  createdAt: string
  updatedAt: string
  versions: CalendarVersion[]
}

export interface CalendarImportItem {
  id: number
  eventUid?: string
  date?: string
  name?: string
  description?: string
  result: 'NEW' | 'DUPLICATE' | 'CONFLICT' | 'INVALID' | 'IMPORTED' | 'REPLACED' | 'SKIPPED'
  message?: string
  importedExceptionId?: number
}

export interface CalendarImportPreview {
  id: number
  calendarId: number
  version: number
  filename: string
  contentSha256: string
  fileSize: number
  sourceName?: string
  sourceUrl?: string
  status: 'PREVIEWED' | 'CONFIRMED'
  eventCount: number
  newCount: number
  duplicateCount: number
  conflictCount: number
  invalidCount: number
  uploadedBy: string
  uploadedAt: string
  confirmedBy?: string
  confirmedAt?: string
  items: CalendarImportItem[]
}

export interface CalendarAuditEvent {
  id: number
  calendarId: number
  versionId?: number
  action: string
  actor: string
  occurredAt: string
  summary: string
  details: Record<string, unknown>
}

export interface BusinessDateCalculation {
  calendarId: number
  calendarCode: string
  resolvedVersion: number
  effectiveFrom: string
  startDate: string
  businessDays: number
  resultDate: string
  excludedDates: Array<{ date: string; reason: string }>
}

export interface DirectoryUser { id: string; name: string; email: string | null; enabled: boolean }
export interface DirectoryPage { provider: string; items: DirectoryUser[]; page: number; size: number; totalElements: number; nextCursor?: string | null }
