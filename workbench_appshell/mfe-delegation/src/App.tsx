import { useEffect, useLayoutEffect, useId, useRef, useState } from 'react'
import { useIsMutating, useQuery, useQueryClient, type UseQueryResult } from '@tanstack/react-query'
import { type Api, type Audit, type Metadata, type Page, type Period, message, query } from './api'
import { Availability } from './Availability'
import { exactRange } from './periodTiming'
import { DepartmentPeriodFilters, PeriodTable, type PeriodFilters } from './PeriodTable'
import { fitAuditDialogToWorkspace } from './auditDialogLayout'
import { auditDate, auditStatuses, auditSnapshot } from './auditPresentation'
import { ProcessingDialog } from './ProcessingDialog'

type Props = { api: Api; pathname: string; navigate(path: string): void }
type AttentionTask = { taskId: string; taskName: string; periodId: string }
function showsPeriods(tab: string): boolean {
  return tab === 'availability' || tab === 'covering' || tab === 'supervisor'
}
function tabFor(pathname: string): string {
  return ['audit', 'covering', 'supervisor'].find(tab => pathname.endsWith('/' + tab)) ?? 'availability'
}
const dateTime = (value: string) => new Intl.DateTimeFormat('en-SG', { dateStyle: 'medium', timeStyle: 'medium', timeZone: 'Asia/Singapore' }).format(new Date(value))

