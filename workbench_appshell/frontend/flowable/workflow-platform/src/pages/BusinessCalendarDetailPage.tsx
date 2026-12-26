import { DirectoryUserName } from '../../../../flowable-shared-components/src/components/DirectoryUserName'
import { useCallback, useEffect, useMemo, useState } from 'react'
import { Link, useLocation, useParams } from 'react-router-dom'
import { api } from '../../../../flowable-shared-components/src/api/client'
import type { BusinessCalendar, BusinessDateCalculation, CalendarAuditEvent, CalendarExceptionType,
  CalendarImportPreview, CalendarVersion, Weekday } from '../../../../flowable-shared-components/src/api/types'
import { FeedbackNotice } from '../../../../flowable-shared-components/src/components/FeedbackNotice'
import { friendlyDay, localDateValue } from './BusinessCalendarsPage'

const weekdays: Weekday[] = ['MONDAY', 'TUESDAY', 'WEDNESDAY', 'THURSDAY', 'FRIDAY', 'SATURDAY', 'SUNDAY']
const today = localDateValue()

export function BusinessCalendarDetailPage() {
  const id = Number(useParams().id)
  const location = useLocation()
  const initialMessage = (location.state as { success?: string } | null)?.success ?? ''
  const [calendar, setCalendar] = useState<BusinessCalendar>()
  const [selectedVersion, setSelectedVersion] = useState<number>()
  const [audit, setAudit] = useState<CalendarAuditEvent[]>([])
  const [auditPage, setAuditPage] = useState(0)
  const [auditLast, setAuditLast] = useState(true)
  const [success, setSuccess] = useState(initialMessage)
  const [error, setError] = useState('')
  const [busy, setBusy] = useState(false)
  const [showNewVersion, setShowNewVersion] = useState(false)
  const [newVersion, setNewVersion] = useState({ effectiveFrom: today, changeReason: '' })
  const [preview, setPreview] = useState<CalendarImportPreview>()
  const [replaceConflicts, setReplaceConflicts] = useState(false)
  const [calculation, setCalculation] = useState<BusinessDateCalculation>()
  const [calculationForm, setCalculationForm] = useState({ startDate: today, businessDays: 5 })

  const load = useCallback(async () => {
    try {
      const [detail, history] = await Promise.all([api.getBusinessCalendar(id), api.businessCalendarAudit(id)])
      setCalendar(detail)
      setAudit(history.items)
      setAuditPage(0)
      setAuditLast(history.last)
      setSelectedVersion((current) => current ?? detail.versions[0]?.version)
    } catch (reason) {
      setError(reason instanceof Error ? reason.message : 'Could not load business calendar')
    }
  }, [id])

  useEffect(() => { void load() }, [load])

  const version = useMemo(() => calendar?.versions.find((item) => item.version === selectedVersion), [calendar, selectedVersion])
  const draft = calendar?.versions.find((item) => item.status === 'DRAFT')

  async function run(label: string, action: () => Promise<unknown>) {
    setBusy(true); setError(''); setSuccess('')
    try { await action(); setSuccess(label); await load() }
    catch (reason) { setError(reason instanceof Error ? reason.message : 'The calendar change failed') }
    finally { setBusy(false) }
  }

  async function createVersion(event: React.SyntheticEvent<HTMLFormElement>) {
    event.preventDefault()
    await run('New calendar draft created successfully.', async () => {
      const created = await api.createBusinessCalendarDraft(id, newVersion)
      setSelectedVersion(created.version); setShowNewVersion(false)
    })
  }

  async function publish() {
    if (!draft || !window.confirm(`Publish calendar version ${draft.version}? Published versions cannot be changed.`)) return
    await run(`Calendar version ${draft.version} published successfully.`, () => api.publishBusinessCalendar(id))
  }

  async function calculate(event: React.SyntheticEvent<HTMLFormElement>) {
    event.preventDefault(); setBusy(true); setError('')
    try { setCalculation(await api.calculateBusinessDate(id, calculationForm)) }
    catch (reason) { setError(reason instanceof Error ? reason.message : 'Could not calculate business date') }
    finally { setBusy(false) }
  }

  async function loadMoreAudit() {
    setBusy(true); setError('')
    try {
      const nextPage = auditPage + 1
      const history = await api.businessCalendarAudit(id, nextPage)
      setAudit((current) => [...current, ...history.items])
      setAuditPage(nextPage); setAuditLast(history.last)
    } catch (reason) {
      setError(reason instanceof Error ? reason.message : 'Could not load more calendar history')
    } finally { setBusy(false) }
  }

  if (!calendar || !version) return <main className="page responsive-page"><FeedbackNotice type="error" message={error} onDismiss={() => setError('')} /><div className="loading">Loading calendar…</div></main>

  return <main className="page responsive-page business-calendar-detail">
    <div className="page-heading configuration-sticky-heading calendar-detail-heading">
      <div><div className="eyebrow"><Link to="/workflow/business-calendars">Business calendars</Link> / {calendar.code}</div>
        <h1>{calendar.name}</h1><p>{calendar.description || `${calendar.timeZone} business calendar`}</p></div>
      <div className="heading-actions">
        <a className="history-link-button" href="#calendar-change-history">View history</a>
        {!draft && <button type="button" className='primary-button' onClick={() => setShowNewVersion(true)}>Create next version</button>}
        {draft && <button type="button" className="primary-button" onClick={publish} disabled={busy}>Publish v{draft.version}</button>}
      </div>
    </div>

    <FeedbackNotice type="success" message={success} onDismiss={() => setSuccess('')} />
    <FeedbackNotice type="error" message={error} onDismiss={() => setError('')} />

    <section className="calendar-version-strip" aria-label="Calendar versions">
      <strong>Versions</strong>
      <div>{calendar.versions.map((item) => <button type="button" key={item.id}
        className={item.version === selectedVersion ? 'version-chip selected' : 'version-chip'}
        onClick={() => setSelectedVersion(item.version)}>v{item.version} · {item.status.toLowerCase()}</button>)}</div>
    </section>

    <div className="calendar-detail-grid">
      <section className="panel calendar-settings-panel">
        <div className="panel-heading"><div><div className="eyebrow">Version {version.version}</div><h2>Working week</h2></div>
          <span className={`badge ${version.status === 'DRAFT' ? 'future' : 'active'}`}>{version.status}</span></div>
        {version.status === 'DRAFT'
          ? <DraftSettings calendarId={id} version={version} busy={busy} run={run} />
          : <div className="read-only-calendar-settings"><dl><div><dt>Effective from</dt><dd>{formatDate(version.effectiveFrom)}</dd></div><div><dt>Time zone</dt><dd>{calendar.timeZone}</dd></div></dl>
            <div className="weekday-readout">{weekdays.map((day) => <span className={version.workingDays.includes(day) ? 'working' : ''} key={day}>{friendlyDay(day).slice(0, 3)}</span>)}</div>
            <p className="supporting-copy">Published by <DirectoryUserName id={version.publishedBy || 'unknown'} /> {version.publishedAt ? `on ${formatDateTime(version.publishedAt)}` : ''}. This version is read-only.</p></div>}
      </section>

      <section className="panel business-date-calculator">
        <div className="eyebrow">Verification</div><h2>Business-date calculator</h2>
        <p>Uses the published version effective on the start date.</p>
        <form onSubmit={calculate} className="compact-form">
          <label>Start date<input type="date" required value={calculationForm.startDate} onChange={(event) => setCalculationForm({ ...calculationForm, startDate: event.target.value })} /></label>
          <label>Business days<input type="number" min={0} max={10000} required value={calculationForm.businessDays} onChange={(event) => setCalculationForm({ ...calculationForm, businessDays: Number(event.target.value) })} /></label>
          <button type="submit" disabled={busy}>Calculate</button>
        </form>
        {calculation && <div className="calculation-result" role="status"><span>Result</span><strong>{formatDate(calculation.resultDate)}</strong>
          <small>Calendar v{calculation.resolvedVersion}; {calculation.excludedDates.length} non-working date{calculation.excludedDates.length === 1 ? '' : 's'} skipped.</small></div>}
      </section>
    </div>

    <section className="panel calendar-exceptions-panel">
      <div className="panel-heading"><div><div className="eyebrow">Version {version.version}</div><h2>Holidays and exceptions</h2></div><span>{version.exceptions.length} dates</span></div>
      {version.status === 'DRAFT' && <ExceptionMaintenance calendarId={id} busy={busy} run={run} onPreview={setPreview} />}
      {preview && <ImportPreview preview={preview} busy={busy} replaceConflicts={replaceConflicts}
        setReplaceConflicts={setReplaceConflicts} onClose={() => setPreview(undefined)}
        onConfirm={() => run('Holiday import confirmed successfully.', async () => {
          setPreview(await api.confirmCalendarImport(id, preview.id, replaceConflicts))
        })} />}
      <div className="workflow-table responsive-data-list holiday-table" role="table" aria-label={`Version ${version.version} holidays and exceptions`}>
        <div className="table-row table-head" role="row"><span role="columnheader">Date</span><span role="columnheader">Name</span><span role="columnheader">Type</span><span role="columnheader">Source</span><span role="columnheader">Action</span></div>
        {version.exceptions.map((item) => <div className="table-row" role="row" key={item.id}>
          <span role="cell" data-label="Date"><strong>{formatDate(item.date)}</strong></span>
          <span role="cell" data-label="Name"><strong>{item.name}</strong><small>{item.notes}</small></span>
          <span role="cell" data-label="Type"><span className="badge active">{friendlyType(item.type)}</span></span>
          <span role="cell" data-label="Source"><strong>{item.importId ? `ICS import #${item.importId}` : 'Manual'}</strong><small>{item.sourceUid}</small></span>
          <span role="cell" data-label="Action">{version.status === 'DRAFT' ? <button type="button" className="text-button" disabled={busy}
            onClick={() => run('Calendar exception removed.', () => api.deleteCalendarException(id, item.id))}>Remove</button> : 'Read only'}</span>
        </div>)}
        {version.exceptions.length === 0 && <div className="empty-state">No holidays or exceptions in this version.</div>}
      </div>
    </section>

    <section id="calendar-change-history" className="panel calendar-audit-panel" tabIndex={-1}><div className="eyebrow">Append-only record</div><h2>Change history</h2>
      <div className="audit-timeline">{audit.map((event) => <article key={event.id} className="audit-event"><span className="audit-dot" aria-hidden="true" />
        <div><strong>{event.summary}</strong><p><DirectoryUserName id={event.actor} /> · {formatDateTime(event.occurredAt)}</p><AuditDetails details={event.details} /></div></article>)}</div>
      {!auditLast && <button type="button" disabled={busy} onClick={() => void loadMoreAudit()}>{busy ? 'Loading…' : 'Load more history'}</button>}
    </section>

    {showNewVersion && <div className="modal-backdrop" onMouseDown={(event) => event.target === event.currentTarget && !busy && setShowNewVersion(false)}>
      <section className="configuration-dialog small-dialog" role="dialog" aria-modal="true" aria-labelledby="new-calendar-version-title">
        <div className="configuration-dialog-body"><div className="eyebrow">Immutable versioning</div><h2 id="new-calendar-version-title">Create next version</h2>
          <p>The working week and exceptions from the latest published version will be copied into an editable draft.</p>
          <form id="new-calendar-version-form" className="configuration-form" onSubmit={createVersion}>
            <label>Effective from<input autoFocus type="date" required value={newVersion.effectiveFrom} onChange={(event) => setNewVersion({ ...newVersion, effectiveFrom: event.target.value })} /></label>
            <label>Change reason<input required maxLength={500} value={newVersion.changeReason} onChange={(event) => setNewVersion({ ...newVersion, changeReason: event.target.value })} /></label>
          </form>
        </div><div className="configuration-dialog-actions"><button type="button" onClick={() => setShowNewVersion(false)}>Cancel</button><button type="submit" form="new-calendar-version-form" className="primary-button" disabled={busy}>Create draft</button></div>
      </section>
    </div>}
  </main>
}

