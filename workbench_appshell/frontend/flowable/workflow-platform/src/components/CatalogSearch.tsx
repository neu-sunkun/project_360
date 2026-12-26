import { useState } from 'react'
import './catalogSearch.css'

export type CatalogFilters = { name: string; status: string }

export function CatalogSearch({ nameLabel, statuses, onSearch, preserveStatus = false }: Readonly<{
  nameLabel: string
  statuses: string[]
  onSearch(filters: CatalogFilters): void
  preserveStatus?: boolean
}>) {
  const [name, setName] = useState('')
  const [status, setStatus] = useState('')
  // Options come from the complete list, before applying either search field.
  const choices = preserveStatus && status && !statuses.includes(status) ? [...statuses, status].sort() : statuses
  const availableStatus = choices.includes(status) ? status : ''

  return <form className="card catalog-search" aria-label={`Search by ${nameLabel.toLowerCase()} and status`} onSubmit={(event) => {
    event.preventDefault()
    onSearch({ name: name.trim().toLowerCase(), status: availableStatus })
  }}>
    <label>{nameLabel}<input type="search" value={name} onChange={(event) => setName(event.target.value)} /></label>
    <label>Status<select value={availableStatus} onChange={(event) => setStatus(event.target.value)}>
      <option value="">All statuses</option>
      {choices.map((value) => <option key={value} value={value}>{value}</option>)}
    </select></label>
    <div className="catalog-search-actions">
      <button type="button" className="reject-button" onClick={() => {
        setName('')
        setStatus('')
        onSearch({ name: '', status: '' })
      }}>Clear</button>
      <button type="submit" className="primary-button">Search</button>
    </div>
  </form>
}
