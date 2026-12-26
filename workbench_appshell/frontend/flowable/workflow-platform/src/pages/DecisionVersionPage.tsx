import { DirectoryUserName } from '../../../../flowable-shared-components/src/components/DirectoryUserName'
import { useCallback, useEffect, useState } from 'react'
import { Link, useParams, useSearchParams } from 'react-router-dom'
import { api } from '../../../../flowable-shared-components/src/api/client'
import type { DecisionDetail, DecisionVersion } from '../../../../flowable-shared-components/src/api/types'
import { DmnReadOnlyViewer } from '../../../../flowable-shared-components/src/components/DmnReadOnlyViewer'
import { PublishedXmlExport } from '../components/PublishedXmlExport'
import { WorkflowBackLink } from '../components/WorkflowBackLink'
import { workflowPlatformRuntime } from '../../../../flowable-shared-components/src/platform/runtime'

export function DecisionVersionPage() {
  const roles = workflowPlatformRuntime().roles
  const { id = '', version = '' } = useParams()
  const versionNumber = Number(version)
  const [search] = useSearchParams()
  const fromDecisions = search.get('from') === 'decisions'
  const [detail, setDetail] = useState<DecisionDetail>()
  const [item, setItem] = useState<DecisionVersion>()
  const [error, setError] = useState('')
  const onViewerError = useCallback((message: string) => setError(message), [])

  useEffect(() => {
    if (!Number.isInteger(versionNumber) || versionNumber < 1) { setError('Invalid decision version'); return }
    Promise.all([api.getDecision(id), api.decisionVersion(id, versionNumber)])
      .then(([decision, selected]) => {
        if (selected.status !== 'PUBLISHED') throw new Error('Only published decision versions can be viewed as historical snapshots')
        setDetail(decision); setItem(selected)
      })
      .catch((reason: Error) => setError(reason.message))
  }, [id, versionNumber])

  if (!detail || !item) return <main className="page"><div className="loading">Loading decision version…</div>{error && <div className="alert error">{error}</div>}</main>

  return <main className="designer-page">
    <header className="designer-header">
      <div><WorkflowBackLink to={fromDecisions ? '/workflow/decisions' : `/workflow/decisions/${id}/versions`} className="back-link">{fromDecisions ? '← Decisions' : '← Version history'}</WorkflowBackLink><div className="designer-title"><h1>{detail.definition.name}</h1><span className="badge published">Published {item.version}</span></div></div>
      <div className="toolbar">{roles.includes('decision-editor') && <Link className="primary-button" to={`/workflow/decisions/${id}/edit`}>Edit</Link>}<PublishedXmlExport kind="DECISION" id={id} version={item.version} /></div>
    </header>
    {error && <div className="alert error">{error}</div>}
    <section className="dmn-readonly-shell">
      <div className="readonly-banner"><div><strong>Historical decision version {item.version}</strong><span>This immutable Decision Table snapshot is read-only. Editing the current decision creates or opens a separate draft.</span></div><span className="readonly-version-date">Published {item.publishedAt ? new Date(item.publishedAt).toLocaleString() : '—'} by <DirectoryUserName id={item.publishedBy || 'unknown'} /></span></div>
      <DmnReadOnlyViewer key={item.id} xml={item.dmnXml} onError={onViewerError} />
    </section>
  </main>
}
