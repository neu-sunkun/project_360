import { useEffect, useRef, useState } from 'react'
import { api } from '../api/client'
import type { DirectoryPage, DirectoryUser } from '../api/types'

export function DirectoryUserPicker({ onSelect, onClose, onClear, errorMessage }: {
  onSelect(user: DirectoryUser): void
  onClose(): void
  onClear?(): void
  errorMessage?: string
}) {
  const [search, setSearch] = useState('')
  const [term, setTerm] = useState('')
  const [page, setPage] = useState(0)
  const [searchVersion, setSearchVersion] = useState(0)
  const [result, setResult] = useState<DirectoryPage | null>(null)
  const [error, setError] = useState('')
  const [busy, setBusy] = useState(false)
  const cursors = useRef<Record<number, string>>({})
  const immediate = useRef(true)
  const input = useRef<HTMLInputElement>(null)
  useEffect(() => { input.current?.focus() }, [])
  useEffect(() => {
    let active = true
    setBusy(true); setError(''); setResult(null)
    function load() {
      const request = cursors.current[page]
        ? api.listDirectoryUsers(term, page, 10, cursors.current[page])
        : api.listDirectoryUsers(term, page, 10)
      request.then(value => { if (active) {
        setResult(value)
        if (value.nextCursor) cursors.current[page + 1] = value.nextCursor
      } })
        .catch(reason => { if (active) setError(errorMessage || (reason instanceof Error ? reason.message : 'Could not load users')) })
        .finally(() => { if (active) setBusy(false) })
    }
    const timer = immediate.current ? undefined : window.setTimeout(load, 300)
    if (immediate.current) load()
    immediate.current = false
    return () => { active = false; window.clearTimeout(timer) }
  }, [term, page, searchVersion, errorMessage])
  function startSearch() {
    immediate.current = true
    cursors.current = {}; setPage(0); setTerm(search.trim()); setSearchVersion(value => value + 1)
  }
  function changeSearch(value: string) {
    setSearch(value)
    if (value.trim() === term) return
    immediate.current = false
    cursors.current = {}; setPage(0); setTerm(value.trim())
  }
  function changePage(offset: number) {
    immediate.current = true
    setPage(value => value + offset)
  }
  return <section className="directory-user-picker" role="dialog" aria-label="Select directory user"
    onKeyDown={event => { if (event.key === 'Escape') onClose() }}>
    <div className="directory-picker-heading"><h2>Select user</h2><button type="button" onClick={onClose}>Close</button></div>
    <p className="help">{result?.provider === 'local'
      ? 'Local test directory. These users are not sign-in accounts. Emails go to the local test inbox.'
      : result?.provider === 'entra' ? 'Microsoft Entra directory. Type part of a name in its displayed order, or the start of an email or sign-in name. Results update as you type.'
        : 'Type a name or email to search the configured directory. Results update as you type. Select a user with an email address.'}</p>
    {onClear && <button type="button" onClick={onClear}>Clear selection</button>}
    <div role="search">
      <label>Search users<input ref={input} value={search} maxLength={200} onChange={event => changeSearch(event.target.value)}
        onKeyDown={event => { if (event.key === 'Enter') { event.preventDefault(); startSearch() } }} /></label>
      <button type="button" onClick={startSearch}>Search</button>
    </div>
    {busy && <p role="status">Loading users…</p>}
    {error && <p role="alert">{error}</p>}
    {result && <>
      <ul className="directory-user-list">{result.items.map(user => <li key={user.id}>
        <button className="directory-user-choice" type="button" disabled={!user.enabled || !user.email}
          onClick={() => onSelect(user)} aria-label={`Select ${user.name}`}>
          <span><strong>{user.name}</strong><span>{user.email || 'No email address available'}</span></span>
          <span aria-hidden="true">Select</span>
        </button>
      </li>)}</ul>
      {result.items.length === 0 && <p>{result.provider === 'entra' && result.nextCursor
        ? 'No matching users on this page. Use Next to check more results.' : 'No matching users.'}</p>}
      <div className="directory-picker-pages">
        <button type="button" disabled={busy || page === 0} onClick={() => changePage(-1)}>Previous</button>
        <span>Page {page + 1}</span>
        <button type="button" disabled={busy || (result.provider === 'entra' ? !result.nextCursor : (page + 1) * result.size >= result.totalElements)}
          onClick={() => changePage(1)}>Next</button>
      </div>
    </>}
  </section>
}
