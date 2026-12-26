import { useEffect, useRef, useState } from 'react'
import { api } from '../api/client'
import type { ExecutionSummary } from '../api/types'

export function ExecutionRestartDialog({ item, onClose, onRecovered }: {
  item: ExecutionSummary; onClose(): void; onRecovered(message: string): void
}) {
  const [variables, setVariables] = useState('{}')
  const [legacyConfirmed, setLegacyConfirmed] = useState(false)
  const [caseId, setCaseId] = useState('')
  const [error, setError] = useState('')
  const [busy, setBusy] = useState(false)
  const dialog = useRef<HTMLElement>(null)
  const isStart = item.recoveryAction === 'START' || item.recoveryAction === 'LEGACY_START'
  useEffect(() => {
    const root = dialog.current?.getRootNode() as Document | ShadowRoot | undefined
    const previous = root?.activeElement as HTMLElement | null
    dialog.current?.focus()
    return () => previous?.focus()
  }, [])

  async function restart(event: React.FormEvent) {
    event.preventDefault()
    setError('')
    if (!item.failureId) return
    let inputs: Record<string, unknown> = {}
    if (isStart && !caseId) {
      try {
        const parsed: unknown = JSON.parse(variables)
        if (!parsed || typeof parsed !== 'object' || Array.isArray(parsed)) throw new Error()
        inputs = parsed as Record<string, unknown>
      } catch { setError('Enter workflow variables as a JSON object.'); return }
    }
    setBusy(true)
    try {
      if (item.recoveryAction === 'CASE_START' || caseId) {
        const id = Number(caseId || item.originReference)
        if (!Number.isSafeInteger(id) || id <= 0) throw new Error('Enter the owning case ID.')
        const result = await api.retryCaseWorkflow(id, item.failureId)
        if (!result.workflow.workflowInstanceId) throw new Error(result.workflow.lastError || 'The case workflow could not restart.')
        onRecovered('Case workflow restarted. Its case reference and workflow association were retained.')
      } else {
        await api.restartExecution(item.failureId, inputs, legacyConfirmed)
        onRecovered(item.recoveryAction === 'JOB' ? 'The failed job was queued for retry in the existing execution.' : 'Workflow restarted on its original published version.')
      }
    } catch (reason) { setError(reason instanceof Error ? reason.message : 'Could not restart the workflow') }
    finally { setBusy(false) }
  }

  return <div className="modal-backdrop"><section className="modal" role="dialog" aria-modal="true" aria-label="Restart failed execution"
    ref={dialog} tabIndex={-1} onKeyDown={(event) => {
      if (event.key === 'Escape' && !busy) onClose()
      if (event.key !== 'Tab') return
      const controls = Array.from(dialog.current?.querySelectorAll<HTMLElement>('button:not(:disabled), input:not(:disabled), textarea:not(:disabled), a[href]') ?? [])
      const first = controls[0], last = controls[controls.length - 1]
      const active = (dialog.current?.getRootNode() as Document | ShadowRoot)?.activeElement
      if (event.shiftKey && (active === first || active === dialog.current)) { event.preventDefault(); last?.focus() }
      else if (!event.shiftKey && (active === last || active === dialog.current)) { event.preventDefault(); first?.focus() }
    }}>
    <h2>Restart failed execution</h2>
    <p><strong>{item.workflowName}</strong> · Version {item.workflowVersion}</p>
    {item.failureMessage && <p role="status">{item.failureMessage}</p>}
    <form onSubmit={(event) => void restart(event)}>
      {item.recoveryAction === 'JOB' && <p>Resume the failed step in this execution. Existing tasks, variables and case links are retained. Fix the cause before retrying.</p>}
      {item.recoveryAction === 'CASE_START' && <p>Retry through Case API using the saved case data and the failed workflow version.</p>}
      {item.recoveryAction === 'CASE_START' && !item.originReference && <label>Owning case ID<input inputMode="numeric" value={caseId} onChange={(event) => setCaseId(event.target.value)} disabled={busy} /></label>}
      {item.recoveryAction === 'LEGACY_START' && <>
        <p>This older failure has no recorded origin. For a case, enter its internal case ID. For a test or API start, confirm below and supply the starting variables.</p>
        <label>Owning case ID (if this was a case)<input inputMode="numeric" value={caseId} onChange={(event) => setCaseId(event.target.value)} disabled={busy} /></label>
        {!caseId && <label><input type="checkbox" checked={legacyConfirmed} onChange={(event) => setLegacyConfirmed(event.target.checked)} disabled={busy} />I confirm this was a test or API start</label>}
      </>}
      {isStart && !caseId && <><p>A new execution starts from the beginning on version {item.workflowVersion}. Enter the corrected starting variables; failure history does not retain submitted data.</p>
        <label>Workflow variables (JSON)<textarea rows={7} value={variables} onChange={(event) => setVariables(event.target.value)} disabled={busy} /></label></>}
      {error && <div role="alert" className="alert error">{error}</div>}
      <div className="modal-actions"><button type="button" onClick={onClose} disabled={busy}>Cancel</button>
        <button type="submit" className="primary-button" disabled={busy || (item.recoveryAction === 'LEGACY_START' && !caseId && !legacyConfirmed)}>{busy ? 'Restarting…' : item.recoveryAction === 'JOB' ? 'Resume failed step' : 'Restart workflow'}</button></div>
    </form>
  </section></div>
}
