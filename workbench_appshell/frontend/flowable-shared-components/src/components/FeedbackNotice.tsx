export function FeedbackNotice({
  type,
  message,
  onDismiss,
}: Readonly<{
  type: 'success' | 'error'
  message: string
  onDismiss: () => void
}>) {
  if (!message) return null
  return <div
    className={`alert ${type} configuration-notice`}
    role={type === 'error' ? 'alert' : 'status'}
    aria-live={type === 'error' ? 'assertive' : 'polite'}
  >
    <span>{message}</span>
    <button type="button" className="text-button" onClick={onDismiss} aria-label={`Dismiss ${type} message`}>Dismiss</button>
  </div>
}
