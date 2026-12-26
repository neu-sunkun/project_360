import { useId, useRef, useState } from 'react'
import type { ExecutionTimelineEvent, PageResponse } from '../api/types'
import { readableLabel, workflowDisplayName, timelinePresentation, type TimelineSteps } from './timelinePresentation'

import { DirectoryUserName, DirectoryUserText } from './DirectoryUserName'
import { useHistoryOverflow } from './useHistoryOverflow'

interface Props {
  page?: PageResponse<ExecutionTimelineEvent>
  steps?: TimelineSteps
  loading: boolean
  onLoadMore: () => Promise<boolean>
}

export function ExecutionTimeline({ page, steps = {}, loading, onLoadMore }: Props) {
  const [visibleCount, setVisibleCount] = useState(3)
  const [expanding, setExpanding] = useState(false)
  const pending = useRef(false)
  const start = useRef<HTMLDivElement>(null)
  const timelineId = useId()
  const showTop = useHistoryOverflow(start, visibleCount > 3)
  if (loading && !page) return <p className="muted">Loading execution timeline…</p>
  if (!page || page.items.length === 0) return <p className="muted">No execution events have been recorded.</p>

  const visibleEvents = page.items.slice(0, visibleCount)
  const canExpand = visibleCount < page.items.length || !page.last
  const expanded = visibleCount > 3
  async function showMore() {
    if (loading || pending.current || !page) return
    pending.current = true
    setExpanding(true)
    try {
      const nextCount = visibleCount === 3 ? 10 : visibleCount + 10
      if (nextCount > page.items.length && !page.last && !(await onLoadMore())) return
      setVisibleCount(nextCount)
    } finally {
      pending.current = false
      setExpanding(false)
    }
  }

  return <div ref={start} id={timelineId} tabIndex={-1} className="execution-history-list" aria-label="Execution timeline">
    {visibleEvents.map((event) => {
      const presentation = timelinePresentation(event, steps)
      return <article className="execution-history-entry" key={event.id}>
        <div className="execution-history-marker" aria-hidden="true" />
        <div>
          <div className="execution-history-entry-heading">
            <strong>{presentation.title}</strong>
            <span className={`badge execution-kind-${event.kind.toLowerCase()}`}>
              {event.kind === 'AUDIT' ? 'Recorded action' : event.kind === 'ACTIVITY' ? 'Workflow step' : 'Workflow issue'}
            </span>
          </div>
          <p className="execution-timeline-description"><DirectoryUserText text={presentation.description} /></p>
          <p className="muted execution-history-meta">
            <time dateTime={event.occurredAt}>{new Date(event.occurredAt).toLocaleString()}</time>
            {event.actor && <> · Recorded by <DirectoryUserName id={event.actor} /></>}
            {event.outcome && <> · {readableLabel(event.outcome)}</>}
          </p>
          <dl className="execution-history-details">
            {event.workflowKey && <><dt>Workflow</dt><dd>{workflowDisplayName(event.workflowKey)}{event.workflowVersion != null ? ` · Version ${event.workflowVersion}` : ''}</dd></>}
            {typeof event.details?.assignee === 'string' && event.details.assignee && <><dt>Assigned to</dt><dd><DirectoryUserName id={event.details.assignee} /></dd></>}
            {event.durationMillis != null && <><dt>Duration</dt><dd>{formatDuration(event.durationMillis)}</dd></>}
          </dl>
          <details className="execution-timeline-technical">
            <summary>Technical details</summary>
            <dl className="execution-history-details">
              <dt>Event code</dt><dd><code>{event.eventType}</code></dd>
              <dt>Original event</dt><dd><DirectoryUserText text={event.summary} /></dd>
              {event.workflowKey && <><dt>Workflow key</dt><dd><code>{event.workflowKey}</code></dd></>}
              {event.processInstanceId && <><dt>Process ID</dt><dd><code>{event.processInstanceId}</code></dd></>}
              {event.activityId && <><dt>Activity ID</dt><dd><code>{event.activityId}</code></dd></>}
              {event.taskId && <><dt>Task ID</dt><dd><code>{event.taskId}</code></dd></>}
              {event.traceId && <><dt>Trace ID</dt><dd><code>{event.traceId}</code></dd></>}
            </dl>
          </details>
        </div>
      </article>
    })}
    {(canExpand || expanded) && <div className="execution-timeline-controls">
      {canExpand && <button type="button" aria-controls={timelineId} aria-expanded={expanded}
        onClick={() => void showMore()} disabled={loading || expanding}>
        {loading || expanding ? 'Loading…' : 'Show more events'}
      </button>}
      {showTop && <a href={`#${timelineId}`} onClick={(event) => {
        event.preventDefault()
        start.current?.scrollIntoView({ block: 'start' })
        start.current?.focus({ preventScroll: true })
      }}>Move to top</a>}
    </div>}
  </div>
}

function formatDuration(milliseconds: number) {
  if (milliseconds < 1000) return `${milliseconds} ms`
  if (milliseconds < 60000) return `${Math.round(milliseconds / 1000)} sec`
  return `${Math.round(milliseconds / 60000)} min`
}