export function App({ api, pathname, navigate }: Readonly<Props>) {
  const cache = useQueryClient()
  const saving = useIsMutating({ mutationKey: ['delegation', 'write', 'save'] }) > 0
  const cancelling = useIsMutating({ mutationKey: ['delegation', 'write', 'cancel'] }) > 0
  const tab = tabFor(pathname)
  const self = useQuery({ queryKey: ['delegation', 'metadata', ''], queryFn: ({ signal }) => api<Metadata>('/metadata', { signal }) })
  const [periodFilters, setPeriodFilters] = useState<PeriodFilters>({ search: '', fromDate: '', toDate: '', status: '' })
  const [notice, setNotice] = useState('')
  const [showNewPeriod, setShowNewPeriod] = useState(false)
  const newPeriodId = useId()
  useEffect(() => {
    const lifetime = new AbortController()
    void api.changes(lifetime.signal, '', () => { if (document.visibilityState !== 'hidden' && !cache.isMutating({ mutationKey: ['delegation', 'write'] })) void cache.invalidateQueries({ queryKey: ['delegation'] }) })
    return () => lifetime.abort()
  }, [api, cache])
  const metadata = self
  const [page, setPage] = useState(0)
  const periodPaths: Record<string, string> = { covering: '/covering', supervisor: '/department-periods' }
  const periods = useQuery({ queryKey: ['delegation', 'periods', tab, periodFilters, page], queryFn: ({ signal }) => api<Page<Period>>((periodPaths[tab] ?? '/periods') + query({ ...(tab === 'supervisor' ? periodFilters : {}), page, size: 25 }), { signal }), enabled: showsPeriods(tab) && !!self.data })
  const attention = useQuery({ queryKey: ['delegation', 'attention', ''], queryFn: ({ signal }) => api<AttentionTask[]>('/attention', { signal }), enabled: tab === 'availability', refetchInterval: 60000, refetchIntervalInBackground: false })
  const refresh = async () => { await cache.invalidateQueries({ queryKey: ['delegation'] }) }
  const go = (next: string) => { setPage(0); setNotice(''); setShowNewPeriod(false); navigate('/my/availability' + (next === 'availability' ? '' : '/' + next)) }
  if (self.isPending) return <main className="delegation"><output>Loading your availability…</output></main>
  if (!self.data) return <main className="delegation"><h1>Availability & Delegation</h1><p role="alert">{message(self.error)}</p><button type="button" onClick={() => self.refetch()}>Retry</button></main>
  return <main className="delegation" aria-busy={saving || cancelling}>
    {(saving || cancelling) && <ProcessingDialog action={saving ? 'Saving unavailable period…' : 'Cancelling unavailable period…'} />}
    <fieldset disabled={saving || cancelling} className="write-fields"><legend className="sr-only">Availability workspace</legend>
    <header>
      <div>
        <p className="eyebrow">MY WORKSPACE</p><h1>Availability & Delegation</h1><p>Record when you are unavailable and arrange temporary cover for your assigned approvals and reviews.</p>
      </div>
      <button type="button" onClick={refresh}>Refresh</button>
    </header>
    <nav aria-label="Delegation sections">{[['availability', 'My availability'], ['audit', 'Audit history'], ['supervisor', 'Department availability'], ...(self.data.supervisor ? [['covering', 'Covering others']] : [])].map(([key, label]) => <button type="button" key={key} aria-current={tab === key ? 'page' : undefined} onClick={() => go(key)}>{label}</button>)}</nav>
    {notice && <output className="notice">{notice}</output>}
      {tab === 'supervisor' && <section className="panel"><h2>Department availability</h2><p>Unavailable periods for other people in your department. Each person manages their own periods.</p><DepartmentPeriodFilters onApply={filters => { setPeriodFilters(filters); setPage(0) }} /></section>}
      {tab === 'availability' && <>
        {metadata.isError && <p role="alert">{message(metadata.error)}</p>}
        {metadata.data?.profile.id === self.data.profile.id && <>
          <div className="actions"><button type="button" className="secondary" aria-expanded={showNewPeriod} aria-controls={newPeriodId} onClick={() => setShowNewPeriod(true)}>Add New unavailable period</button></div>
          <div id={newPeriodId} className="new-period-form" hidden={!showNewPeriod}>{showNewPeriod && <Availability key={self.data.profile.id} api={api} metadata={metadata.data} ownerId="" managed={false} onSaved={async text => { setNotice(text); await refresh() }} onClose={() => setShowNewPeriod(false)} />}</div>
        </>}
        <AttentionStatus attention={attention} openAudit={() => go('audit')} />
      </>}
      {showsPeriods(tab) && <section className="panel"><h2>{tab === 'covering' ? 'Cover assigned to me in my department' : 'Unavailable periods'}</h2>
        {periods.isFetching && <p role="status">{periods.data ? 'Updating periods…' : 'Loading periods…'}</p>}
        {periods.isError && <p role="alert">{periods.data ? 'The latest period check failed. These results may be out of date. ' : ''}{message(periods.error)} <button type="button" onClick={() => periods.refetch()}>Retry periods</button></p>}
        {periods.isSuccess && periods.data.items.length === 0 && <p>No records found</p>}
        {periods.data && <PeriodTable api={api} periods={periods.data.items} metadata={metadata.data} ownId={self.data.profile.id} readOnly={tab !== 'availability'} blocked={periods.isError || periods.isFetching} onSaved={async text => { setNotice(text); await refresh() }} />}
        {periods.data && <Pagination page={page} size={25} total={periods.data.totalElements} setPage={setPage} disabled={periods.isFetching} />}
      </section>}
      {tab === 'audit' && <AuditHistory api={api} />}
    </fieldset>
  </main>
}

function AttentionStatus({ attention, openAudit }: Readonly<{ attention: UseQueryResult<AttentionTask[]>; openAudit(): void }>) {
  return <>
    {attention.isPending && <p role="status">Checking cover needs attention…</p>}
    {attention.isError && <section className="panel attention"><p role="alert">{attention.data === undefined ? 'Unable to check cover needs attention.' : 'The latest cover needs attention check failed. These results may be out of date.'}</p><button type="button" disabled={attention.isFetching} onClick={() => attention.refetch()}>Retry attention check</button></section>}
    {attention.isSuccess && attention.data.length === 0 && <p role="status">No cover tasks need attention.</p>}
    {attention.data && attention.data.length > 0 && <section className="panel attention"><h2>Cover needs attention</h2><p>These tasks could not be covered safely. Review the audit and arrange eligible cover or ask a supervisor.</p><ul>{attention.data.map(task => <li key={task.taskId}>{task.taskName || 'Assigned task'} — <code>{task.taskId}</code></li>)}</ul><button type="button" onClick={openAudit}>Open audit history</button></section>}
  </>
}

