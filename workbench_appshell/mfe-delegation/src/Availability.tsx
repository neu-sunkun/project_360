import { useState, type FormEvent } from 'react'
import { useMutation } from '@tanstack/react-query'
import { type Api, type Metadata, type Period, writeMessage, query } from './api'
import { DelegateSelect } from './DelegateSelect'
import { currentTimedWindow, endAfterStart, initialWindow, periodPayload, periodValidation, type PeriodWindow } from './periodTiming'

type CoverForm = { key: string; groupId: string; delegateId: string; delegateName: string }
type Props = { api: Api; metadata: Metadata; ownerId: string; managed: boolean; initial?: Period; onSaved(text: string): Promise<void>; onClose?(): void }
const emptyCover = (): CoverForm => ({ key: crypto.randomUUID(), groupId: '', delegateId: '', delegateName: '' })
const today = () => new Intl.DateTimeFormat('en-CA', { timeZone: 'Asia/Singapore', year: 'numeric', month: '2-digit', day: '2-digit' }).format(new Date())

function PeriodFields({ value, onChange, timed, original }: Readonly<{ value: PeriodWindow; onChange(value: PeriodWindow): void; timed: boolean; original?: Period }>) {
  return <fieldset><legend>Period (Asia/Singapore)</legend>
    {timed && <label className="check"><input type="checkbox" checked={value.allDay} disabled={original?.allDay === false} onChange={event => onChange(!event.target.checked && !original ? currentTimedWindow(value) : { ...value, allDay: event.target.checked })} />All day — Tick this if you are unavailable for the whole day on every selected date, including the end date(from 12am until the end of each day).</label>}
    <div className="columns">
      <label>From date<input type="date" required value={value.fromDate} min={original?.fromDate ?? today()} onChange={event => onChange(endAfterStart({ ...value, fromDate: event.target.value }))} /></label>
      <label>To date<input type="date" required value={value.toDate} min={value.fromDate || today()} onChange={event => onChange({ ...value, toDate: event.target.value })} /></label>
      {!value.allDay && <>
        <label>Start time<input type="time" required step="60" value={value.fromTime} onChange={event => onChange(endAfterStart({ ...value, fromTime: event.target.value }))} /></label>
        <label>End time<input type="time" required step="60" value={value.toTime} onChange={event => onChange({ ...value, toTime: event.target.value })} /></label>
      </>}
    </div>
    <p>{value.allDay ? 'Selected dates include the whole day.' : 'Cover starts at the start time and ends immediately at the end time.'} All times use Asia/Singapore.</p>
    {!value.allDay && <p>Changing the start sets the end one minute later. You can adjust the end time.</p>}
  </fieldset>
}

function CoverSelection({ api, metadata, ownerId, window, covers, onChange }: Readonly<{ api: Api; metadata: Metadata; ownerId: string; window: PeriodWindow; covers: CoverForm[]; onChange(value: CoverForm[]): void }>) {
  const interval = periodPayload(window)
  function update(key: string, change: Partial<CoverForm>) { onChange(covers.map(cover => cover.key === key ? { ...cover, ...change } : cover)) }
  return <>
    <p>The delegate must be in Singapore, in the exact same department and in the selected shared Entra group. Cover does not change approval counts or deadlines.</p>
    {covers.map(cover => <fieldset key={cover.key}><legend>Primary cover</legend><div className="columns cover-selectors">
      <label>Shared Entra group<select required value={cover.groupId} onChange={event => update(cover.key, { groupId: event.target.value, delegateId: '', delegateName: '' })}>
        <option value="">Select a group</option>{metadata.groups.map(group => <option key={group.id} value={group.id}>{group.name}</option>)}
      </select></label>
      {cover.groupId && <DelegateSelect key={[ownerId, cover.groupId, JSON.stringify(interval)].join(':')} api={api} ownerId={ownerId} groupId={cover.groupId}
        fromDate={window.fromDate} toDate={window.toDate} startsAt={interval.startsAt} endsAt={interval.endsAt}
        selectedId={cover.delegateId} selectedName={cover.delegateName} onSelect={person => update(cover.key, { delegateId: person.id, delegateName: person.name })} />}
    </div>{covers.length > 1 && <button type="button" onClick={() => onChange(covers.filter(item => item.key !== cover.key))}>Remove this group cover</button>}</fieldset>)}
    {covers.length < 10 && <button type="button" onClick={() => onChange([...covers, emptyCover()])}>Add another group cover</button>}
    <p>If several scopes select different people for the same task, cover pauses for supervisor review.</p>
  </>
}

