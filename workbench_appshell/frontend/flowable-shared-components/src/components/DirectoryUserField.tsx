import { useRef, useState } from 'react'
import type { DirectoryUser } from '../api/types'
import { DirectoryUserPicker } from './DirectoryUserPicker'
import { DirectoryUserName, DirectoryUserNames, isEntraUserId, useDirectoryUserName } from './DirectoryUserName'

interface Props {
  label: string; value: string; placeholder: string; readOnly: boolean
  onChange(value: string): void
  onSelect(user: DirectoryUser): void
}

export function DirectoryUserField(props: Props) {
  return <DirectoryUserNames><DirectoryUserFieldContent {...props} /></DirectoryUserNames>
}

function DirectoryUserFieldContent({ label, value, placeholder, readOnly, onChange, onSelect }: Props) {
  const [picking, setPicking] = useState(false)
  const [selectedUser, setSelectedUser] = useState<DirectoryUser | null>(null)
  const browse = useRef<HTMLButtonElement>(null)
  const input = useRef<HTMLInputElement>(null)
  const entraUser = isEntraUserId(value)
  const resolvedName = useDirectoryUserName(entraUser ? value : '')
  const displayValue = entraUser ? (selectedUser?.id === value ? selectedUser.name : resolvedName) : value
  function close() { setPicking(false); browse.current?.focus() }
  function clear() { setSelectedUser(null); onChange(''); input.current?.focus() }
  if (readOnly && entraUser) return <div className="directory-user-field readonly-property" role="group" aria-label={label}>
    <span>{label}</span><strong><DirectoryUserName id={value} /></strong>
  </div>
  return <div className="directory-user-field">
    <label>{label}<input ref={input} value={displayValue} placeholder={placeholder} readOnly={readOnly || entraUser}
      title={entraUser ? value : undefined}
      onChange={event => { if (!readOnly && !entraUser) onChange(event.target.value) }} /></label>
    {!readOnly && <button ref={browse} className="directory-browse" type="button" onClick={() => setPicking(true)}
      aria-label={`Browse users for ${label}`}>Browse users</button>}
    {!readOnly && entraUser && <button className="directory-browse" type="button" onClick={clear}
      aria-label={`Clear selection for ${label}`}>Clear selection</button>}
    {picking && !readOnly && <DirectoryUserPicker onClose={close} onSelect={user => { setSelectedUser(user); onSelect(user); close() }} />}
  </div>
}
