import { DirectoryUserName } from '../../../../flowable-shared-components/src/components/DirectoryUserName'
import { useCallback, useEffect, useMemo, useState } from 'react'
import { Link, useParams } from 'react-router-dom'
import { WorkflowBackLink } from '../components/WorkflowBackLink'
import { caseConfigurationAuthoring } from '../../../../flowable-shared-components/src/api/structuredAuthoring'
import { StructuredAuthoringPermissions } from '../../../../flowable-shared-components/src/components/StructuredAuthoringWorkspace'
import { api } from '../../../../flowable-shared-components/src/api/client'
import type { ConfigurationAuditEvent, RequestType, WorkflowCatalogItem } from '../../../../flowable-shared-components/src/api/types'
import { FeedbackNotice } from '../../../../flowable-shared-components/src/components/FeedbackNotice'
import './caseConfigurationActions.css'

const today = new Date().toISOString().slice(0, 10)

export function CaseConfigurationDetailPage() {
  const { id } = useParams()
  const requestTypeId = Number(id)
  const [item, setItem] = useState<RequestType>()
  const [workflows, setWorkflows] = useState<WorkflowCatalogItem[]>([])
  const [auditEvents, setAuditEvents] = useState<ConfigurationAuditEvent[]>([])
  const [auditPage, setAuditPage] = useState(0)
  const [auditLast, setAuditLast] = useState(true)
  const [loading, setLoading] = useState(true)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')

  const load = useCallback(async () => {
    if (!Number.isInteger(requestTypeId)) return
    setLoading(true)
    setError('')
    try {
      const [requestType, catalog, history] = await Promise.all([
        api.getRequestType(requestTypeId), api.workflowCatalog(), api.configurationAudit(requestTypeId),
      ])
      setItem(requestType)
      setWorkflows(catalog)
      setAuditEvents(history.items)
      setAuditPage(history.page)
      setAuditLast(history.last)
    } catch (reason) {
      setError(reason instanceof Error ? reason.message : 'Could not load configuration')
    } finally {
      setLoading(false)
    }
  }, [requestTypeId])

  useEffect(() => { void load() }, [load])

  const currentWorkflow = useMemo(() => workflows.find((workflow) => workflow.workflowKey === item?.workflowDefinitionKey), [item, workflows])

  async function loadOlderAudit() {
    if (!item || auditLast) return
    setBusy(true); setError('')
    try {
      const history = await api.configurationAudit(item.id, auditPage + 1)
      setAuditEvents((current) => [...current, ...history.items])
      setAuditPage(history.page); setAuditLast(history.last)
    } catch (reason) {
      setError(reason instanceof Error ? reason.message : 'Could not load older audit entries')
    } finally { setBusy(false) }
  }

  return <main className="page responsive-page configuration-detail-page">
    <div className="configuration-sticky-heading configuration-detail-heading">
      <div>
        <WorkflowBackLink className="back-link" to="/workflow/case-configuration">← Case configuration</WorkflowBackLink>
        <div className="eyebrow">{item?.code || 'Request type configuration'}</div>
        <h1>{item?.name || 'Case configuration'}</h1>
      </div>
      <div className="configuration-entry-actions">
        {item && <StructuredAuthoringPermissions api={caseConfigurationAuthoring}>{access =>
          access?.editor && <Link className="primary-button" to={'/workflow/case-configuration/authoring?code=' + encodeURIComponent(item.code)}>Edit</Link>
        }</StructuredAuthoringPermissions>}
      </div>
    </div>

    <FeedbackNotice type="error" message={error} onDismiss={() => setError('')} />

    <div className="configuration-detail-content">
      {loading && !item && <div className="loading">Loading configuration…</div>}
      {item && <>
        <section className="card configuration-summary-card" aria-labelledby="configuration-summary-title">
          <div><div className="eyebrow">Current configuration</div><h2 id="configuration-summary-title">Routing and numbering</h2><p>{item.description || 'No description provided.'}</p></div>
          <dl>
            <dt>Workflow</dt><dd><strong>{currentWorkflow?.workflowName || item.workflowDefinitionKey}</strong><small>{currentWorkflow ? `V${currentWorkflow.version} · ${currentWorkflow.workflowKey}` : item.workflowDefinitionKey}</small></dd>
            <dt>Current prefix</dt><dd><strong>{currentScheme(item)?.prefix || 'Not effective'}</strong><small>{currentScheme(item) ? `V${currentScheme(item)?.version}` : 'No prefix is effective today'}</small></dd>
            <dt>Status</dt><dd><span className={`badge ${item.active ? 'active' : 'expired'}`}>{item.active ? 'Active' : 'Inactive'}</span></dd>
            <dt>Case data fields</dt><dd style={{ overflowWrap: 'anywhere' }}>
              {item.payloadFields?.join(', ') || 'No case data fields defined'}
            </dd>
          </dl>
        </section>

        <section className="configuration-section" aria-labelledby="prefix-history-title">
          <div className="section-heading"><div><h2 id="prefix-history-title">Prefix versions</h2><p>Historical rows are read-only. Changes create a new effective-dated version and counter series.</p></div></div>
          <div className="workflow-table responsive-data-list prefix-version-table" role="table" aria-label="Prefix version history">
            <div className="table-row table-head" role="row"><span role="columnheader">Version</span><span role="columnheader">Prefix</span><span role="columnheader">Effective period</span><span role="columnheader">Status</span><span role="columnheader">Reason</span></div>
            {item.numberingSchemes.map((version) => {
              const status = schemeStatus(version.effectiveFrom, version.effectiveTo)
              return <div className="table-row" role="row" key={version.id}>
                <span role="cell" data-label="Version"><strong>V{version.version}</strong></span>
                <span role="cell" data-label="Prefix"><strong>{version.prefix}</strong><small>{version.prefix}-YYYYMM-0000001</small></span>
                <span role="cell" data-label="Effective period"><strong>{formatDate(version.effectiveFrom)}</strong><small>to {version.effectiveTo ? formatDate(version.effectiveTo) : 'open ended'}</small></span>
                <span role="cell" data-label="Status"><span className={`badge ${status.toLowerCase()}`}>{status}</span></span>
                <span role="cell" data-label="Reason"><span>{version.changeReason || 'Not provided'}</span></span>
              </div>
            })}
          </div>
        </section>

        <section className="configuration-section" aria-labelledby="audit-timeline-title">
          <div className="section-heading"><div><h2 id="audit-timeline-title">Configuration timeline</h2><p>Newest changes are shown first.</p></div></div>
          <ol className="audit-timeline">
            {auditEvents.map((event) => <AuditTimelineItem key={event.id} event={event} />)}
          </ol>
          {auditEvents.length === 0 && <div className="card empty-state">No configuration audit events recorded.</div>}
          {!auditLast && <button type="button" className="load-older-button" onClick={() => void loadOlderAudit()} disabled={busy}>Load older changes</button>}
        </section>
      </>}
    </div>

  </main>
}

