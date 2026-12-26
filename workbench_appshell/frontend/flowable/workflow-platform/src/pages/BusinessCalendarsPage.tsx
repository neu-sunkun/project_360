import { useEffect, useState } from 'react'
import { Link, useNavigate } from 'react-router-dom'
import { api } from '../../../../flowable-shared-components/src/api/client'
import type { BusinessCalendarSummary, Weekday } from '../../../../flowable-shared-components/src/api/types'
import { FeedbackNotice } from '../../../../flowable-shared-components/src/components/FeedbackNotice'

const weekdays: Weekday[] = ['MONDAY', 'TUESDAY', 'WEDNESDAY', 'THURSDAY', 'FRIDAY', 'SATURDAY', 'SUNDAY']
const defaultDays: Weekday[] = weekdays.slice(0, 5)
const today = localDateValue()

export function BusinessCalendarsPage() {
  const navigate = useNavigate()
  const [calendars, setCalendars] = useState<BusinessCalendarSummary[]>([])
  const [loading, setLoading] = useState(true)
  const [dialogOpen, setDialogOpen] = useState(false)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  const [form, setForm] = useState({ name: '', description: '', timeZone: 'Asia/Singapore',
    effectiveFrom: today, workingDays: defaultDays })

  useEffect(() => {
    api.listBusinessCalendars().then(setCalendars)
      .catch((reason) => setError(reason instanceof Error ? reason.message : 'Could not load business calendars'))
      .finally(() => setLoading(false))
  }, [])

  function toggleDay(day: Weekday) {
    setForm((current) => ({ ...current, workingDays: current.workingDays.includes(day)
      ? current.workingDays.filter((item) => item !== day) : [...current.workingDays, day] }))
  }

  async function create(event: React.SyntheticEvent<HTMLFormElement>) {
    event.preventDefault()
    setBusy(true)
    setError('')
    try {
      const created = await api.createBusinessCalendar({ ...form, description: form.description || undefined })
      navigate(`/workflow/business-calendars/${created.id}`, { state: { success: `${created.code} calendar created successfully.` } })
    } catch (reason) {
      setError(reason instanceof Error ? reason.message : 'Could not create business calendar')
    } finally {
      setBusy(false)
    }
  }

  return <main className="page responsive-page business-calendar-page">
    <div className="page-heading configuration-sticky-heading">
      <div><div className="eyebrow">Administration</div><h1>Business calendars</h1>
        <p>Maintain versioned working weeks, holidays and company closure dates.</p></div>
      <button type="button" className="primary-button" onClick={() => setDialogOpen(true)}>Create calendar</button>
    </div>
    <FeedbackNotice type="error" message={error} onDismiss={() => setError('')} />

    <div className="workflow-table responsive-data-list calendar-list-table" role="table" aria-label="Business calendars" tabIndex={0}>
      <div className="table-row table-head" role="row">
        <span role="columnheader">Calendar</span><span role="columnheader">Time zone</span>
        <span role="columnheader">Published</span><span role="columnheader">Draft</span>
        <span role="columnheader">Last changed</span><span role="columnheader">Action</span>
      </div>
      {calendars.map((calendar) => <div className="table-row" role="row" key={calendar.id}>
        <span role="cell" data-label="Calendar"><strong>{calendar.name}</strong><small>{calendar.code}</small></span>
        <span role="cell" data-label="Time zone"><strong>{calendar.timeZone}</strong></span>
        <span role="cell" data-label="Published"><strong>{calendar.latestPublishedVersion ? `v${calendar.latestPublishedVersion}` : 'Not published'}</strong></span>
        <span role="cell" data-label="Draft">{calendar.draftVersion ? <span className="badge future">v{calendar.draftVersion} draft</span> : <span className="badge active">None</span>}</span>
        <span role="cell" data-label="Last changed"><strong>{formatDateTime(calendar.updatedAt)}</strong></span>
        <span className="row-actions" role="cell" data-label="Action"><Link className="primary-button compact-button" to={`/workflow/business-calendars/${calendar.id}`}>Open</Link></span>
      </div>)}
      {loading && calendars.length === 0 && <div className="loading">Loading business calendars…</div>}
      {!loading && calendars.length === 0 && <div className="empty-state">No business calendars configured.</div>}
    </div>

    {dialogOpen && <div className="modal-backdrop" onMouseDown={(event) => event.target === event.currentTarget && !busy && setDialogOpen(false)}>
      <section className="configuration-dialog create-calendar-dialog" role="dialog" aria-modal="true" aria-labelledby="create-calendar-title">
        <div className="configuration-dialog-body">
          <div className="eyebrow">New calendar</div><h2 id="create-calendar-title">Create business calendar</h2>
          <p>Set the calendar name, local time zone and normal working week. Version 1 starts as a draft, and its permanent code is generated automatically.</p>
          <form id="create-calendar-form" className="configuration-form create-calendar-form" onSubmit={create}>
            <label>Name<input autoFocus required maxLength={160} placeholder="e.g. Singapore working calendar" value={form.name} onChange={(event) => setForm({ ...form, name: event.target.value })} /></label>
            <div className="form-grid create-calendar-details">
              <label>Time zone<input required maxLength={80} value={form.timeZone} onChange={(event) => setForm({ ...form, timeZone: event.target.value })} /><small>Use an IANA time zone, for example Asia/Singapore.</small></label>
              <label>Effective from<input required type="date" value={form.effectiveFrom} onChange={(event) => setForm({ ...form, effectiveFrom: event.target.value })} /><small>The calendar becomes available from this date.</small></label>
            </div>
            <fieldset className="weekday-selector"><legend>Working days</legend>
              {weekdays.map((day) => <label key={day}><input type="checkbox" checked={form.workingDays.includes(day)} onChange={() => toggleDay(day)} />{friendlyDay(day)}</label>)}
            </fieldset>
            <label>Description <span className="optional-label">Optional</span><textarea rows={2} maxLength={1000} placeholder="Describe when this calendar should be used" value={form.description} onChange={(event) => setForm({ ...form, description: event.target.value })} /></label>
          </form>
        </div>
        <div className="configuration-dialog-actions">
          <button type="button" onClick={() => setDialogOpen(false)} disabled={busy}>Cancel</button>
          <button type="submit" form="create-calendar-form" className="primary-button" disabled={busy || form.workingDays.length === 0}>{busy ? 'Creating…' : 'Create calendar'}</button>
        </div>
      </section>
    </div>}
  </main>
}

export function friendlyDay(value: Weekday) {
  return value.charAt(0) + value.slice(1).toLowerCase()
}

export function localDateValue(value = new Date()) {
  const year = value.getFullYear()
  const month = String(value.getMonth() + 1).padStart(2, '0')
  const day = String(value.getDate()).padStart(2, '0')
  return `${year}-${month}-${day}`
}

function formatDateTime(value: string) {
  return new Date(value).toLocaleString(undefined, { dateStyle: 'medium', timeStyle: 'short' })
}