function DraftSettings({ calendarId, version, busy, run }: Readonly<{ calendarId: number; version: CalendarVersion; busy: boolean;
  run: (label: string, action: () => Promise<unknown>) => Promise<void> }>) {
  const [form, setForm] = useState({ effectiveFrom: version.effectiveFrom, workingDays: version.workingDays,
    changeReason: '' })
  useEffect(() => setForm({ effectiveFrom: version.effectiveFrom, workingDays: version.workingDays,
    changeReason: '' }), [version])
  function toggle(day: Weekday) { setForm((current) => ({ ...current, workingDays: current.workingDays.includes(day)
    ? current.workingDays.filter((item) => item !== day) : [...current.workingDays, day] })) }
  return <form className="configuration-form" onSubmit={(event) => { event.preventDefault(); void run('Draft settings saved successfully.', async () => {
    const saved = await api.updateBusinessCalendarDraft(calendarId, form)
    setForm((current) => ({ ...current, changeReason: '' }))
    return saved
  }) }}>
    <label>Effective from<input type="date" required value={form.effectiveFrom} onChange={(event) => setForm({ ...form, effectiveFrom: event.target.value })} /></label>
    <fieldset className="weekday-selector"><legend>Working days</legend>{weekdays.map((day) => <label key={day}><input type="checkbox" checked={form.workingDays.includes(day)} onChange={() => toggle(day)} />{friendlyDay(day)}</label>)}</fieldset>
    <label>Reason for this edit<input required maxLength={500} value={form.changeReason} onChange={(event) => setForm({ ...form, changeReason: event.target.value })} /><small>Required. This reason and the before/after values are retained in change history.</small></label>
    <div className="form-actions"><button type="submit" className="primary-button" disabled={busy || form.workingDays.length === 0}>Save draft settings</button></div>
  </form>
}

