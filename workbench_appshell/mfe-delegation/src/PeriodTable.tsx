import { Fragment, useState } from 'react'
import { useMutation } from '@tanstack/react-query'
import { type Api, type Metadata, type Period, writeMessage } from './api'
import { Availability } from './Availability'
import { periodRange } from './periodTiming'

export type PeriodFilters = { search: string; fromDate: string; toDate: string; status: string }
const emptyFilters: PeriodFilters = { search: '', fromDate: '', toDate: '', status: '' }

export function DepartmentPeriodFilters({ onApply }: Readonly<{ onApply(filters: PeriodFilters): void }>) {
  const [draft, setDraft] = useState(emptyFilters)
  const invalid = Boolean(draft.fromDate && draft.toDate && draft.fromDate > draft.toDate)
  return <form onSubmit={event => { event.preventDefault(); if (!invalid) onApply({ ...draft, search: draft.search.trim() }) }}>
    <div className="columns">
      <label>Person name<input type="search" maxLength={200} value={draft.search} onChange={event => setDraft({ ...draft, search: event.target.value })} /></label>
      <label>Period from<input type="date" value={draft.fromDate} onChange={event => setDraft({ ...draft, fromDate: event.target.value })} /></label>
      <label>Period to<input type="date" min={draft.fromDate || undefined} value={draft.toDate} onChange={event => setDraft({ ...draft, toDate: event.target.value })} /></label>
      <label>Status<select value={draft.status} onChange={event => setDraft({ ...draft, status: event.target.value })}>
        <option value="">All statuses</option><option value="ACTIVE">Active</option><option value="SCHEDULED">Scheduled</option><option value="ENDED">Ended</option><option value="CANCELLED">Cancelled</option>
      </select></label>
    </div>
    <p>Dates match periods overlapping the selected range, including both dates (Asia/Singapore).</p>
    {invalid && <p role="alert">Period From must be on or before To.</p>}
    <div className="actions"><button type="submit" disabled={invalid}>Search periods</button><button type="button" onClick={() => { setDraft(emptyFilters); onApply(emptyFilters) }}>Clear filters</button></div>
  </form>
}

type Props = { api: Api; periods: Period[]; metadata?: Metadata; ownId: string; readOnly: boolean; blocked: boolean; onSaved(text: string): Promise<void> }
export function PeriodTable({ periods, ...props }: Readonly<Props>) {
  if (!periods.length) return null
  return <div className="table-scroll period-table-scroll"><table className="period-list"><caption>Unavailable periods · Asia/Singapore · 25 rows per page</caption>
    <thead><tr><th scope="col">Person</th><th scope="col">Unavailable period</th><th scope="col">Cover</th><th scope="col">Status</th><th scope="col">Actions / reference</th></tr></thead>
    <tbody>{periods.map(period => <PeriodRow key={period.id} {...props} period={period} />)}</tbody>
  </table></div>
}

function PeriodRow({ api, period, metadata, ownId, readOnly, blocked, onSaved }: Readonly<Omit<Props, 'periods'> & { period: Period }>) {
  const [editing, setEditing] = useState(false)
  const [cancelling, setCancelling] = useState(false)
  const [reason, setReason] = useState('')
  const canManage = !readOnly && period.ownerId === ownId
  const cancel = useMutation({ mutationKey: ['delegation', 'write', 'cancel'], mutationFn: () => api('/periods/' + period.id + '/cancel', { method: 'POST', data: { revision: period.revision, reason: reason || null } }), onSuccess: async () => {
    setCancelling(false)
    await onSaved('Period cancelled. Temporary authority has ended; unfinished transfers are being reconciled.')
  } })
  return <Fragment>
    <tr>
      <td>{period.ownerName}</td><td>{periodRange(period)}</td>
      <td>{period.covers.length ? <ul className="period-covers">{period.covers.map(cover => <li key={cover.id}><strong>{cover.delegateName}</strong> · {cover.groupName} · {cover.department}</li>)}</ul> : 'No cover arranged'}</td>
      <td><span className="badge">{period.status.replaceAll('_', ' ')}</span></td>
      <td>{canManage && ['ACTIVE', 'SCHEDULED'].includes(period.status) && <div className="period-actions">
        <button type="button" disabled={blocked} onClick={() => { setEditing(!editing); setCancelling(false) }}>Edit</button>
        <button type="button" disabled={blocked} onClick={() => { setCancelling(true); setEditing(false) }}>Cancel</button>
      </div>}<details><summary>Period reference</summary><code>{period.id}</code><p>Revision {period.revision}</p></details></td>
    </tr>
    {canManage && (editing || cancelling) && <tr><td colSpan={5}><fieldset className="period-row-fields" disabled={blocked}>
      {editing && metadata && <Availability key={period.id} api={api} metadata={metadata} ownerId="" managed={false} initial={period} onSaved={onSaved} onClose={() => setEditing(false)} />}
      {cancelling && <form className="confirmation" onSubmit={event => { event.preventDefault(); cancel.mutate() }}>
        <h4>Cancel this unavailable period?</h4><p>Unfinished covered tasks will return to the original assignee unless another authorized assignment replaced the cover.</p>
        <label>Cancellation reason<textarea maxLength={500} value={reason} onChange={event => setReason(event.target.value)} /></label>
        {cancel.isError && <p role="alert">{writeMessage(cancel.error)}</p>}
        <button className="primary" type="submit" disabled={cancel.isPending}>Confirm cancellation</button><button className="secondary" type="button" onClick={() => setCancelling(false)}>Keep schedule</button>
      </form>}
    </fieldset></td></tr>}
  </Fragment>
}
