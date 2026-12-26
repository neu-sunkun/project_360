import { useEffect, useState } from 'react'
import { Link, useParams } from 'react-router-dom'
import { api } from '../../../../flowable-shared-components/src/api/client'
import type { DecisionDetail, DecisionVersion, DefinitionAuditEvent } from '../../../../flowable-shared-components/src/api/types'
import { DefinitionAuditTimeline } from '../../../../flowable-shared-components/src/components/DefinitionAuditTimeline'
import { WorkflowBackLink } from '../components/WorkflowBackLink'

export function DecisionVersionsPage() {
  const { id = '' } = useParams(); const [detail, setDetail] = useState<DecisionDetail | null>(null); const [versions, setVersions] = useState<DecisionVersion[]>([])
  const [auditEvents, setAuditEvents] = useState<DefinitionAuditEvent[]>([]); const [auditPage, setAuditPage] = useState(0); const [auditLast, setAuditLast] = useState(true)
  const [busy, setBusy] = useState(false); const [error, setError] = useState('')
  useEffect(() => { Promise.all([api.getDecision(id), api.decisionVersions(id), api.decisionAudit(id)]).then(([d, v, audit]) => {
    setDetail(d); setVersions([...v].sort((a, b) => b.version - a.version)); setAuditEvents(audit.items); setAuditPage(audit.page); setAuditLast(audit.last)
  }).catch((reason: Error) => setError(reason.message)) }, [id])
  async function loadOlderAudit() {
    if (auditLast || busy) return false
    setBusy(true); setError('')
    try {
      const audit = await api.decisionAudit(id, auditPage + 1)
      setAuditEvents((current) => [...current, ...audit.items]); setAuditPage(audit.page); setAuditLast(audit.last)
      return true
    } catch (reason) { setError(reason instanceof Error ? reason.message : 'Could not load older decision audit events'); return false }
    finally { setBusy(false) }
  }
  return <main className="page responsive-page decision-versions-page"><WorkflowBackLink to="/workflow/decisions" className="back-link">← Decisions</WorkflowBackLink><div className="page-heading"><div><div className="eyebrow">Immutable DMN history</div><h1>{detail?.definition.name ?? 'Decision versions'}</h1></div><Link className="primary-button" to={`/workflow/decisions/${id}/edit`}>Open designer</Link></div>
    {error && <div className="alert error" role="alert">{error}</div>}
    <section aria-labelledby="decision-versions-title">
      <div className="section-heading"><h2 id="decision-versions-title">Versions</h2></div>
      <div className="decision-versions-scroll card" role="region" aria-label="Scrollable decision versions" tabIndex={0}>
        <table className="definition-versions-table" aria-label="Decision versions">
          <thead><tr><th scope="col">Version</th><th scope="col">Status</th><th scope="col">Created</th><th scope="col">Published</th><th scope="col">Flowable decision</th><th scope="col">Actions</th></tr></thead>
          <tbody>{versions.map((version) => <tr key={version.id}>
            <th scope="row">Version {version.version}</th>
            <td><span className={`badge ${version.status.toLowerCase()}`}>{version.status}</span></td>
            <td>{new Date(version.createdAt).toLocaleString()}</td>
            <td>{version.publishedAt ? new Date(version.publishedAt).toLocaleString() : 'Not published'}</td>
            <td><code>{version.flowableDecisionKey ?? '—'}</code></td>
            <td>{version.status === 'PUBLISHED' ? <Link to={`/workflow/decisions/${id}/versions/${version.version}`}>View read-only</Link> : <Link to={`/workflow/decisions/${id}/edit`}>Open draft</Link>}</td>
          </tr>)}</tbody>
        </table>
        {detail && versions.length === 0 && <p className="empty-state">No decision versions available.</p>}
      </div>
    </section>
    <DefinitionAuditTimeline key={id} previewCount={3} events={auditEvents} last={auditLast} busy={busy} onLoadOlder={loadOlderAudit} />
  </main>
}