function Pagination({ page, size, total, setPage, disabled = false }: Readonly<{ page: number; size: number; total: number; setPage(page: number): void; disabled?: boolean }>)
{
  return <div className="pagination">
    <span>{total} records · Page {page + 1} of {Math.max(1, Math.ceil(total / size))}</span>
    <button type="button" disabled={disabled || page === 0} onClick={() => setPage(page - 1)}>Previous page</button>
    <button type="button" disabled={disabled || (page + 1) * size >= total} onClick={() => setPage(page + 1)}>Next page</button>
  </div>
}

function AuditHistory({ api }: Readonly<{ api: Api }>) {
  const [draft, setDraft] = useState({ search: '', businessKey: '', action: '', outcome: '', fromDate: '', toDate: '' })
  const [filters, setFilters] = useState(draft)
  const [page, setPage] = useState(0)
  const [exportError, setExportError] = useState('')
  const [exporting, setExporting] = useState(false)
  const [selectedEventId, setSelectedEventId] = useState<string | null>(null)
  const detailsTrigger = useRef<HTMLButtonElement | null>(null)
  const events = useQuery({ queryKey: ['delegation', 'audit', filters, page], queryFn: ({ signal }) => api<Page<Audit>>('/audit' + query({ ...filters, page }), { signal }) })
  const selectedEvent = events.data?.items.find(event => event.eventId === selectedEventId)
  async function download() { setExportError(''); setExporting(true); try { const data = await api<Blob>('/audit/export' + query(filters), { blob: true }); const blob = data instanceof Blob ? data : new Blob([String(data)], { type: 'text/csv' }); const href = URL.createObjectURL(blob); const link = document.createElement('a'); link.href = href; link.download = 'delegation-audit.csv'; link.click(); setTimeout(() => URL.revokeObjectURL(href), 1000) } catch (error) { setExportError(message(error)) } finally { setExporting(false) } }
  const labels: Record<keyof typeof draft, string> = { search: 'Person name or event description', businessKey: 'Case number', action: 'Event action', outcome: 'Status', fromDate: 'Audit from date', toDate: 'Audit to date' }
  return <section className="panel"><h2>Delegation audit history</h2><p>Showing events for currently pending tasks, including cover that needs attention. Other audit records are retained. Times below are Asia/Singapore; CSV timestamps are UTC.</p>
    <form onSubmit={e => { e.preventDefault(); setFilters({ ...draft }); setPage(0) }}><div className="columns">{(Object.keys(draft) as Array<keyof typeof draft>).map(key => <label key={key}>{labels[key]}{key === 'outcome' ? <select value={draft.outcome} onChange={e => setDraft({ ...draft, outcome: e.target.value })}><option value="">All statuses</option>{auditStatuses.map(([value, label]) => <option key={value} value={value}>{label}</option>)}</select> : <input type={key.endsWith('Date') ? 'date' : 'text'} value={draft[key]} onChange={e => setDraft({ ...draft, [key]: e.target.value })} />}</label>)}</div><div className="actions"><button type="submit">Apply audit filters</button><button type="button" disabled={exporting} onClick={download}>{exporting ? 'Exporting…' : 'Export filtered audit CSV'}</button></div></form>
    {(events.isError || exportError) && <p role="alert">{exportError || message(events.error)}</p>}{events.isPending && <p role="status">Loading audit events…</p>}{events.data?.items.length === 0 && <p>No audit events match these filters.</p>}
    <div className="table-scroll"><table className="audit-list" role="table"><caption>Audit events for currently pending tasks</caption>
    <thead>
      <tr>
        <th>Date/Time</th>
        <th>Case number</th>
        <th>Event</th>
        <th>Who acted</th>
        <th>Original user/delegate</th>
        <th>Status</th>
        <th>Audit Details</th>
      </tr>
    </thead>
    <tbody>
      {events.data?.items.map(event =>
        <tr key={event.eventId} role="row">
          <td role="cell" data-label="Date/Time">{dateTime(event.occurredAt)}</td>
          <td role="cell" data-label="Case number">{auditCaseLabel(event)}</td>
          <td role="cell" data-label="Event">{event.summary}<br /><code>{event.action}</code></td>
          <td role="cell" data-label="Who acted">{event.actorName}</td>
          <td role="cell" data-label="Original user/delegate">{event.ownerName}<br />{event.delegateName ? `Cover: ${event.delegateName}` : 'No individual delegate on this event'}</td>
          <td role="cell" data-label="Status">{event.outcome}</td>
          <td role="cell" data-label="Audit Details"><button type="button" className="audit-details-button" aria-haspopup="dialog" onClick={e => { detailsTrigger.current = e.currentTarget; setSelectedEventId(event.eventId) }}>View event details</button></td>
        </tr>)}
    </tbody>
    </table></div>
    {events.data && <Pagination page={page} size={25} total={events.data.totalElements} setPage={setPage} />}
    {selectedEvent && <AuditEventDialog key={selectedEvent.eventId} event={selectedEvent} trigger={detailsTrigger.current} onClose={() => setSelectedEventId(null)} />}
  </section>
}

