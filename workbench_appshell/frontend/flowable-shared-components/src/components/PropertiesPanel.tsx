import { useEffect, useId, useMemo, useState, useReducer } from 'react'
import type { BusinessCalendarSummary, NotificationTemplateSummary, NotificationTemplateVersion, PublishedDecisionVersion, ReusableVersion } from '../api/types'
import { parseMappings, serializeMappings, type VariableMapping } from '../bpmn/mapping'
import type { BpmnElement, BpmnFactory, BpmnModelerLike, EventBus, Modeling } from '../bpmn/modelerTypes'
import { MappingEditor } from './MappingEditor'
import { DirectoryUserField } from './DirectoryUserField'
import { ApprovalGroupField } from './ApprovalGroupField'
import { WorkflowTaskRoleField } from './WorkflowTaskRoleField'
import { ReusableOverridesEditor } from './ReusableOverridesEditor'
import { parseOverrides } from '../bpmn/reusableOverrides'

interface Props {
  modeler: BpmnModelerLike | null
  reusableVersions: ReusableVersion[]
  decisionVersions: PublishedDecisionVersion[]
  businessCalendars?: BusinessCalendarSummary[]
  notificationTemplates?: NotificationTemplateSummary[]
  notificationTemplateVersions?: NotificationTemplateVersion[]
  readOnly?: boolean
}

function property(element: BpmnElement | null, name: string): string {
  if (!element) return ''
  const value = element.businessObject.get(name)
  return typeof value == 'string' ?  value : ''
}

function expressionBody(element: BpmnElement | null): string {
  if (!element) return ''
  const expression = element.businessObject.get('conditionExpression') as { body?: string } | undefined
  return expression?.body ?? ''
}

