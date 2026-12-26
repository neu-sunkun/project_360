import { describe, it, expect } from 'vitest'
import { currentTimedWindow, endAfterStart, exactRange, initialWindow, periodPayload, periodValidation, singaporeInput } from './periodTiming'

describe('Singapore period timing', () => {
  it('uses the current Singapore minute and preserves a selected future start date', () => {
    const now = new Date('2099-10-21T03:25:45Z')
    const empty = initialWindow(undefined, now)
    expect(empty).toMatchObject({ allDay: true, fromDate: '', toDate: '', fromTime: '11:25', toTime: '11:26' })
    expect(currentTimedWindow(empty, now)).toEqual({ allDay: false, fromDate: '2099-10-21', toDate: '2099-10-21', fromTime: '11:25', toTime: '11:26' })
    expect(currentTimedWindow({ ...empty, fromDate: '2099-10-23' }, now)).toMatchObject({ fromDate: '2099-10-23', toDate: '2099-10-23', fromTime: '11:25', toTime: '11:26' })
  })
  it.each([['2099-10-21', '2099-10-22'], ['2099-12-31', '2100-01-01'], ['2096-02-28', '2096-02-29']])('moves the end to the next date after %s at 23:59', (fromDate, toDate) => {
    const window = { fromDate, toDate: fromDate, fromTime: '23:59', toTime: '12:00', allDay: false }
    expect(endAfterStart(window)).toMatchObject({ toDate, toTime: '00:00' })
  })
  it('keeps incomplete starts and all-day dates unchanged', () => {
    const allDay = { fromDate: '2099-10-21', toDate: '2099-10-25', fromTime: '11:25', toTime: '11:26', allDay: true }
    expect(endAfterStart(allDay)).toEqual(allDay)
    const incomplete = { ...allDay, allDay: false, fromTime: '' }
    expect(endAfterStart(incomplete)).toEqual(incomplete)
  })
  it('converts explicit Singapore times independently of browser timezone', () => {
    const window = { fromDate: '2099-10-21', toDate: '2099-10-21', fromTime: '09:00', toTime: '15:30', allDay: false }
    expect(periodPayload(window)).toEqual({ startsAt: '2099-10-21T01:00:00.000Z', endsAt: '2099-10-21T07:30:00.000Z', allDay: false })
    expect(singaporeInput('2099-10-21T01:00:00Z')).toBe('2099-10-21T09:00')
    expect(exactRange('2099-10-21T01:00:00Z', '2099-10-21T07:30:00Z')).toContain('Asia/Singapore, end exclusive')
  })
  it('preserves legacy all-day payloads and rejects equal/reversed times', () => {
    const window = { ...initialWindow(), fromDate: '2099-10-21', toDate: '2099-10-21', fromTime: '09:00', toTime: '09:00' }
    expect(periodPayload(window)).toEqual({ fromDate: '2099-10-21', toDate: '2099-10-21', allDay: true })
    expect(periodValidation({ ...window, allDay: false })).toContain('later')
    expect(periodValidation({ ...window, allDay: false, toTime: '08:30' })).toContain('later')
    expect(periodValidation({ ...window, allDay: false, toTime: '10:00' })).toBe('')
  })
  it('rejects calendar dates that JavaScript would otherwise normalise', () => {
    expect(periodValidation({ fromDate: '2099-02-30', toDate: '2099-03-01', fromTime: '09:00', toTime: '10:00', allDay: false })).toContain('later')
  })
  it('keeps a timed midnight end on the following date when editing', () => {
    const window = initialWindow({ id: 'fixture', ownerId: 'fixture-owner', ownerName: 'Fixture', fromDate: '2099-10-21', toDate: '2099-10-21', status: 'SCHEDULED', revision: 1, cancelled: false, covers: [], allDay: false, startsAt: '2099-10-21T01:00:00Z', endsAt: '2099-10-21T16:00:00Z' })
    expect(window.toDate).toBe('2099-10-22')
    expect(window.toTime).toBe('00:00')
  })
})
