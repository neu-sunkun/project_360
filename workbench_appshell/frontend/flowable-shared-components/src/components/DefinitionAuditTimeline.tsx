import { useRef, useState } from 'react'
import type { DefinitionAuditEvent } from '../api/types'
import { useHistoryOverflow } from './useHistoryOverflow'
import { DirectoryUserName, DirectoryUserText } from './DirectoryUserName'

interface Props {
  events: DefinitionAuditEvent[]
  last: boolean
  busy: boolean
  previewCount?: number
  onLoadOlder(): Promise<boolean>
}

export function DefinitionAuditTimeline({ events, last, busy, onLoadOlder, previewCount }: Readonly<Props>) {
  const [visibleCount, setVisibleCount] = useState(previewCount ?? 0)
  const heading = useRef<HTMLHeadingElement>(null)
  const history = useRef<HTMLElement>(null)
  const hasMore = visibleCount < events.length || !last
  const expanded = previewCount != null && visibleCount > previewCount
  const showTop = useHistoryOverflow(history, expanded)
  const visibleEvents = previewCount != null ? events.slice(0, visibleCount) : events
  async function showNext() {
    if (busy) return
    const nextCount = visibleCount + 10
    if (nextCount > events.length && !last && !(await onLoadOlder())) return
    setVisibleCount(nextCount)
  }
  return <section ref={history} className="definition-audit-section" aria-labelledby="definition-audit-title">
    <div className="section-heading"><div><h2 ref={heading} tabIndex={-1} id="definition-audit-title">Definition audit</h2><p>Append-only lifecycle events, newest first. Definition XML is retained in immutable versions, not copied into audit records.</p></div>
    </div>
    <ol id="definition-audit-events" className="audit-timeline">
      {visibleEvents.map((event) => <li className="card" key={event.id}>
        <span className="audit-marker" aria-hidden="true" />
        <div className="audit-event-heading"><strong>{event.summary}</strong><time dateTime={event.occurredAt}>{new Date(event.occurredAt).toLocaleString()}</time></div>
        <p>{event.version == null ? event.action : `${event.action} · version ${event.version}`}</p>
        <dl className="definition-audit-details">
          {Object.entries(event.details).map(([key, value]) => <div key={key}><dt>{label(key)}</dt><dd>{formatValue(key, value)}</dd></div>)}
        </dl>
        <small>Actor: <DirectoryUserName id={event.actor} /></small>
      </li>)}
    </ol>
    {previewCount != null && visibleEvents.length > 0 && (hasMore || expanded) && <div className="definition-audit-controls">
      {hasMore && <button type="button" aria-controls="definition-audit-events" disabled={busy} onClick={() => void showNext()}>{busy ? 'Loading…' : 'Show more'}</button>}
      {showTop && <a href="#definition-audit-title" onClick={event => {
        event.preventDefault()
        heading.current?.scrollIntoView({ block: 'start' })
        heading.current?.focus({ preventScroll: true })
      }}>Move to top</a>}
    </div>}
    {events.length === 0 && <div className="card empty-state">No definition audit events recorded.</div>}
    {!last && previewCount == null && <button type="button" className="load-older-button" onClick={() => void onLoadOlder()} disabled={busy}>{busy ? 'Loading…' : 'Load older changes'}</button>}
  </section>
}

function label(value: string) {
  return value.replace(/([A-Z])/g, ' $1').replace(/^./, (first) => first.toUpperCase())
}

function formatValue(key: string, value: unknown) {
  if (value == null || value === '') return '—'
  const text = typeof value === 'object' ? JSON.stringify(value) : String(value)
  if (key === 'contentSha256') return <code title={text}>{text.slice(0, 16)}…</code>
  return <DirectoryUserText text={text} />
}
