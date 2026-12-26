import type { Audit } from './api'

// All outcomes emitted by the current Workflow Service delegation audit producers.
export const auditStatuses = [
  ['ACTIVE', 'Active'], ['NEEDS_ATTENTION', 'Needs attention'], ['SUCCEEDED', 'Succeeded'],
  ['RETURNED', 'Returned'], ['SUPERSEDED', 'Superseded'], ['APPROVED', 'Approved'],
  ['REJECTED', 'Rejected'], ['REVIEWED', 'Reviewed'], ['CLOSED', 'Closed'], ['SKIPPED', 'Skipped'],
] as const

export function auditDate(value: unknown): string | null {
  if (typeof value !== 'string' || !/^\d{4}-\d{2}-\d{2}$/.test(value)) return null
  const date = new Date(value + 'T00:00:00+08:00')
  if (!Number.isFinite(date.getTime())) return null
  return new Intl.DateTimeFormat('en-SG', { dateStyle: 'medium', timeZone: 'Asia/Singapore' }).format(date)
}

const identity = /[\da-f]{8}-[\da-f]{4}-[\da-f]{4}-[\da-f]{4}-[\da-f]{12}/i
const text = (value: unknown): value is string => typeof value === 'string' && !!value.trim() && !identity.test(value)
const object = (value: unknown): value is Record<string, unknown> => !!value && typeof value === 'object' && !Array.isArray(value)
const words = (value: string) => value.toLowerCase().replaceAll('_', ' ').replace(/^./, first => first.toUpperCase())
function auditTime(key: string, value: unknown): Record<string, unknown> {
  if (typeof value !== 'string' || !Number.isFinite(Date.parse(value))) return {}
  const time = new Intl.DateTimeFormat('en-SG', { dateStyle: 'medium', timeStyle: 'short', timeZone: 'Asia/Singapore' }).format(new Date(value))
  return { [key === 'startsAt' ? 'Start time (Singapore)' : 'End time (Singapore)']: time }
}

/** Render only known business fields; never copy raw identity/reference fields into the view. */
export function auditSnapshot(snapshot: Record<string, unknown>, event: Audit): Record<string, unknown> {
  const names = new Map<string, string>()
  const remember = (id: unknown, name: unknown) => { if (typeof id === 'string' && text(name) && name !== id) names.set(id, name) }
  remember(event.ownerId, event.ownerName); remember(event.delegateId, event.delegateName); remember(event.actorId, event.actorName)
  const collect = (value: Record<string, unknown>) => {
    remember(value.ownerId, value.ownerName); remember(value.delegateId, value.delegateName)
    if (object(value.cover)) collect(value.cover)
    if (Array.isArray(value.covers)) value.covers.filter(object).forEach(collect)
  }
  collect(snapshot)
  const people: Record<string, string> = { ownerId: 'Original user', originalAssignee: 'Original user', delegateId: 'Delegate', effectiveAssignee: 'Assigned to', assignee: 'Assigned to' }
  const labels: Record<string, string> = { ownerName: 'Original user', delegateName: 'Delegate', groupName: 'Approval group', department: 'Department', country: 'Country', timezone: 'Timezone', taskName: 'Task' }
  const states: Record<string, string> = { status: 'Status', decision: 'Decision', code: 'Reason', executionOrigin: 'Execution origin' }
  const flags: Record<string, string> = { cancelled: 'Cancelled', automaticCoverRemoved: 'Automatic cover removed', retired: 'Retired', allDay: 'All day' }
  const field = (key: string, value: unknown): Record<string, unknown> => {
    if (people[key] && typeof value === 'string') return { [people[key]]: personName(value) }
    if (labels[key] && text(value)) return { [labels[key]]: value }
    if (states[key] && text(value)) return { [states[key]]: words(value) }
    if (flags[key] && typeof value === 'boolean') return { [flags[key]]: value ? 'Yes' : 'No' }
    return structuredField(key, value)
  }
  const personName = (value: string): string => {
    if (!value) return 'Unassigned'
    return names.get(value) || 'Name unavailable'
  }
  const structuredField = (key: string, value: unknown): Record<string, unknown> => {
    if (key === 'revision' && typeof value === 'number') return { Revision: value }
    if (key === 'fromDate' || key === 'toDate') {
      const date = auditDate(value)
      return date ? { [key === 'fromDate' ? 'From date' : 'To date']: date } : {}
    }
    if (key === 'startsAt' || key === 'endsAt') return auditTime(key, value)
    if (key === 'cover' && object(value)) return { Cover: project(value) }
    if (key === 'covers' && Array.isArray(value)) return { Covers: value.filter(object).map(project) }
    return {}
  }
  const project = (values: Record<string, unknown>): Record<string, unknown> => Object.assign({}, ...Object.entries(values).map(([key, value]) => field(key, value)))
  return project(snapshot)
}