function heading(managed: boolean, name: string, initial?: Period): string {
  if (initial) return 'Edit unavailable period'
  return managed ? `Record availability for ${name}` : 'Record an unavailable period'
}

export function Availability({ api, metadata, ownerId, managed, initial: supplied, onSaved, onClose }: Readonly<Props>) {
  // A background refresh must not pair unsaved old values with a newer revision.
  const [initial] = useState(supplied)
  const [window, setWindow] = useState(() => initialWindow(initial))
  const [arrange, setArrange] = useState(Boolean(initial?.covers.length))
  const [covers, setCovers] = useState<CoverForm[]>(() => initial?.covers.map(cover => ({ key: cover.id, groupId: cover.groupId, delegateId: cover.delegateId, delegateName: cover.delegateName })) ?? [emptyCover()])
  const [reason, setReason] = useState('')
  const [validation, setValidation] = useState('')
  const mutation = useMutation({
    mutationKey: ['delegation', 'write', 'save'],
    mutationFn: () => api<Period>('/periods' + (initial ? '/' + initial.id : '') + query({ ownerId }), {
      method: initial ? 'PUT' : 'POST', data: { ...periodPayload(window), revision: initial?.revision, covers: arrange ? covers.map(({ groupId, delegateId }) => ({ groupId, delegateId })) : [], reason: reason || null },
    }),
    onSuccess: async () => {
      await onSaved('Unavailable period saved. Eligible task transfers are processed in the background.')
      onClose?.()
      if (!initial) { setWindow(initialWindow()); setArrange(false); setCovers([emptyCover()]); setReason('') }
    },
  })
  function submit(event: FormEvent) {
    event.preventDefault()
    const invalid = periodValidation(window)
    if (invalid) { setValidation(invalid); return }
    if (arrange && covers.some(cover => !cover.groupId || !cover.delegateId)) { setValidation('Select a group and delegate for each cover entry.'); return }
    if (arrange && new Set(covers.map(cover => cover.groupId)).size !== covers.length) { setValidation('Use one primary delegate per group.'); return }
    setValidation(''); mutation.mutate()
  }
  return <section className="panel"><h2>{heading(managed, metadata.profile.name, initial)}</h2><p>You can arrange cover even when no tasks are pending.</p>
    <div className="profile"><span>Country: <strong>{metadata.profile.country || 'Not supplied'}</strong></span><span>Department: <strong>{metadata.profile.department || 'Not supplied'}</strong></span></div>
    {!metadata.eligible && <p role="status">Cover requires an enabled Singapore internal account with a department. Missing directory values need administrator assistance.</p>}
    {metadata.groupError && <p role="status">{metadata.groupError}</p>}
    <form onSubmit={submit}><fieldset disabled={mutation.isPending} className="write-fields"><legend className="sr-only">Unavailable period details</legend>
      <PeriodFields value={window} onChange={setWindow} timed={metadata.periodTimes === true} original={initial} />
      <label className="check"><input type="checkbox" checked={arrange} disabled={!metadata.eligible || Boolean(metadata.groupError)} onChange={event => setArrange(event.target.checked)} />Arrange cover for my assigned approvals and reviews</label>
      {arrange && <CoverSelection api={api} metadata={metadata} ownerId={ownerId} window={window} covers={covers} onChange={setCovers} />}
      <label>{managed ? 'Administrative reason (required)' : 'Change reason (optional)'}<textarea maxLength={500} required={managed} value={reason} onChange={event => setReason(event.target.value)} /><span>Use a brief operational reason. Do not enter medical or sensitive leave details.</span></label>
      {(validation || mutation.isError) && <p role="alert">{validation || writeMessage(mutation.error)}</p>}
      <div className="actions"><button className="secondary" type="submit" disabled={mutation.isPending}>{mutation.isPending ? 'Saving…' : 'Save unavailable period'}</button>{onClose && <button type="button" disabled={mutation.isPending} onClick={onClose}>Close editor</button>}</div>
      </fieldset>
    </form>
  </section>
}
