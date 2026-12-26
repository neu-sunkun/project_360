import { createContext, Fragment, useContext, useEffect, useState, type ReactNode } from 'react'
import { api } from '../api/client'
import { assigneeDisplayName } from '../case/testAssignees'

const uuid = '[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}'
const entraId = new RegExp(`^entra-${uuid}-${uuid}$`, 'i')
export function isEntraUserId(value: string) { return entraId.test(value) }
const objectId = new RegExp(`^${uuid}$`, 'i')

export function entraDisplayName(value: string | null | undefined) {
  const name = value?.trim()
  return name && !isEntraUserId(name) && !objectId.test(name) ? name : 'Unknown user'
}

type Lookup = (id: string) => Promise<string | null>
const NamesContext = createContext<Lookup | null>(null)

/** Names are cached only within this mounted view; directory calls use the authenticated API. */
export function DirectoryUserNames({ children }: { children: ReactNode }) {
  const inherited = useContext(NamesContext)
  return inherited ? children : <NamesProvider>{children}</NamesProvider>
}

function NamesProvider({ children }: { children: ReactNode }) {
  const [resolver] = useState(() => {
    const names = new Map<string, Promise<string | null>>()
    const lanes: Array<Promise<string | null>> = Array.from({ length: 5 }, () => Promise.resolve(null))
    let next = 0
    let active = true
    const lookup: Lookup = (id) => {
      const existing = names.get(id)
      if (existing) return existing
      const lane = next++ % lanes.length
      const result = lanes[lane].then(async () => {
        if (!active) return null
        const user = await api.getDirectoryUser(id)
        return user.name?.trim() || null
      }).catch(() => null)
      names.set(id, result)
      lanes[lane] = result
      return result
    }
    return { lookup, setActive(value: boolean) { active = value } }
  })
  useEffect(() => {
    resolver.setActive(true)
    return () => resolver.setActive(false)
  }, [resolver])
  return <NamesContext.Provider value={resolver.lookup}>{children}</NamesContext.Provider>
}

export function DirectoryUserName({ id, hideId = false }: { id: string; hideId?: boolean }) {
  const lookup = useContext(NamesContext)
  if (!isEntraUserId(id)) return <>{assigneeDisplayName(id)}</>
  return lookup ? <ResolvedName id={id} lookup={lookup} hideId={hideId} />
    : <DirectoryUserNames><DirectoryUserName id={id} hideId={hideId} /></DirectoryUserNames>
}

function ResolvedName({ id, lookup, hideId }: { id: string; lookup: Lookup; hideId: boolean }) {
  const name = useResolvedUserName(id, lookup, hideId)
  return <span className="directory-user-name" title={hideId ? undefined : id}>{name}</span>
}

export function useDirectoryUserLookup() { return useContext(NamesContext) }

export function useDirectoryUserName(id: string) {
  return useResolvedUserName(id, useContext(NamesContext))
}

function useResolvedUserName(id: string, lookup: Lookup | null, hideId = false) {
  const [result, setResult] = useState<{ id: string; name: string | null }>()
  useEffect(() => {
    if (!lookup || !isEntraUserId(id)) return
    let active = true
    void lookup(id).then(name => { if (active) setResult({ id, name }) })
    return () => { active = false }
  }, [id, lookup])
  if (!isEntraUserId(id)) return assigneeDisplayName(id)
  const name = result?.id === id ? result.name : undefined
  if (name === undefined) return 'Loading user name…'
  return hideId ? entraDisplayName(name) : name || id
}

/** Resolve identities embedded in readable audit sentences; do not rewrite the source. */
export function DirectoryUserText({ text }: { text: string }) {
  const parts = text.split(new RegExp(`(?<![a-z0-9_-])(entra-${uuid}-${uuid})(?![a-z0-9_-])`, 'ig'))
  return <>{parts.map((part, index) => <Fragment key={index}>{isEntraUserId(part)
    ? <DirectoryUserName id={part} /> : part}</Fragment>)}</>
}
