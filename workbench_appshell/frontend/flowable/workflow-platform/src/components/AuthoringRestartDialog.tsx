import { useEffect, useRef } from 'react'

export function AuthoringRestartDialog({ version, pending, error, onConfirm, onCancel }: {
  version: number
  pending: boolean
  error: string
  onConfirm(): void
  onCancel(): void
}) {
  const dialog = useRef<HTMLDialogElement>(null)
  useEffect(() => {
    const element = dialog.current!
    element.showModal()
    return () => element.close()
  }, [])
  return <dialog ref={dialog} className="authoring-reason-dialog" aria-labelledby="authoring-restart-title"
    aria-describedby="authoring-restart-description" onCancel={event => { event.preventDefault();if (!pending) onCancel() }}>
    <form onSubmit={event => { event.preventDefault();if (!pending) onConfirm() }}>
      <h2 id="authoring-restart-title">Start from latest published version?</h2>
      <p id="authoring-restart-description">This replaces your current draft content with published V{version}. Your previous saved revisions remain in read-only draft history. Unsaved edits will be lost. You will need to manually reapply any changes you still want.</p>
      {error && <p role="alert">{error}</p>}
      <div className="toolbar"><button autoFocus type="button" disabled={pending} onClick={onCancel}>Cancel</button>
        <button type="submit" className="primary-button" disabled={pending}>{pending ? 'Processing…' : 'Start from latest published version'}</button></div>
    </form>
  </dialog>
}