function ExceptionMaintenance({ calendarId, busy, run, onPreview }: Readonly<{ calendarId: number; busy: boolean;
  run: (label: string, action: () => Promise<unknown>) => Promise<void>; onPreview: (preview: CalendarImportPreview) => void }>) {
  const [exception, setException] = useState<{ date: string; name: string; type: CalendarExceptionType; notes: string }>({ date: today, name: '', type: 'PUBLIC_HOLIDAY', notes: '' })
  const [file, setFile] = useState<File>()
  const [sourceName, setSourceName] = useState('')
  const [sourceUrl, setSourceUrl] = useState('')
  return <div className="calendar-maintenance-grid">
    <form className="configuration-form maintenance-card" onSubmit={(event) => { event.preventDefault(); void run('Calendar exception added successfully.', async () => {
      await api.addCalendarException(calendarId, { ...exception, notes: exception.notes || undefined }); setException({ ...exception, name: '', notes: '' })
    }) }}><h3>Add date manually</h3><div className="form-grid"><label>Date<input type="date" required value={exception.date} onChange={(event) => setException({ ...exception, date: event.target.value })} /></label>
      <label>Type<select value={exception.type} onChange={(event) => setException({ ...exception, type: event.target.value as CalendarExceptionType })}><option value="PUBLIC_HOLIDAY">Public holiday</option><option value="COMPANY_CLOSURE">Company closure</option><option value="WORKING_DAY_OVERRIDE">Working-day override</option></select></label></div>
      <label>Name<input required maxLength={200} value={exception.name} onChange={(event) => setException({ ...exception, name: event.target.value })} /></label>
      <label>Notes<input maxLength={1000} value={exception.notes} onChange={(event) => setException({ ...exception, notes: event.target.value })} /></label>
      <button type="submit" disabled={busy}>Add exception</button></form>
    <form className="configuration-form maintenance-card" onSubmit={(event) => { event.preventDefault(); if (!file) return
      void run('', async () => onPreview(await api.previewCalendarImport(calendarId, file, sourceName, sourceUrl)))
    }}><h3>Upload government holiday file</h3><label>ICS file<input type="file" required accept=".ics,text/calendar" onChange={(event) => setFile(event.target.files?.[0])} /><small>Maximum 5 MiB. Review the preview before confirmation.</small></label>
      <label>Source name<input maxLength={200} placeholder="e.g. Ministry of Manpower" value={sourceName} onChange={(event) => setSourceName(event.target.value)} /></label>
      <label>Source URL<input type="url" maxLength={1000} placeholder="https://…" value={sourceUrl} onChange={(event) => setSourceUrl(event.target.value)} /></label>
      <button type="submit" disabled={busy || !file}>Preview import</button></form>
  </div>
}

