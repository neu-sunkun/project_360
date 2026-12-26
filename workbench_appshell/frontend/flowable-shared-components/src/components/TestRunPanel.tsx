import { useState } from 'react'
import { api, authoringApi } from '../api/client'

interface SharedProps {
  onCancel(): void
  onStarted(processInstanceId: string): void
}
type Props = SharedProps & ({ workflowKey: string; workflowVersion: number; draft?: never } | {
  draft: { definitionId: string; id: string; revision: number; contentSha256: string }; workflowKey?: never; workflowVersion?: never
})

export function TestRunPanel({ workflowKey, workflowVersion, draft, onCancel, onStarted }: Props) {
  const [businessKey, setBusinessKey] = useState('')
  const [variablesJson, setVariablesJson] = useState('{}')
  const [error, setError] = useState('')
  const [busy, setBusy] = useState(false)

  async function submit(event: React.FormEvent) {
    event.preventDefault()
    setError('')
    let variables: Record<string, unknown>
    try {
      const parsed: unknown = JSON.parse(variablesJson)
      if (!parsed || Array.isArray(parsed) || typeof parsed !== 'object') {
        throw new Error('Variables must be a JSON object')
      }
      variables = parsed as Record<string, unknown>
    } catch (reason) {
      setError(reason instanceof Error ? reason.message : 'Variables must be valid JSON')
      return
    }

    setBusy(true)
    try {
      const started = draft ? await authoringApi.testDraft(draft.definitionId, draft.id, draft.revision, draft.contentSha256, businessKey.trim() || undefined, variables) : await api.startProcess({
        workflowKey,
        workflowVersion,
        businessKey: businessKey.trim() || undefined,
        variables,
        origin: 'TEST',
        originReference: businessKey.trim() || undefined,
      })
      onStarted(started.processInstanceId)
    } catch (reason) {
      setError(reason instanceof Error ? reason.message : 'Test run failed')
    } finally {
      setBusy(false)
    }
  }

  return <form className="test-run-panel" onSubmit={submit}>
    <div><strong>{draft ? `Test submitted draft R${draft.revision}` : `Test published version ${workflowVersion}`}</strong><span>{draft ? 'Starts a real test execution of this exact saved revision. Published workflows remain unchanged.' : 'This starts a real Flowable process instance using the published workflow.'}</span></div>
    <label>Business key<input disabled={busy} value={businessKey} onChange={(event) => setBusinessKey(event.target.value)} placeholder="TEST-001 (optional)" /></label>
    <label>Workflow variables (JSON)<textarea disabled={busy} rows={5} value={variablesJson} onChange={(event) => setVariablesJson(event.target.value)} spellCheck={false} /></label>
    {error && <div className="inline-error">{error}</div>}
    <div className="test-run-actions"><button type="button" disabled={busy} onClick={onCancel}>Cancel</button><button type="submit" className="primary-button" disabled={busy}>{busy ? 'Starting…' : 'Start test run'}</button></div>
  </form>
}
