import { useEffect, useRef, useState } from 'react'

export interface AuthoringReasonAction {
  title: string
  label: string
  confirm: string
  action(reason: string): Promise<void>
}

export function AuthoringReasonDialog({ action, pending, error, onConfirm, onCancel }: {
  action: AuthoringReasonAction
  pending: boolean
  error: string
  onConfirm(reason: string): void
  onCancel(): void
}) {
  const dialog = useRef<HTMLDialogElement>(null)
  const [reason, setReason] = useState('')
  const [invalid, setInvalid] = useState(false)
  useEffect(() => {
    const element = dialog.current!
    element.showModal()
    return () => element.close()
  }, [])
  return <dialog ref={dialog} className="authoring-reason-dialog" aria-labelledby="authoring-reason-title"
    onCancel={event => { event.preventDefault();if (!pending) onCancel() }}>
    <form onSubmit={event => {
      event.preventDefault()
      if (pending) return
      if (!reason.trim()) { setInvalid(true);return }
      onConfirm(reason.trim())
    }}>
      <h2 id="authoring-reason-title">{action.title}</h2>
      <label htmlFor="authoring-action-reason">{action.label}</label>
      <textarea id="authoring-action-reason" autoFocus required maxLength={500} value={reason} disabled={pending}
        aria-describedby="authoring-action-reason-help" aria-invalid={invalid || undefined}
        onChange={event => { setReason(event.target.value);setInvalid(false) }} />
      <small id="authoring-action-reason-help">Required. Recorded in the audit history. Maximum 500 characters.</small>
      {invalid && <p role="alert">Enter a reason before continuing.</p>}
      {error && <p role="alert">{error}</p>}
      <div className="toolbar"><button type="button" disabled={pending} onClick={onCancel}>Cancel</button>
        <button type="submit" className="primary-button" disabled={pending || !reason.trim()}>{pending ? 'Processing…' : action.confirm}</button></div>
    </form>
  </dialog>
}
