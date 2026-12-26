import { createContext, useContext, useLayoutEffect, useState, type MouseEvent, type ReactNode } from 'react'
import { Link, useLocation, useNavigate, useNavigationType } from 'react-router-dom'

interface Visit { key: string; pathname: string; to: string }
interface History { visits: Visit[]; index: number }
interface ReturnPage { to: string; label: string; delta: number }
const PreviousPage = createContext<ReturnPage | undefined>(undefined)

function pageLabel(path: string): string {
  if (path === '/workflow/workflows') return 'Workflows'
  if (path === '/workflow/decisions') return 'Decisions'
  if (path === '/workflow/workflows/review' || path === '/workflow/decisions/review') return 'Awaiting publication'
  if (/^\/workflow\/(workflows|decisions)\/[^/]+\/versions$/.test(path)) return 'Version history'
  if (/^\/workflow\/workflows\/[^/]+\/versions\/\d+$/.test(path)) return 'Workflow version'
  if (/^\/workflow\/decisions\/[^/]+\/versions\/\d+$/.test(path)) return 'Decision version'
  if (/^\/workflow\/workflows\/[^/]+\/edit$/.test(path)) return 'Workflow editor'
  if (/^\/workflow\/decisions\/[^/]+\/edit$/.test(path)) return 'Decision editor'
  if (path === '/workflow/executions') return 'Execution Monitor'
  if (path.startsWith('/workflow/processes/')) return 'Execution'
  if (path === '/workflow/dead-letters') return 'Workflow Incidents'
  if (path.startsWith('/workflow/case-configuration')) return 'Case configuration'
  if (path.startsWith('/workflow/business-calendars')) return 'Business calendars'
  if (path.startsWith('/workflow/email-templates')) return 'Email templates'
  return 'Previous page'
}

function recordVisit(history: History, visit: Visit, action: ReturnType<typeof useNavigationType>): History {
  if (history.visits[history.index]?.key === visit.key) return history
  const existing = history.visits.findIndex(item => item.key === visit.key)
  if (action === 'POP') return existing < 0 ? { visits: [visit], index: 0 } : { ...history, index: existing }
  const visits = history.visits.slice(0, history.index + (action === 'REPLACE' ? 0 : 1))
  visits.push(visit)
  // Navigation metadata stays in memory and is bounded for long-lived tabs.
  const bounded = visits.slice(-64)
  return { visits: bounded, index: bounded.length - 1 }
}

export function WorkflowNavigation({ children }: { children: ReactNode }) {
  const location = useLocation()
  const action = useNavigationType()
  const [history, setHistory] = useState<History>(() => ({ visits: [{ key: location.key, pathname: location.pathname,
    to: location.pathname + location.search + location.hash }], index: 0 }))
  useLayoutEffect(() => {
    setHistory(current => recordVisit(current, { key: location.key, pathname: location.pathname,
      to: location.pathname + location.search + location.hash }, action))
  }, [location, action])
  const current = history.visits.findIndex(visit => visit.key === location.key)
  let previous = current - 1
  // A filter/query update on the current screen is not a different page.
  while (previous >= 0 && history.visits[previous].pathname === location.pathname) previous--
  const visit = history.visits[previous]
  const back = visit?.pathname.startsWith('/workflow/')
    ? { to: visit.to, label: pageLabel(visit.pathname), delta: previous - current } : undefined
  return <PreviousPage.Provider value={back}>{children}</PreviousPage.Provider>
}

export function WorkflowBackLink({ to, children, className }: { to: string; children: ReactNode; className?: string }) {
  const back = useContext(PreviousPage)
  const navigate = useNavigate()
  function goBack(event: MouseEvent<HTMLAnchorElement>) {
    if (!back || event.button !== 0 || event.metaKey || event.ctrlKey || event.shiftKey || event.altKey) return
    event.preventDefault()
    navigate(back.delta)
  }
  return <Link to={back?.to ?? to} className={className} onClick={goBack}>
    {back ? `← ${back.label}` : children}
  </Link>
}
