import { DirectoryUserName, DirectoryUserNames, isEntraUserId } from './DirectoryUserName'

interface Props {
  data: Record<string, unknown>
  caption?: string
  emptyMessage?: string
}

export function CaseDataTable({ data, caption = 'Case data', emptyMessage = 'No case data was provided.' }: Props) {
  const entries = Object.entries(data)
  if (entries.length === 0) return <p className="card case-data-empty">{emptyMessage}</p>

  return <DirectoryUserNames><div className="card case-data-card">
    <table className="case-data-table">
      <caption className="sr-only">{caption}</caption>
      <thead><tr><th scope="col">Field</th><th scope="col">Value</th></tr></thead>
      <tbody><DataRows entries={entries} /></tbody>
    </table>
  </div></DirectoryUserNames>
}

function DataRows({ entries }: { entries: Array<[string, unknown]> }) {
  return <>{entries.map(([key, value]) => <tr key={key}>
    <th className="case-data-field" scope="row">{fieldLabel(key)}</th>
    <td><DataValue value={value} label={fieldLabel(key)} /></td>
  </tr>)}</>
}

function DataValue({ value, label }: { value: unknown; label: string }) {
  if (value === null || value === undefined || value === '') return <span className="muted">Not provided</span>
  if (typeof value === 'boolean') return <span>{value ? 'Yes' : 'No'}</span>
  if (typeof value === 'number') return <span>{value.toLocaleString()}</span>
  if (typeof value === 'string') return <span className="case-data-text">
    {isEntraUserId(value) ? <DirectoryUserName id={value} /> : value}
  </span>

  if (Array.isArray(value)) {
    if (value.length === 0) return <span className="muted">None</span>
    return <ol className="case-data-list">
      {value.map((item, index) => <li key={`${label}-${index}`}>
        {isRecord(item)
          ? <NestedTable data={item} label={`${label} item ${index + 1}`} />
          : <DataValue value={item} label={`${label} item ${index + 1}`} />}
      </li>)}
    </ol>
  }

  if (isRecord(value)) return <NestedTable data={value} label={`${label} details`} />
  return <span className="case-data-text">{String(value)}</span>
}

function NestedTable({ data, label }: { data: Record<string, unknown>; label: string }) {
  const entries = Object.entries(data)
  if (entries.length === 0) return <span className="muted">None</span>
  return <div className="case-data-nested">
    <table className="case-data-table" aria-label={label}>
      <tbody><DataRows entries={entries} /></tbody>
    </table>
  </div>
}

function isRecord(value: unknown): value is Record<string, unknown> {
  return typeof value === 'object' && value !== null && !Array.isArray(value)
}

function fieldLabel(value: string) {
  const words = value.replace(/([a-z0-9])([A-Z])/g, '$1 $2').replaceAll('_', ' ').replaceAll('-', ' ').trim()
  if (!words) return 'Value'
  return words.split(/\s+/).map((word) => {
    const upper = word.toUpperCase()
    if (['ID', 'API', 'URL'].includes(upper)) return upper
    return word[0].toUpperCase() + word.slice(1)
  }).join(' ')
}
