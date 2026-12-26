import { createContext, useContext, useEffect, useState, type ReactNode } from 'react'
import { entraDisplayName, isEntraUserId } from '../../../flowable-shared-components/src/components/DirectoryUserName'
type Lookup = (id: string) => Promise<string | null>
const Names = createContext<Lookup | null>(null)

// This independently built module uses the authenticated Workflow directory, never Graph directly.
export function DirectoryUserNames({ children, base, fetcher }: {
  children: ReactNode; base: string; fetcher: (input: string, init?: RequestInit) => Promise<Response>
}) {
  const [resolver] = useState(() => {
    const cache = new Map<string, Promise<string | null>>()
    const lanes = Array.from({ length: 5 }, () => Promise.resolve<string | null>(null))
    let next = 0
    let active = true
    const lookup: Lookup = id => {
      const cached = cache.get(id)
      if (cached) return cached
      const lane = next++ % lanes.length
      const result = lanes[lane].then(async () => {
        if (!active) return null
        const response = await fetcher(`${base.replace(/\/$/, '')}/directory/users/${encodeURIComponent(id)}`)
        if (!response.ok) return null
        const user = await response.json() as { name?: string }
        return user.name?.trim() || null
      }).catch(() => null)
      cache.set(id, result); lanes[lane] = result
      return result
    }
    return { lookup, setActive(value: boolean) { active = value } }
  })
  useEffect(() => { resolver.setActive(true); return () => resolver.setActive(false) }, [resolver])
  return <Names.Provider value={resolver.lookup}>{children}</Names.Provider>
}

export function DirectoryUserName({ id }: { id: string }) {
  const lookup = useContext(Names)
  const [result, setResult] = useState<{ id: string; name: string | null }>()
  useEffect(() => {
    if (!lookup || !isEntraUserId(id)) return
    let active = true
    void lookup(id).then(name => { if (active) setResult({ id, name }) })
    return () => { active = false }
  }, [id, lookup])
  if (!isEntraUserId(id)) return <>{id}</>
  return <span>{result?.id === id ? entraDisplayName(result.name) : 'Loading user name…'}</span>
}