export function PropertiesPanel({ modeler, reusableVersions, decisionVersions, businessCalendars = [], notificationTemplates = [], notificationTemplateVersions = [], readOnly = false }: Readonly<Props>) {
  const [selected, setSelected] = useState<BpmnElement | null>(null)
  const requiredRoleHelpId = useId()
  //const [, rerender] = useState(0)
  const [,forceRenderer] = useReducer((count: number) => count + 1, 0)

  useEffect(() => {
    if (!modeler) return
    const eventBus = modeler.get<EventBus>('eventBus')
    const onSelection = (event: Record<string, unknown>) => {
      const selection = (event.newSelection as BpmnElement[] | undefined) ?? []
      setSelected(selection[0] ?? null)
    }
    eventBus.on('selection.changed', onSelection)
    return () => eventBus.off('selection.changed', onSelection)
  }, [modeler])

  const type = selected?.businessObject.$type ?? ''
  const checksRequiredRole = property(selected, 'app:checkRequiredRole') === 'true'
  const workflowId = property(selected, 'app:reusableWorkflowId')
  const versions = useMemo(
    () => reusableVersions.filter((version) => version.workflowDefinitionId === workflowId),
    [reusableVersions, workflowId],
  )
  const decisionId = property(selected, 'app:decisionDefinitionId')
  const publishedDecisionVersions = useMemo(
    () => decisionVersions.filter((version) => version.decisionDefinitionId === decisionId),
    [decisionVersions, decisionId],
  )
  const notificationTemplateKey = property(selected, 'app:notificationTemplateKey')
  const availableNotificationVersions = useMemo(
    () => notificationTemplateVersions.filter((version) => version.key === notificationTemplateKey),
    [notificationTemplateVersions, notificationTemplateKey],
  )
  const selectedNotificationTemplate = availableNotificationVersions.find(
    (version) => String(version.version) === property(selected, 'app:notificationTemplateVersion'),
  )

  function update(properties: Record<string, unknown>) {
    if (readOnly || !modeler || !selected) return
    modeler.get<Modeling>('modeling').updateProperties(selected, properties)
    forceRenderer()
    //rerender((value) => value + 1)
  }

  function updateMappings(name: 'inputMappings' | 'outputMappings' | 'notificationDataMappings', mappings: VariableMapping[]) {
    update({ [`app:${name}`]: serializeMappings(mappings) })
  }

  function selectNotificationTemplate(key: string) {
    const latest = notificationTemplateVersions
      .filter((version) => version.key === key)
      .sort((left, right) => right.version - left.version)[0]
    update({
      'app:notificationTemplateKey': key || undefined,
      'app:notificationTemplateVersion': latest ? String(latest.version) : undefined,
      'app:notificationSubject': undefined,
      'app:notificationBody': undefined,
    })
  }

  function notificationFields() {
    if (!notificationTemplateKey && readOnly) {
      return <div className="legacy-notification-details">
        <p className="help">Legacy inline notification. New workflow versions must select a shared template.</p>
        <div className="readonly-property"><span>Recipient</span><code>{property(selected, 'app:notificationTo') || '—'}</code></div>
        <div className="readonly-property"><span>Subject</span><code>{property(selected, 'app:notificationSubject') || '—'}</code></div>
        <div className="readonly-property"><span>Message</span><code>{property(selected, 'app:notificationBody') || '—'}</code></div>
      </div>
    }
    return <>
      <label>
        <span>Shared notification template</span>
        <select value={notificationTemplateKey} onChange={(event) => selectNotificationTemplate(event.target.value)} disabled={readOnly}>
          <option value="">Select a template</option>
          {notificationTemplateKey && !notificationTemplates.some((template) => template.key === notificationTemplateKey) &&
            <option value={notificationTemplateKey}>{notificationTemplateKey}</option>}
          {notificationTemplates.map((template) => <option value={template.key} key={template.key}>{template.key} — {template.description || `Version ${template.latestVersion}`}</option>)}
        </select>
      </label>
      <label>
        <span>Template version</span>
        <select value={property(selected, 'app:notificationTemplateVersion')} onChange={(event) => update({ 'app:notificationTemplateVersion': event.target.value })} disabled={readOnly || !notificationTemplateKey}>
          <option value="">Select version</option>
          {property(selected, 'app:notificationTemplateVersion') && !availableNotificationVersions.some(version => String(version.version) === property(selected, 'app:notificationTemplateVersion')) &&
            <option value={property(selected, 'app:notificationTemplateVersion')}>Version {property(selected, 'app:notificationTemplateVersion')}</option>}
          {availableNotificationVersions.map((version) => <option value={version.version} key={version.version}>Version {version.version}</option>)}
        </select>
      </label>
      {selectedNotificationTemplate && <div className="notification-template-preview">
        <strong>{selectedNotificationTemplate.subject}</strong>
        <span>{selectedNotificationTemplate.textBody}</span>
      </div>}
      <DirectoryUserField key={`${selected?.businessObject.id}-recipient`} label="Recipient email or expression"
        placeholder="${approverEmail}" value={property(selected, 'app:notificationTo')} readOnly={readOnly}
        onChange={value => update({ 'app:notificationTo': value })}
        onSelect={user => update({ 'app:notificationTo': user.email, 'app:notificationRecipientName': user.name })} />
      {!readOnly && <p className="help">Browse users saves the selected email and name in this workflow version. Use mapped decision expressions for contact details resolved at execution.</p>}
      <label>Recipient name (optional)
        <input placeholder="${approverName}" value={property(selected, 'app:notificationRecipientName')} readOnly={readOnly} onChange={(event) => update({ 'app:notificationRecipientName': event.target.value })} />
      </label>
      <label>Recipient groups (optional)
        <input placeholder="workflow.trade-ops, workflow.supervisors" value={property(selected, 'app:notificationGroups')} readOnly={readOnly} onChange={(event) => update({ 'app:notificationGroups': event.target.value })} />
      </label>
      <MappingEditor title="Template values" sourceLabel="Process expression" targetLabel="Template variable" mappings={parseMappings(selected?.businessObject.get('app:notificationDataMappings'))} onChange={(mappings) => updateMappings('notificationDataMappings', mappings)} readOnly={readOnly} />
      <span className="help">Select an immutable shared template version, then map process variables to the values used by that template. Configure at least one email or recipient group.</span>
    </>
  }

  function selectWorkflow(id: string) {
    const firstVersion = reusableVersions.find((version) => version.workflowDefinitionId === id)
    update({
      'app:reusableWorkflowId': id || undefined,
      'app:reusableWorkflowVersion': firstVersion ? String(firstVersion.version) : undefined,
      calledElement: firstVersion?.workflowKey,
      'app:elementOverrides': undefined,
    })
  }

  function selectDecision(id: string) {
    const latest = decisionVersions.find((version) => version.decisionDefinitionId === id)
    update({
      'app:decisionDefinitionId': id || undefined,
      'app:decisionVersion': latest ? String(latest.version) : undefined,
    })
  }

  function selectCalendar(id: string) {
    const calendar = businessCalendars.find((item) => String(item.id) === id)
    update({
      'app:reminderCalendarId': id || undefined,
      'app:reminderCalendarCode': calendar?.code,
    })
  }

  function updateConditionExpression(value: string) {
    if (readOnly || !modeler || !selected) return
    const expression = value
      ? modeler.get<BpmnFactory>('bpmnFactory').create('bpmn:FormalExpression', { body: value })
      : undefined
    update({ conditionExpression: expression })
  }

  return (
    <aside className="properties-panel" aria-label="Properties panel">
      <div className="eyebrow">{readOnly ? 'Details' : 'Properties'}</div>
      {!selected && <p className="muted">Select a BPMN element to {readOnly ? 'inspect its current settings' : 'configure it'}.</p>}
      {selected && (
        <>
          <div className="element-type">{type === 'bpmn:UserTask' && (!property(selected, 'app:userTaskAction') || property(selected, 'app:userTaskAction') === 'APPROVAL') ? 'Approval task' : friendlyType(type, property(selected, 'app:action'))}</div>
          {readOnly && <div className="readonly-property"><span>BPMN ID</span><code>{selected.businessObject.id}</code></div>}
          <label>
            <span>Name</span>
            <input value={selected.businessObject.name ?? ''} readOnly={readOnly} onChange={(event) => update({ name: event.target.value })} />
          </label>

          {type === 'bpmn:ServiceTask' && (
            <div className="service-task-properties">
              <label>
                <span>Catalogue action</span>
                <select value={property(selected, 'app:action')} onChange={(event) => update({ 'app:action': event.target.value })} disabled={readOnly}>
                  <option value="">Select an action</option>
                  <option value="SAMPLE_OPERATION">Sample operation</option>
                  <option value="CALCULATE_RESULT">Calculate result</option>
                  <option value="RECORD_OUTCOME">Record outcome</option>
                  <option value="UPDATE_CASE_STATUS">Update case status</option>
                  <option value="SEND_NOTIFICATION">Send notification</option>
                  <option value="EXTERNAL_TASK">External task</option>
                </select>
              </label>
              {property(selected, 'app:action') === 'UPDATE_CASE_STATUS' && <>
                <label>
                  <span>Business status</span>
                  <select value={property(selected, 'app:caseStatus')} onChange={(event) => update({ 'app:caseStatus': event.target.value })} disabled={readOnly}>
                    <option value="">Select a status</option>
                    {['SUBMITTED', 'PENDING_APPROVAL', 'APPROVED', 'PENDING_CLIENT_RESPONSE', 'PROCESSING', 'IN_PROGRESS', 'COMPLETED', 'REJECTED', 'CANCELLED', 'RETURNED'].map((status) => <option value={status} key={status}>{status.replaceAll('_', ' ')}</option>)}
                  </select>
                </label>
                <label>Current step (optional)
                  <input value={property(selected, 'app:currentStep')} readOnly={readOnly} onChange={(event) => update({ 'app:currentStep': event.target.value })} />
                </label>
                <span className="help">Uses the caseId process variable supplied by the Case API.</span>
              </>}
              {property(selected, 'app:action') === 'SEND_NOTIFICATION' && <>
                {notificationFields()}
              </>}
              {property(selected, 'app:action') === 'EXTERNAL_TASK' && <>
                <label>
                  <span>Topic</span>
                  <input value={property(selected, 'app:externalTopic')} readOnly={readOnly} placeholder="pif.send-order"
                    onChange={(event) => update({ 'app:externalTopic': event.target.value })} />
                </label>
                <label>Input variables (optional, comma-separated)
                  <input value={property(selected, 'app:externalInputVariables')} readOnly={readOnly} placeholder="pifOrderId,pifOrderVersion"
                    onChange={(event) => update({ 'app:externalInputVariables': event.target.value })} />
                </label>
                <p className="help">Another service does this step: the workflow sends it the topic and these variables, and waits for its reply.</p>
              </>}
            </div>
          )}

          {type === 'bpmn:BusinessRuleTask' && (
            <>
              <label>
                <span>Decision</span>
                <select value={decisionId} onChange={(event) => selectDecision(event.target.value)} disabled={readOnly}>
                  <option value="">Select a published decision</option>
                  {[...new Map(decisionVersions.map((version) => [version.decisionDefinitionId, version])).values()].map((decision) => (
                    <option value={decision.decisionDefinitionId} key={decision.decisionDefinitionId}>{decision.decisionName}</option>
                  ))}
                </select>
              </label>
              <label>
                <span>Decision version</span>
                <select value={property(selected, 'app:decisionVersion')} onChange={(event) => update({ 'app:decisionVersion': event.target.value })} disabled={readOnly || !decisionId}>
                  <option value="">Select version</option>
                  {publishedDecisionVersions.map((version) => <option value={version.version} key={version.version}>Version {version.version}</option>)}
                </select>
              </label>
              <MappingEditor title="Decision input mapping" sourceLabel="Process expression" targetLabel="Decision input" mappings={parseMappings(selected.businessObject.get('app:inputMappings'))} onChange={(mappings) => updateMappings('inputMappings', mappings)} readOnly={readOnly} />
              <MappingEditor title="Decision output mapping" sourceLabel="Decision output" targetLabel="Process variable" mappings={parseMappings(selected.businessObject.get('app:outputMappings'))} onChange={(mappings) => updateMappings('outputMappings', mappings)} readOnly={readOnly} />
              <p className="help">The selected published version is pinned when this workflow is published. A directory output named approverUser also provides approverName and approverEmail: map all three to use assignment and email notifications.</p>
            </>
          )}

          {type === 'bpmn:UserTask' && (
            <>
              <label>Task purpose<select disabled={readOnly} value={!property(selected, 'app:userTaskAction') || property(selected, 'app:userTaskAction') === 'APPROVAL' ? 'APPROVAL' : 'WORK'} onChange={(event) => update({ 'app:userTaskAction': event.target.value === 'APPROVAL' ? 'APPROVAL' : 'COMPLETE', ...(event.target.value === 'WORK' ? { 'app:approvalMode': '', 'app:approvalGroupId': '' } : {}) })}>
                <option value="WORK">General user work</option><option value="APPROVAL">Approval task</option>
              </select></label>
              {(!property(selected, 'app:userTaskAction') || property(selected, 'app:userTaskAction') === 'APPROVAL')
                ? <label>Approval mode<select disabled={readOnly} value={property(selected, 'app:approvalMode') || 'SINGLE'} onChange={event => update({ 'app:approvalMode': event.target.value, ...(event.target.value === 'GROUP_VOTING' ? { 'app:assignee': '', 'app:candidateGroup': '', 'app:approvalsRequired': property(selected, 'app:approvalsRequired') || '2', 'app:rejectionsRequired': property(selected, 'app:rejectionsRequired') || '1' } : {}) })}>
                    <option value="SINGLE">Single approval / any-one queue</option><option value="GROUP_VOTING">Group voting</option>
                  </select></label>
                : <label>User task action<select disabled={readOnly} value={property(selected, 'app:userTaskAction')} onChange={(event) => update({ 'app:userTaskAction': event.target.value })}>
                    <option value="COMPLETE">Complete work</option><option value="SUBMIT_INFORMATION">Submit information</option>
                    <option value="REVIEW">Review</option><option value="ACKNOWLEDGE">Acknowledge</option>
                  </select></label>}
              {property(selected, 'app:approvalMode') === 'GROUP_VOTING' ? <>
                <ApprovalGroupField value={property(selected, 'app:approvalGroupId')} readOnly={readOnly} onChange={value => update({ 'app:approvalGroupId': value })}
                  thresholds={{ approvals: property(selected, 'app:approvalsRequired'), rejections: property(selected, 'app:rejectionsRequired'),
                    onChange: (field, value) => update({ [`app:${field}`]: value }) }} />
                <p className="help">The case creator is excluded. Each eligible member gets one vote. The first threshold reached decides this step and cancels remaining tasks. Insufficient voters or thresholds that allow a deadlock pause the step. Escalation, delegation and reminders are not available yet.</p>
              </> : <><DirectoryUserField key={`${selected.businessObject.id}-assignee`} label="Assignee"
                placeholder="${approverUser}" value={property(selected, 'app:assignee')} readOnly={readOnly}
                onChange={value => update({ 'app:assignee': value })}
                onSelect={user => update({ 'app:assignee': user.id })} />
              <label>Candidate group<input placeholder="${approverGroup}" value={property(selected, 'app:candidateGroup')} readOnly={readOnly} onChange={(e) => update({ 'app:candidateGroup': e.target.value })} /></label>
              <p className="help">Assign one user or an eligible group. Candidate groups are any-one work queues.</p></>}
              <label>
                <span><input type="checkbox" checked={checksRequiredRole} disabled={readOnly}
                  aria-describedby={requiredRoleHelpId} style={{ width: 'auto', marginInlineEnd: '6px' }}
                  onChange={event => update(event.target.checked
                    ? { 'app:checkRequiredRole': 'true' }
                    : { 'app:checkRequiredRole': undefined, 'app:requiredRole': undefined })} />Check required role?</span>
              </label>
              <p id={requiredRoleHelpId} className="help">Checked only when the case is created by an external application</p>
              {checksRequiredRole && <WorkflowTaskRoleField value={property(selected, 'app:requiredRole')}
                readOnly={readOnly} onChange={value => update({ 'app:requiredRole': value || undefined })} />}
              <label>Form key<input value={property(selected, 'app:formKey')} readOnly={readOnly} onChange={(e) => update({ 'app:formKey': e.target.value })} /></label>
              <label>Due date<input placeholder="P2D or ISO-8601" value={property(selected, 'app:dueDate')} readOnly={readOnly} onChange={(e) => update({ 'app:dueDate': e.target.value })} /></label>
              <label>Priority<input type="number" min="0" max="100" value={property(selected, 'app:priority')} readOnly={readOnly} onChange={(e) => update({ 'app:priority': e.target.value })} /></label>
            </>
          )}

          {type === 'bpmn:BoundaryEvent' && property(selected, 'app:action') === 'SEND_REMINDER' && (
            <div className="reminder-properties">
              <p className="help">Attach this non-interrupting timer to the border of a User Task. If the task finishes first, Flowable cancels the reminder automatically.</p>
              <label>
                <span>Business Calendar</span>
                <select value={property(selected, 'app:reminderCalendarId')} onChange={(event) => selectCalendar(event.target.value)} disabled={readOnly}>
                  <option value="">Select a published calendar</option>
                  {property(selected, 'app:reminderCalendarId') && !businessCalendars.some((calendar) => String(calendar.id) === property(selected, 'app:reminderCalendarId')) &&
                    <option value={property(selected, 'app:reminderCalendarId')}>{property(selected, 'app:reminderCalendarCode') || `Calendar ${property(selected, 'app:reminderCalendarId')}`}</option>}
                  {businessCalendars.filter((calendar) => calendar.latestPublishedVersion).map((calendar) => (
                    <option value={calendar.id} key={calendar.id}>{calendar.code} — {calendar.name}</option>
                  ))}
                </select>
              </label>
              <div className="form-grid reminder-delay-grid">
                <label>Business days<input type="number" min="1" max="10000" value={property(selected, 'app:reminderBusinessDays')} readOnly={readOnly} onChange={(event) => update({ 'app:reminderBusinessDays': event.target.value })} /></label>
                <label>Local send time<input type="time" value={property(selected, 'app:reminderLocalTime')} readOnly={readOnly} onChange={(event) => update({ 'app:reminderLocalTime': event.target.value })} /></label>
              </div>
              <label><input type="checkbox" checked={property(selected, 'app:reminderTesting') === 'true'} disabled={readOnly}
                onChange={event => update({ 'app:reminderTesting': event.target.checked ? 'true' : undefined })} />Testing mode</label>
              {property(selected, 'app:reminderTesting') === 'true' && <>
                <label>Delay in seconds<input type="number" min="1" max="86400" value={property(selected, 'app:reminderDelaySeconds')} readOnly={readOnly}
                  onChange={event => update({ 'app:reminderDelaySeconds': event.target.value })} /></label>
                <p className="help">For testing environments only. Seconds take priority when supplied; otherwise business days apply. Seconds ignore the calendar and local send time. Maximum total test duration: 86400 seconds.</p>
              </>}
              <label>Reminder schedule<select disabled={readOnly} value={property(selected, 'app:reminderMaxCount') ? 'RECURRING' : 'ONCE'} onChange={(event) => update(event.target.value === 'ONCE'
                ? { 'app:reminderMaxCount': undefined, 'app:reminderRepeatDays': undefined, 'app:reminderEndAction': undefined, 'app:reminderFinalDays': undefined }
                : { 'app:reminderMaxCount': '3', 'app:reminderRepeatDays': '1', 'app:reminderEndAction': 'REJECT', 'app:reminderFinalDays': '1' })}>
                <option value="ONCE">One reminder</option><option value="RECURRING">Recurring reminders with deadline</option>
              </select></label>
              {property(selected, 'app:reminderMaxCount') && <>
                <label>Repeat every (business days)<input type="number" min="1" max="10000" readOnly={readOnly} value={property(selected, 'app:reminderRepeatDays')} onChange={(event) => update({ 'app:reminderRepeatDays': event.target.value })} /></label>
                {property(selected, 'app:reminderTesting') === 'true' && <label>Repeat interval in seconds<input type="number" min="1" max="86400" readOnly={readOnly} value={property(selected, 'app:reminderRepeatSeconds')} onChange={event => update({ 'app:reminderRepeatSeconds': event.target.value })} /></label>}
                <label>Maximum regular reminders<input type="number" min="1" max="100" readOnly={readOnly} value={property(selected, 'app:reminderMaxCount')} onChange={(event) => update({ 'app:reminderMaxCount': event.target.value })} /></label>
                <label>After the last reminder<select disabled={readOnly} value={property(selected, 'app:reminderEndAction')} onChange={(event) => update({ 'app:reminderEndAction': event.target.value })}>
                  <option value="REJECT">Reject at the next interval</option><option value="FINAL_THEN_REJECT">Send a final reminder, then reject</option>
                </select></label>
                {property(selected, 'app:reminderEndAction') === 'FINAL_THEN_REJECT' && <><label>Final reminder grace (business days)<input type="number" min="1" max="10000" readOnly={readOnly} value={property(selected, 'app:reminderFinalDays')} onChange={(event) => update({ 'app:reminderFinalDays': event.target.value })} /></label>
                  {property(selected, 'app:reminderTesting') === 'true' && <label>Final grace in seconds<input type="number" min="1" max="86400" readOnly={readOnly} value={property(selected, 'app:reminderFinalSeconds')} onChange={event => update({ 'app:reminderFinalSeconds': event.target.value })} /></label>}
                  <label>Final reminder template<select disabled={readOnly} value={property(selected, 'app:reminderFinalTemplateKey')} onChange={(event) => {
                    const version = notificationTemplateVersions.filter((item) => item.key === event.target.value).sort((a, b) => b.version - a.version)[0]
                    update({ 'app:reminderFinalTemplateKey': event.target.value || undefined, 'app:reminderFinalTemplateVersion': version ? String(version.version) : undefined })
                  }}><option value="">Use regular reminder template</option>{notificationTemplates.map((item) => <option value={item.key} key={item.key}>{item.key}</option>)}</select></label>
                  {property(selected, 'app:reminderFinalTemplateKey') && <label>Final template version<select disabled={readOnly} value={property(selected, 'app:reminderFinalTemplateVersion')} onChange={(event) => update({ 'app:reminderFinalTemplateVersion': event.target.value })}>
                    <option value="">Select version</option>{notificationTemplateVersions.filter((item) => item.key === property(selected, 'app:reminderFinalTemplateKey')).map((item) => <option value={item.version} key={item.version}>Version {item.version}</option>)}
                  </select></label>}
                </>}
                <p className="help">The first reminder uses Business days above. At one repeat interval after the last regular reminder, reject or send the final reminder using the selected template. Its grace period ends in automatic rejection of the whole workflow. Completing the task cancels every remaining timer.</p>
              </>}
              {notificationFields()}
              <p className="help">The calendar version is resolved when the task starts and retained with the calculated reminder date. Later calendar changes do not move an already scheduled reminder.</p>
            </div>
          )}

          {type === 'bpmn:CallActivity' && (
            <>
              <label>
                <span>Reusable workflow</span>
                <select value={workflowId} onChange={(event) => selectWorkflow(event.target.value)} disabled={readOnly}>
                  <option value="">Select a published reusable workflow</option>
                  {[...new Map(reusableVersions.map((version) => [version.workflowDefinitionId, version])).values()].map((workflow) => (
                    <option value={workflow.workflowDefinitionId} key={workflow.workflowDefinitionId}>{workflow.workflowName}</option>
                  ))}
                </select>
              </label>
              <label>
                <span>Published version</span>
                <select
                  value={property(selected, 'app:reusableWorkflowVersion')}
                  onChange={(event) => update({ 'app:reusableWorkflowVersion': event.target.value, 'app:elementOverrides': undefined })}
                  disabled={readOnly || !workflowId}
                >
                  <option value="">Select version</option>
                  {versions.map((version) => <option value={version.version} key={version.version}>Version {version.version}</option>)}
                </select>
              </label>
              <MappingEditor
                title="Input mapping"
                sourceLabel="Parent"
                targetLabel="Child"
                mappings={parseMappings(selected.businessObject.get('app:inputMappings'))}
                onChange={(mappings) => updateMappings('inputMappings', mappings)}
                readOnly={readOnly}
              />
              <MappingEditor
                title="Output mapping"
                sourceLabel="Child"
                targetLabel="Parent"
                mappings={parseMappings(selected.businessObject.get('app:outputMappings'))}
                onChange={(mappings) => updateMappings('outputMappings', mappings)}
                readOnly={readOnly}
              />
              <p className="help">Business key is inherited. Only explicit variables cross this process boundary. Pass the selected user ID, name and email into a reusable child when it assigns work or sends notifications.</p>
              <ReusableOverridesEditor workflowId={workflowId} version={property(selected, 'app:reusableWorkflowVersion')}
                overrides={parseOverrides(selected.businessObject.get('app:elementOverrides'))} readOnly={readOnly}
                onChange={values => update({ 'app:elementOverrides': JSON.stringify(values) })} />
            </>
          )}

          {type === 'bpmn:SequenceFlow' && (
            <label>
              <span>Condition expression</span>
              <input placeholder="${approved == true}" value={expressionBody(selected)} readOnly={readOnly} onChange={(event) => updateConditionExpression(event.target.value)} />
            </label>
          )}
        </>
      )}
    </aside>
  )
}

function friendlyType(type: string, action?: string) {
  if (type === 'bpmn:BoundaryEvent' && action === 'SEND_REMINDER') return 'Reminder notification'
  return ({
    'bpmn:ServiceTask': 'Internal activity',
    'bpmn:BusinessRuleTask': 'Business rule task',
    'bpmn:CallActivity': 'Reusable flow',
    'bpmn:UserTask': 'User task',
    'bpmn:SequenceFlow': 'Sequence flow',
  } as Record<string, string>)[type] ?? type.replace('bpmn:', '')
}