function ImportPreview({ preview, busy, replaceConflicts, setReplaceConflicts, onConfirm, onClose }: Readonly<{ preview: CalendarImportPreview; busy: boolean; replaceConflicts: boolean;
  setReplaceConflicts: (value: boolean) => void; onConfirm: () => void; onClose: () => void }>) {
  return <div className="import-preview"><div className="panel-heading"><div><div className="eyebrow">ICS import #{preview.id}</div><h3>{preview.filename}</h3></div><button type="button" className="text-button" onClick={onClose}>Close preview</button></div>
    <div className="import-counts"><span><strong>{preview.newCount}</strong> new</span><span><strong>{preview.duplicateCount}</strong> duplicate</span><span><strong>{preview.conflictCount}</strong> conflict</span><span><strong>{preview.invalidCount}</strong> invalid</span></div>
    <div className="import-items" tabIndex={0}>{preview.items.map((item) => <div key={item.id}><span className={`badge import-${item.result.toLowerCase()}`}>{item.result}</span><strong>{item.date ? formatDate(item.date) : 'No date'} · {item.name || 'Unnamed event'}</strong><small>{item.message}</small></div>)}</div>
    {preview.status === 'PREVIEWED' && <div className="import-confirm-bar"><label><input type="checkbox" checked={replaceConflicts} onChange={(event) => setReplaceConflicts(event.target.checked)} />Replace conflicting draft dates with uploaded values</label><button type="button" className="primary-button" disabled={busy} onClick={onConfirm}>Confirm import</button></div>}
    {preview.status === 'CONFIRMED' && <div className="alert success" role="status">Import confirmed. Imported dates are now part of the draft.</div>}
  </div>
}

