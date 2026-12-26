import type { Period } from './api'

export type PeriodWindow = { fromDate: string; toDate: string; fromTime: string; toTime: string; allDay: boolean }

export function singaporeInput(value: string): string {
  const instant = Date.parse(value)
  return Number.isFinite(instant) ? new Date(instant + 8 * 60 * 60 * 1000).toISOString().slice(0, 16) : ''
}

export function initialWindow(period?: Period, now = new Date()): PeriodWindow {
  const start = singaporeInput(period?.startsAt ?? '')
  const end = singaporeInput(period?.endsAt ?? '')
  const timed = period?.allDay === false
  const current = singaporeInput(now.toISOString())
  const next = singaporeInput(new Date(now.getTime() + 60000).toISOString())
  return {
    fromDate: timed ? start.slice(0, 10) : period?.fromDate ?? '', toDate: timed ? end.slice(0, 10) : period?.toDate ?? '',
    fromTime: start.slice(11) || current.slice(11),
    toTime: end.slice(11) || next.slice(11),
    allDay: period?.allDay ?? true,
  }
}

function instant(date: string, time: string): string | undefined {
  if (!/^\d{4}-\d{2}-\d{2}$/.test(date) || !/^\d{2}:\d{2}$/.test(time)) return undefined
  const value = `${date}T${time}:00+08:00`
  const parsed = Date.parse(value)
  if (!Number.isFinite(parsed) || singaporeInput(value) !== `${date}T${time}`) return undefined
  return new Date(parsed).toISOString()
}

export function endAfterStart(window: PeriodWindow): PeriodWindow {
  if (window.allDay) return window
  const start = instant(window.fromDate, window.fromTime)
  if (!start) return window
  const end = singaporeInput(new Date(Date.parse(start) + 60000).toISOString())
  return { ...window, toDate: end.slice(0, 10), toTime: end.slice(11) }
}

export function currentTimedWindow(window: PeriodWindow, now = new Date()): PeriodWindow {
  const current = singaporeInput(now.toISOString())
  return endAfterStart({ ...window, allDay: false, fromDate: window.fromDate || current.slice(0, 10), fromTime: current.slice(11) })
}

export function periodPayload(window: PeriodWindow) {
  if (window.allDay) return { fromDate: window.fromDate, toDate: window.toDate, allDay: true }
  return { startsAt: instant(window.fromDate, window.fromTime), endsAt: instant(window.toDate, window.toTime), allDay: false }
}

export function periodValidation(window: PeriodWindow): string {
  if (!window.fromDate || !window.toDate || window.fromDate > window.toDate) return 'Enter From and To dates in order.'
  if (window.allDay) return ''
  const { startsAt, endsAt } = periodPayload(window)
  if (!startsAt || !endsAt || startsAt >= endsAt) return 'End time must be later than start time (Asia/Singapore).'
  return ''
}

export function periodRange(period: Period): string {
  if (period.allDay !== false || !period.startsAt || !period.endsAt) return `${period.fromDate} – ${period.toDate} (whole days, Asia/Singapore)`
  return exactRange(period.startsAt, period.endsAt)
}

export function exactRange(startsAt: string, endsAt: string): string {
  const format = new Intl.DateTimeFormat('en-SG', { dateStyle: 'medium', timeStyle: 'short', timeZone: 'Asia/Singapore' })
  return `${format.format(new Date(startsAt))} – ${format.format(new Date(endsAt))} (Asia/Singapore, end exclusive)`
}
