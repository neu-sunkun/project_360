import { useEffect, useState } from 'react'
import { Link, useParams } from 'react-router-dom'
import { api } from '../../../../flowable-shared-components/src/api/client'
import type { DefinitionAuditEvent, WorkflowDetail, WorkflowVersion } from '../../../../flowable-shared-components/src/api/types'
import { DefinitionAuditTimeline } from '../../../../flowable-shared-components/src/components/DefinitionAuditTimeline'
import { WorkflowBackLink } from '../components/WorkflowBackLink'

export function VersionsPage() {
  const { id = '' } = useParams()
  const [detail, setDetail] = useState<WorkflowDetail | null>(null)
  const [versions, setVersions] = useState<WorkflowVersion[]>([])
  const [auditEvents, setAuditEvents] = useState<DefinitionAuditEvent[]>([])
  const [auditPage, setAuditPage] = useState(0)
  const [auditLast, setAuditLast] = useState(true)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')

  useEffect(() => {
    Promise.all([api.getWorkflow(id), api.versions(id), api.workflowAudit(id)])
      .then(([workflow, items, audit]) => {
        setDetail(workflow); setVersions([...items].sort((a, b) => b.version - a.version)); setAuditEvents(audit.items)
        setAuditPage(audit.page); setAuditLast(audit.last)
      })
      .catch((reason: Error) => setError(reason.message))
  }, [id])

  async function loadOlderAudit() {
    if (auditLast || busy) return false
    setBusy(true); setError('')
    try {
      const audit = await api.workflowAudit(id, auditPage + 1)
      setAuditEvents((current) => [...current, ...audit.items])
      setAuditPage(audit.page); setAuditLast(audit.last)
      return true
    } catch (reason) {
      setError(reason instanceof Error ? reason.message : 'Could not load older workflow audit events')
      return false
    } finally { setBusy(false) }
  }

  return <main className="page responsive-page workflow-versions-page">
    <WorkflowBackLink to="/workflow/workflows" className="back-link">← Workflows</WorkflowBackLink>
    <div className="page-heading">
      <div>
        <div className="eyebrow">Immutable history</div>
        <h1>{detail?.definition.name ?? 'Workflow versions'}</h1>
      </div><Link className="primary-button" to={`/workflow/workflows/${id}/edit`}>Open designer</Link>
    </div>
    {error && <div className="alert error">{error}</div>}
    <div className="workflow-versions-scroll card" role="region" aria-label="Scrollable workflow versions" tabIndex={0}>
      <table className="definition-versions-table" aria-label="Workflow versions">
        <thead><tr><th scope="col">Version</th><th scope="col">Status</th><th scope="col">Created</th><th scope="col">Published</th><th scope="col">Flowable definition</th><th scope="col">Actions</th></tr></thead>
        <tbody>{versions.map(version => <tr key={version.id}>
          <th scope="row">Version {version.version}</th>
          <td><span className={`badge ${version.status.toLowerCase()}`}>{version.status}</span></td>
          <td>{new Date(version.createdAt).toLocaleString()}</td>
          <td>{version.publishedAt ? new Date(version.publishedAt).toLocaleString() : 'Not published'}</td>
          <td><code>{version.flowableProcessDefinitionId ?? '—'}</code></td>
          <td>{version.status === 'PUBLISHED'
            ? <Link to={`/workflow/workflows/${id}/versions/${version.version}`}>View read-only</Link>
            : <Link to={`/workflow/workflows/${id}/edit`}>Open draft</Link>}</td>
        </tr>)}</tbody>
      </table>
      {detail && versions.length === 0 && <p className="empty-state">No workflow versions available.</p>}
    </div>
    <DefinitionAuditTimeline key={id} previewCount={3} events={auditEvents} last={auditLast} busy={busy} onLoadOlder={loadOlderAudit} />
  </main>
}
