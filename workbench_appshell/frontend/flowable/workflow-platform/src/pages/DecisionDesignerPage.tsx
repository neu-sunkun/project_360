import { useCallback, useEffect, useRef, useState } from 'react'
import { Link, useNavigate, useParams } from 'react-router-dom'
import { api } from '../../../../flowable-shared-components/src/api/client'
import type { DecisionDetail, DecisionVersion } from '../../../../flowable-shared-components/src/api/types'
import { DmnEditor, type DmnEditorHandle } from '../../../../flowable-shared-components/src/components/DmnEditor'
import { DmnReadOnlyViewer } from '../../../../flowable-shared-components/src/components/DmnReadOnlyViewer'

export function DecisionDesignerPage() {
  const { id = '' } = useParams(); const navigate = useNavigate(); const editor = useRef<DmnEditorHandle>(null)
  const [detail, setDetail] = useState<DecisionDetail | null>(null); const [draft, setDraft] = useState<DecisionVersion | null>(null)
  const [published, setPublished] = useState<DecisionVersion | null>(null)
  const [message, setMessage] = useState(''); const [error, setError] = useState(''); const [issues, setIssues] = useState<string[]>([]); const [busy, setBusy] = useState(false)
  const onEditorError = useCallback((value: string) => setError(value), [])
  useEffect(() => {
    Promise.all([api.getDecision(id), api.decisionVersions(id)])
      .then(([result, versions]) => {
        setDetail(result)
        setDraft(result.draft ?? null)
        setPublished(versions
          .filter((version) => version.status === 'PUBLISHED')
          .sort((left, right) => right.version - left.version)[0] ?? null)
      })
      .catch((reason: Error) => setError(reason.message))
  }, [id])
  async function xml() { if (!editor.current) throw new Error('The DMN designer is not ready'); return editor.current.saveXml() }
  async function save(show = true) { if (!draft) throw new Error('No editable draft'); const saved = await api.saveDecisionDraft(id, await xml(), draft.lockVersion); setDraft(saved); setIssues([]); if (show) setMessage(`Draft version ${saved.version} saved`) }
  async function run(action: () => Promise<void>) { setBusy(true); setError(''); setMessage(''); try { await action() } catch (reason) { setError(reason instanceof Error ? reason.message : 'Operation failed') } finally { setBusy(false) } }
  async function validate() { await save(false); const result = await api.validateDecision(id); setIssues(result.issues); setMessage(result.valid ? 'Flowable DMN validation passed' : 'Resolve validation issues') }
  async function publish() { await save(false); const result = await api.publishDecision(id); setMessage(`Published immutable decision version ${result.version}`); setDraft(null); setTimeout(() => navigate(`/workflow/decisions/${id}/versions`), 700) }
  async function createDraft() { const created = await api.createDecisionDraft(id); setDraft(created); setIssues([]); setMessage(`Editing draft version ${created.version}; published versions remain unchanged until you publish`) }
  if (!detail) return <main className="page"><div className="loading">Loading decision…</div>{error && <div className="alert error">{error}</div>}</main>
  return <main className="designer-page">
    <header className="designer-header"><div><Link to="/workflow/decisions" className="back-link">← Decisions</Link><div className="designer-title"><h1>{detail.definition.name}</h1>{published && <span>Published {published.version}</span>}{draft && <span>Draft {draft.version}</span>}</div></div>
      <div className="toolbar">{draft && <><button onClick={() => run(async () => save())} disabled={busy}>Save draft</button><button onClick={() => run(validate)} disabled={busy}>Validate</button><button className="primary-button" onClick={() => run(publish)} disabled={busy}>Publish</button></>}</div></header>
    {message && <div className="alert success">{message}</div>}{error && <div className="alert error">{error}</div>}
    {issues.length > 0 && <div className="validation-drawer"><strong>DMN validation</strong><ul>{issues.map((issue) => <li key={issue}>{issue}</li>)}</ul></div>}
    {draft ? <DmnEditor key={draft.id} ref={editor} xml={draft.dmnXml} onError={onEditorError} /> : published ? (
      <section className="dmn-readonly-shell">
        <div className="readonly-banner">
          <div><strong>Viewing published version {published.version}</strong><span>Inspect the current Decision Table without changing it. Edit creates a versioned working copy automatically.</span></div>
          <button className="primary-button" onClick={() => run(createDraft)} disabled={busy}>Edit decision</button>
        </div>
        <DmnReadOnlyViewer key={published.id} xml={published.dmnXml} onError={onEditorError} />
      </section>
    ) : <div className="empty-state large"><h2>No decision version</h2><p>No draft or published version is available.</p></div>}
  </main>
}
