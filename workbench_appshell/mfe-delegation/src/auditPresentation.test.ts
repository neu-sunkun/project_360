import { describe, expect, it } from 'vitest'
import type { Audit } from './api'
import { auditSnapshot } from './auditPresentation'

const owner = 'entra-11111111-1111-1111-1111-111111111111-22222222-2222-2222-2222-222222222222'
const delegate = 'entra-11111111-1111-1111-1111-111111111111-33333333-3333-3333-3333-333333333333'
const event = { ownerId: owner, ownerName: 'Fixture Original', delegateId: delegate, delegateName: 'Fixture Delegate', actorId: 'system', actorName: 'Delegation scheduler', periodFromDate: '2026-10-16', periodToDate: '2026-10-18' } as Audit

describe('Readable audit snapshots', () => {
  it('shows assignment names and business fields while retaining the original raw evidence', () => {
    const values = { originalAssignee: owner, effectiveAssignee: delegate, groupId: '10000000-0000-0000-0000-000000000001', department: 'Fixture Finance', status: 'ACTIVE', automaticCoverRemoved: false, taskId: 'technical-task' }
    const saved = structuredClone(values)
    expect(auditSnapshot(values, event)).toEqual({ 'Original user': 'Fixture Original', 'Assigned to': 'Fixture Delegate', Department: 'Fixture Finance', Status: 'Active', 'Automatic cover removed': 'No' })
    expect(values).toEqual(saved)
  })
  it('uses names saved in each nested cover and keeps before/after dates separate', () => {
    const oldDelegate = 'entra-11111111-1111-1111-1111-111111111111-44444444-4444-4444-4444-444444444444'
    const before = { fromDate: '2026-10-15', toDate: '2026-10-17', covers: [{ id: 'rule-reference', delegateId: oldDelegate, delegateName: 'Previous Delegate', groupName: 'Finance approvers', periodId: 'period-reference' }] }
    const after = { fromDate: '2026-10-16', toDate: '2026-10-18', cover: { delegateId: delegate, delegateName: 'Fixture Delegate', groupName: 'Finance approvers' } }
    expect(auditSnapshot(before, event)).toEqual({ 'From date': '15 Oct 2026', 'To date': '17 Oct 2026', Covers: [{ Delegate: 'Previous Delegate', 'Approval group': 'Finance approvers' }] })
    expect(auditSnapshot(after, event)).toEqual({ 'From date': '16 Oct 2026', 'To date': '18 Oct 2026', Cover: { Delegate: 'Fixture Delegate', 'Approval group': 'Finance approvers' } })
  })
  it('never guesses names for unknown assignments or exposes technical-only metadata', () => {
    expect(auditSnapshot({ effectiveAssignee: 'unknown-user', originalAssignee: '', traceId: 'trace-reference', periodId: 'period-reference', opaque: { secretId: owner } }, event)).toEqual({ 'Assigned to': 'Name unavailable', 'Original user': 'Unassigned' })
    expect(auditSnapshot({ unavailablePeriodId: 'period-reference' }, event)).toEqual({})
    expect(auditSnapshot({}, event)).toEqual({})
  })
})