function AuditEventDialog({ event, trigger, onClose }: Readonly<{ event: Audit; trigger: HTMLButtonElement | null; onClose(): void }>) {
  const dialog = useRef<HTMLDialogElement>(null)
  const headingId = useId()
  useLayoutEffect(() => {
    const element = dialog.current!
    const stopLayout = fitAuditDialogToWorkspace(element)
    element.showModal()
    return () => {
      stopLayout()
      element.close()
      if (trigger?.isConnected) trigger.focus()
    }
  }, [trigger])
  return <dialog ref={dialog} className="audit-dialog" aria-labelledby={headingId} onCancel={e => { e.preventDefault(); onClose() }}>
    <div className="audit-dialog-heading"><h2 id={headingId}>Audit event details</h2><button type="button" autoFocus onClick={onClose}>Close</button></div>
    <div className="audit-dialog-content">
      <table className="audit-evidence-table" aria-label="Audit event details"><tbody>{Object.entries({ 'Original user': event.ownerName || 'Name unavailable', 'Delegate': event.delegateName || (event.delegateId ? 'Name unavailable' : 'No delegate selected'), 'Period set': auditPeriodLabel(event), 'Task': event.taskName || 'Not applicable' }).map(([label, value]) => <tr key={label}><th scope="row">{label}</th><td>{value}</td></tr>)}
        {([['Before data', event.beforeValues], ['After data', event.afterValues]] as const).map(([title, values]) => <tr key={title}><th scope="row">{title}</th><td className="audit-json-value"><pre>{JSON.stringify(auditSnapshot(values, event), null, 2)}</pre></td></tr>)}
      </tbody></table>
    </div>
  </dialog>
}

function auditPeriodLabel(event: Audit) {
  const start = event.periodStartsAt ?? event.afterValues.startsAt ?? event.beforeValues.startsAt
  const end = event.periodEndsAt ?? event.afterValues.endsAt ?? event.beforeValues.endsAt
  if (typeof start === 'string' && typeof end === 'string' && Number.isFinite(Date.parse(start)) && Number.isFinite(Date.parse(end))) return exactRange(start, end)
  const from = event.periodFromDate ?? event.afterValues.fromDate ?? event.beforeValues.fromDate
  const to = event.periodToDate ?? event.afterValues.toDate ?? event.beforeValues.toDate
  const fromLabel = auditDate(from), toLabel = auditDate(to)
  return fromLabel && toLabel ? `${fromLabel} – ${toLabel} (Asia/Singapore, inclusive)` : 'Period dates unavailable'
}

function auditCaseLabel(event: Audit) {
  if (event.caseNumber) return event.caseNumber
  if (event.executionOrigin === 'TEST' || event.reason === 'TEST_EXECUTION') return ''
  if (event.executionOrigin === 'CASE') return 'Case number unavailable'
  if (!event.processInstanceId && !event.rootProcessInstanceId) return 'Not applicable'
  return event.executionOrigin && event.executionOrigin !== 'UNKNOWN' ? 'Not a case' : 'Unavailable'
}