function friendlyType(value: string) { return value.split('_').map((part) => part.charAt(0) + part.slice(1).toLowerCase()).join(' ') }
function formatDate(value: string) { return new Date(`${value}T00:00:00`).toLocaleDateString(undefined, { day: '2-digit', month: 'short', year: 'numeric' }) }
function formatDateTime(value: string) { return new Date(value).toLocaleString(undefined, { dateStyle: 'medium', timeStyle: 'short' }) }

function AuditDetails({ details }: Readonly<{ details: Record<string, unknown> }>) {
  const before = asRecord(details.before)
  const after = asRecord(details.after)
  const reason = typeof details.reason === 'string' ? details.reason : undefined
  const remaining = Object.entries(details).filter(([key]) => !['before', 'after', 'reason'].includes(key))
  return <div className="calendar-audit-details">
    {reason && <p className="audit-reason"><strong>Reason:</strong> {reason}</p>}
    {before && after && <div className="audit-change-comparison" aria-label="Changed settings">
      <strong>Changed settings</strong>
      {auditFields(before, after).map((field) => <div key={field.key}>
        <span>{field.label}</span><del>{formatAuditValue(before[field.key])}</del><span aria-hidden="true">→</span><ins>{formatAuditValue(after[field.key])}</ins>
      </div>)}
    </div>}
    {remaining.length > 0 && <small>{remaining.map(([key, value]) => `${friendlyAuditKey(key)}: ${formatAuditValue(value)}`).join(' · ')}</small>}
  </div>
}

function asRecord(value: unknown): Record<string, unknown> | undefined {
  return value !== null && typeof value === 'object' && !Array.isArray(value) ? value as Record<string, unknown> : undefined
}

function auditFields(before: Record<string, unknown>, after: Record<string, unknown>) {
  return Array.from(new Set([...Object.keys(before), ...Object.keys(after)]))
    .filter((key) => JSON.stringify(before[key]) !== JSON.stringify(after[key]))
    .map((key) => ({ key, label: friendlyAuditKey(key) }))
}

function friendlyAuditKey(key: string) {
  return key.replace(/([a-z])([A-Z])/g, '$1 $2').replace(/^./, (value) => value.toUpperCase())
}

function formatAuditValue(value: unknown) {
  if (Array.isArray(value)) return value.map((item) => typeof item === 'string' ? friendlyDay(item as Weekday) : String(item)).join(', ')
  if (typeof value === 'boolean') return value ? 'Yes' : 'No'
  if (value === null || value === undefined || value === '') return 'Not set'
  return String(value)
}
