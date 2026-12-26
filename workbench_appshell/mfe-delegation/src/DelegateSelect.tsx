import { useEffect, useId, useRef, useState, type KeyboardEvent } from 'react'
import { useQuery } from '@tanstack/react-query'
import { type Api, type Profile, message, query } from './api'

type Props = {
  api: Api
  ownerId: string
  groupId: string
  fromDate: string
  toDate: string
  startsAt?: string
  endsAt?: string
  selectedId: string
  selectedName: string
  onSelect(person: Profile): void
}

function navigationIndex(key: string, current: number, length: number): number {
  switch (key) {
    case 'Home': return 0
    case 'End': return length - 1
    case 'ArrowDown': return (current + 1) % length
    default: return (current + length - 1) % length
  }
}

export function DelegateSelect({ api, ownerId, groupId, fromDate, toDate, startsAt, endsAt, selectedId, selectedName, onSelect }: Readonly<Props>) {
  const id = useId()
  const container = useRef<HTMLDivElement>(null)
  const trigger = useRef<HTMLButtonElement>(null)
  const input = useRef<HTMLInputElement>(null)
  const list = useRef<HTMLDivElement>(null)
  const [open, setOpen] = useState(false)
  const [search, setSearch] = useState('')
  const [term, setTerm] = useState('')
  const [cursors, setCursors] = useState([''])
  const [page, setPage] = useState(0)
  const [active, setActive] = useState(0)
  const searching = search.trim() !== term
  const people = useQuery({
    queryKey: ['delegation', 'candidates', ownerId, groupId, term, cursors[page], fromDate, toDate, startsAt, endsAt],
    queryFn: ({ signal }) => api<{ items: Profile[]; nextCursor: string | null }>('/candidates' + query({ ownerId, groupId, search: term, cursor: cursors[page], fromDate, toDate, startsAt, endsAt }), { signal }),
    enabled: open,
  })
  const items = searching ? [] : people.data?.items ?? []
  const activeIndex = Math.min(active, items.length - 1)
  const busy = searching || people.isPending

  useEffect(() => {
    if (search.trim() === term) return
    const timer = setTimeout(() => { setTerm(search.trim()); setCursors(['']); setPage(0); setActive(0) }, 300)
    return () => clearTimeout(timer)
  }, [search, term])

  useEffect(() => {
    if (!open) return
    input.current?.focus()
    const outside = (event: PointerEvent) => {
      if (container.current && !event.composedPath().includes(container.current)) setOpen(false)
    }
    document.addEventListener('pointerdown', outside, true)
    return () => document.removeEventListener('pointerdown', outside, true)
  }, [open])

  useEffect(() => {
    const option = list.current?.children.item(activeIndex) as HTMLElement | null
    option?.scrollIntoView?.({ block: 'nearest' })
  }, [activeIndex, people.data])

  function close() { setOpen(false); trigger.current?.focus() }
  function choose(person: Profile) { onSelect(person); close() }
  function keyboard(event: KeyboardEvent<HTMLInputElement>) {
    if (event.nativeEvent.isComposing) return
    if (['ArrowDown', 'ArrowUp', 'Home', 'End'].includes(event.key) && items.length) {
      // Home/End retain their normal editing behavior when there is a search term.
      if ((event.key === 'Home' || event.key === 'End') && search) return
      event.preventDefault()
      setActive(navigationIndex(event.key, activeIndex, items.length))
    }
    if (event.key === 'Enter') {
      event.preventDefault()
      if (!busy && activeIndex >= 0) choose(items[activeIndex])
    }
  }

  return <div className="delegate-select" ref={container}
    onBlur={event => { if (!event.currentTarget.contains(event.relatedTarget as Node | null)) setOpen(false) }}
    onKeyDown={event => { if (event.key === 'Escape' && open) { event.preventDefault(); event.stopPropagation(); close() } }}>
    <label id={id + '-label'} htmlFor={id + '-trigger'}>Primary delegate</label>
    <button ref={trigger} id={id + '-trigger'} type="button" className="delegate-trigger"
      aria-labelledby={id + '-label ' + id + '-value'} aria-haspopup="listbox" aria-expanded={open}
      aria-controls={open ? id + '-list' : undefined} onClick={() => setOpen(!open)}
      onKeyDown={event => { if (event.key === 'ArrowDown') { event.preventDefault(); setOpen(true) } }}>
      <span id={id + '-value'}>{selectedName || 'Select a delegate'}</span><span aria-hidden="true">⌄</span>
    </button>
    {open && <div className="delegate-popup">
      <label className="delegate-search" htmlFor={id + '-search'}>Search delegates
        <input ref={input} id={id + '-search'} role="combobox" aria-autocomplete="list" autoComplete="off"
          aria-expanded="true" aria-controls={id + '-list'} aria-describedby={id + '-help'}
          aria-activedescendant={activeIndex >= 0 && !busy ? id + '-option-' + activeIndex : undefined}
          placeholder="Search by name or email" value={search} maxLength={100}
          onChange={event => { setSearch(event.target.value); setActive(0) }} onKeyDown={keyboard} />
      </label>
      <p id={id + '-help'} className="delegate-help">Use ↑ and ↓ to browse, Enter to select, Esc to close.</p>
      {busy && <p role="status" className="delegate-status">Searching eligible colleagues…</p>}
      {!searching && people.isError && <div className="delegate-status" role="alert">{message(people.error)} <button type="button" onClick={() => people.refetch()}>Retry search</button></div>}
      {!busy && !people.isError && !items.length && <p role="status" className="delegate-status">No eligible colleagues on this page. Try another search{people.data?.nextCursor ? ' or the next page' : ''}.</p>}
      <div ref={list} id={id + '-list'} role="listbox" aria-label="Eligible delegates" aria-busy={busy} className="delegate-options">
        {!busy && items.map((person, index) => <div key={person.id} id={id + '-option-' + index}
          role="option" aria-selected={person.id === selectedId} className={'delegate-option' + (activeIndex === index ? ' active' : '')}
          onPointerMove={() => setActive(index)} onMouseDown={event => event.preventDefault()} onClick={() => choose(person)}>
          <span><strong>{person.name}</strong><span className="delegate-email">{person.email || 'Email not supplied'}</span></span>
          {person.id === selectedId && <span aria-label="Selected">✓</span>}
        </div>)}
      </div>
      {!busy && !people.isError && <div className="delegate-paging"><span>Page {page + 1}</span>
        {page > 0 && <button type="button" onClick={() => { setPage(page - 1); setActive(0); input.current?.focus() }}>Previous delegates</button>}
        {people.data?.nextCursor && <button type="button" onClick={() => { setCursors([...cursors.slice(0, page + 1), people.data!.nextCursor!]); setPage(page + 1); setActive(0); input.current?.focus() }}>Next delegates</button>}
      </div>}
    </div>}
  </div>
}