function AuditTimelineItem({ event }: Readonly<{ event: ConfigurationAuditEvent }>) {
  const details = event.details
  const change = describeAuditChange(event.action, details)
  return <li className="card">
    <span className="audit-marker" aria-hidden="true" />
    <div className="audit-event-heading"><strong>{event.summary}</strong><time dateTime={event.changedAt}>{new Date(event.changedAt).toLocaleString()}</time></div>
    <p>{change}</p>
    {details.reason != null && <p><strong>Reason:</strong> {text(details.reason)}</p>}
    <small>Actor: <DirectoryUserName id={event.actor} hideId /></small>
  </li>
}

function describeAuditChange(action: string, details: Record<string, unknown>) {
  if (action === 'VERSION_CREATED') {
    return `${text(details.oldPrefix)} → ${text(details.newPrefix)} · version ${text(details.version)} · effective ${formatDate(text(details.effectiveFrom))}`
  }
  if (action === 'WORKFLOW_ROUTE_CHANGED') return `${text(details.from)} → ${text(details.to)}`
  if (action === 'PAYLOAD_FIELDS_CHANGED') {
    return `${formatPayloadFields(details.previousPayloadFields)} → ${formatPayloadFields(details.newPayloadFields)}`
  }
  return [text(details.code), details.newPrefix == null ? '' : `prefix ${text(details.newPrefix)}`,
    details.version == null ? '' : `version ${text(details.version)}`].filter(Boolean).join(' · ')
}

function formatPayloadFields(value: unknown) {
  return Array.isArray(value) && value.length > 0 ? value.map(String).join(', ') : 'None'
}

function currentScheme(item: RequestType) {
  return item.numberingSchemes.find((version) => schemeStatus(version.effectiveFrom, version.effectiveTo) === 'Active')
}

function schemeStatus(from: string, to?: string) {
  return from > today ? 'Future' : to && to < today ? 'Expired' : 'Active'
}

function formatDate(value: string) {
  if (!/^\d{4}-\d{2}-\d{2}$/.test(value)) return value
  return new Date(`${value}T00:00:00`).toLocaleDateString(undefined, { day: '2-digit', month: 'short', year: 'numeric' })
}

function text(value: unknown) {
  return value == null ? 'Not recorded' : String(value)
}
