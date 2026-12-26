import { act, render, screen, fireEvent, waitFor, within } from '@testing-library/react'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { beforeAll, afterAll, describe, it, expect, vi } from 'vitest'
import { App } from './App'
import { createApi } from './api'
import { mount, unmount } from './entry'

// JSDOM has no dialog top layer; model its open/close and initial focus only.
// Browser-native focus trapping and inert background still need browser acceptance.
beforeAll(() => {
  Object.defineProperties(HTMLDialogElement.prototype, {
    showModal: { configurable: true, value: function (this: HTMLDialogElement) { this.open = true; this.querySelector<HTMLElement>('[autofocus]')?.focus() } },
    close: { configurable: true, value: function (this: HTMLDialogElement) { this.open = false } },
  })
})
afterAll(() => {
  Reflect.deleteProperty(HTMLDialogElement.prototype, 'showModal')
  Reflect.deleteProperty(HTMLDialogElement.prototype, 'close')
})

const original = 'entra-11111111-1111-1111-1111-111111111111-22222222-2222-2222-2222-222222222222'
const delegate = 'entra-11111111-1111-1111-1111-111111111111-33333333-3333-3333-3333-333333333333'
const profile = { id: original, name: 'Fixture Original', email: 'original@example.invalid', enabled: true, country: 'Singapore', department: 'Fixture Finance', userType: 'Member' }
function host(supervisor = false, origin: string | null = 'CASE') {
  return { request: vi.fn<(config: Record<string, unknown>) => Promise<{ data: unknown }>>(async (config: Record<string, unknown>) => {
    const url = String(config.url)
    if (url.includes('/metadata')) return { data: { profile, eligible: true, groups: [{ id: '10000000-0000-0000-0000-000000000001', name: 'Fixture group' }], supervisor, timezone: 'Asia/Singapore' } }
    if (config.method === 'POST') return { data: { id: 'saved-period' } }
    if (url.includes('/candidates')) return { data: { items: [{ ...profile, id: delegate, name: 'Fixture Delegate', email: 'delegate@example.invalid' }], nextCursor: null } }
    if (url.includes('/attention')) return { data: [] }
    if (url.includes('/audit')) return { data: { items: [{ id: 1, eventId: 'fixture-event', occurredAt: '2026-10-16T04:00:00Z', actorId: delegate, actorName: 'Fixture Delegate', ownerId: original, ownerName: 'Fixture Original', delegateId: delegate, delegateName: 'Fixture Delegate', periodId: 'fixture-period', ruleId: 'fixture-rule', action: 'DELEGATED_TASK_APPROVED', outcome: 'APPROVED', taskId: 'fixture-task', taskName: 'Fixture Approval', processInstanceId: 'fixture-process', rootProcessInstanceId: 'fixture-root', businessKey: 'FIXTURE-CASE', ...(origin ? { executionOrigin: origin, caseNumber: origin === 'CASE' ? 'FIXTURE-CASE' : null } : {}), traceId: 'fixture-trace', reason: null, summary: 'Fixture Delegate approved on behalf of Fixture Original', beforeValues: { effectiveAssignee: original }, afterValues: { effectiveAssignee: delegate } }], totalElements: 1, page: 0, size: 25 } }
    return { data: { items: [], totalElements: 0, page: 0, size: 25 } }
  }) }
}
function show(client = host(), pathname = '/my/availability') {
  const lifetime = new AbortController()
  const cache = new QueryClient({ defaultOptions: { queries: { retry: false }, mutations: { retry: false } } })
  render(<QueryClientProvider client={cache}><App api={createApi(client, lifetime.signal)} pathname={pathname} navigate={vi.fn()} /></QueryClientProvider>)
  return client
}
async function openNewPeriod() {
  fireEvent.click(await screen.findByRole('button', { name: 'Add New unavailable period' }))
}
function caseCell(row: HTMLElement): HTMLElement {
  const table = row.closest('table')!
  const index = within(table).getAllByRole('columnheader').findIndex(header => header.textContent === 'Case number')
  return within(row).getAllByRole('cell')[index]
}
describe('Independent delegation module', () => {
  it('shows attention loading failures and retries independently of saving', async () => {
    const client = host(), fallback = client.request.getMockImplementation()!
    let failed = true
    client.request.mockImplementation(async config => {
      if (String(config.url).includes('/attention') && failed) throw new Error('Fixture offline')
      return fallback(config)
    })
    show(client)
    expect(await screen.findByRole('alert')).toHaveTextContent('Unable to check cover needs attention.')
    failed = false
    fireEvent.click(screen.getByRole('button', { name: 'Retry attention check' }))
    await screen.findByText('No cover tasks need attention.')
    expect(screen.queryByRole('alert')).not.toBeInTheDocument()
    expect(client.request.mock.calls.some(([config]) => config.method === 'POST')).toBe(false)
  })
  it.each([{ items: [] }, { items: [{ taskId: 'fixture-task', taskName: 'Fixture pending cover', periodId: 'fixture-period' }] }])('warns when previously loaded attention results become stale: %j', async ({ items }) => {
    const client = host(), fallback = client.request.getMockImplementation()!
    let failed = false
    client.request.mockImplementation(async config => {
      if (String(config.url).includes('/attention')) {
        if (failed) throw new Error('Fixture offline')
        return { data: items }
      }
      return fallback(config)
    })
    show(client)
    await screen.findByText(items.length ? /Fixture pending cover/ : 'No cover tasks need attention.')
    failed = true
    fireEvent.click(screen.getByRole('button', { name: 'Refresh' }))
    expect(await screen.findByRole('alert')).toHaveTextContent('These results may be out of date.')
    if (items.length) expect(screen.getByText(/Fixture pending cover/)).toBeInTheDocument()
    expect(screen.queryByText('No cover tasks need attention.')).not.toBeInTheDocument()
  })
  it('loads department periods automatically and keeps them read-only', async () => {
    const client = host(true), fallback = client.request.getMockImplementation()!
    client.request.mockImplementation(async config => {
      const url = String(config.url)
      if (url.includes('/department-periods')) return { data: { items: [{ id: 'fixture-period', ownerId: delegate, ownerName: 'Fixture Colleague', fromDate: '2099-10-21', toDate: '2099-10-22', status: 'SCHEDULED', revision: 1, covers: [] }], totalElements: 1 } }
      return fallback(config)
    })
    show(client, '/my/availability/supervisor')
    await screen.findByRole('cell', { name: 'Fixture Colleague' })
    expect(screen.getByRole('table')).toHaveAccessibleName('Unavailable periods · Asia/Singapore · 25 rows per page')
    expect(client.request.mock.calls.some(([config]) => String(config.url).includes('/users'))).toBe(false)
    expect(screen.queryByRole('button', { name: 'Save unavailable period' })).not.toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Edit' })).not.toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Cancel' })).not.toBeInTheDocument()
    expect(screen.queryByLabelText('From date')).not.toBeInTheDocument()
  })
  it.each(['save', 'cancel'])('blocks mouse, keyboard, submission and shell actions throughout a pending %s', async operation => {
    const client = host(), fallback = client.request.getMockImplementation()!
    let rejectWrite!: (error: unknown) => void
    const waiting = new Promise<{ data: unknown }>((_resolve, reject) => { rejectWrite = reject })
    client.request.mockImplementation(async config => {
      if (config.method === 'PUT' || String(config.url).endsWith('/cancel')) return waiting
      if (String(config.url).includes('/periods')) return { data: { items: [{ id: 'fixture-period', ownerId: original, ownerName: profile.name, fromDate: '2099-10-21', toDate: '2099-10-22', status: 'SCHEDULED', revision: 1, covers: [] }], totalElements: 1 } }
      return fallback(config)
    })
    show(client)
    fireEvent.click(await screen.findByRole('button', { name: operation === 'save' ? 'Edit' : 'Cancel' }))
    const trigger = operation === 'save'
      ? within(screen.getByRole('heading', { name: 'Edit unavailable period' }).closest('section')!).getByRole('button', { name: 'Save unavailable period' })
      : screen.getByRole('button', { name: 'Confirm cancellation' })
    const dismiss = screen.getByRole('button', { name: operation === 'save' ? 'Close editor' : 'Keep schedule' })
    const shellAction = vi.fn()
    const shell = document.createElement('button'); shell.textContent = 'Fixture shell navigation'; shell.onclick = shellAction; document.body.append(shell)
    fireEvent.click(trigger)
    const dialog = await screen.findByRole('dialog', { name: operation === 'save' ? 'Saving unavailable period…' : 'Cancelling unavailable period…' })
    expect(dialog).toHaveFocus()
    expect(dismiss).toBeDisabled()
    fireEvent.click(dismiss); fireEvent.click(shell); fireEvent.click(trigger)
    expect(fireEvent.keyDown(shell, { key: 'Enter' })).toBe(false)
    expect(fireEvent.keyDown(dialog, { key: 'Escape' })).toBe(false)
    expect(fireEvent(dialog, new Event('cancel', { cancelable: true }))).toBe(false)
    expect(fireEvent.submit(trigger.closest('form')!)).toBe(false)
    expect(shellAction).not.toHaveBeenCalled()
    await waitFor(() => expect(client.request.mock.calls.filter(([config]) => config.method === 'PUT' || String(config.url).endsWith('/cancel'))).toHaveLength(1))
    await act(async () => rejectWrite({ response: { status: 409, data: { message: 'Fixture write rejected' } } }))
    await screen.findByText('Fixture write rejected')
    expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
    expect(dismiss).toBeEnabled()
    fireEvent.click(shell); expect(shellAction).toHaveBeenCalledOnce(); shell.remove()
  })
  it('starts a new timed period now and moves its end one minute after each selected start', async () => {
    vi.useFakeTimers({ toFake: ['Date'] })
    vi.setSystemTime(new Date('2099-10-21T03:25:45Z'))
    try {
      const client = host()
      const fallback = client.request.getMockImplementation()!
      client.request.mockImplementation(async config => {
        const response = await fallback(config)
        return String(config.url).includes('/metadata') ? { data: { ...(response.data as object), periodTimes: true } } : response
      })
      show(client)
      await openNewPeriod()
      fireEvent.click(await screen.findByRole('checkbox', { name: /^All day/ }))
      expect(screen.getByLabelText('From date')).toHaveValue('2099-10-21')
      expect(screen.getByLabelText('Start time')).toHaveValue('11:25')
      expect(screen.getByLabelText('End time')).toHaveValue('11:26')
      fireEvent.change(screen.getByLabelText('Start time'), { target: { value: '23:59' } })
      expect(screen.getByLabelText('To date')).toHaveValue('2099-10-22')
      expect(screen.getByLabelText('End time')).toHaveValue('00:00')
      fireEvent.change(screen.getByLabelText('Start time'), { target: { value: '12:34' } })
      expect(screen.getByLabelText('To date')).toHaveValue('2099-10-21')
      expect(screen.getByLabelText('End time')).toHaveValue('12:35')
      fireEvent.change(screen.getByLabelText('End time'), { target: { value: '12:50' } })
      expect(screen.getByLabelText('End time')).toHaveValue('12:50')
    } finally { vi.useRealTimers() }
  })
  it('keeps processing visible until the successful save has refreshed periods', async () => {
    const client = host(), fallback = client.request.getMockImplementation()!
    let saved = false
    let finishRefresh!: (value: { data: unknown }) => void
    const refresh = new Promise<{ data: unknown }>(resolve => { finishRefresh = resolve })
    client.request.mockImplementation(async config => {
      if (config.method === 'POST') { saved = true; return { data: { id: 'fixture-saved' } } }
      if (String(config.url).includes('/periods') && saved) return refresh
      return fallback(config)
    })
    show(client)
    await openNewPeriod()
    fireEvent.change(await screen.findByLabelText('From date'), { target: { value: '2099-10-21' } })
    fireEvent.change(screen.getByLabelText('To date'), { target: { value: '2099-10-22' } })
    fireEvent.click(screen.getByRole('button', { name: 'Save unavailable period' }))
    expect(await screen.findByRole('dialog')).toHaveTextContent('Saving unavailable period…')
    expect(screen.getByRole('button', { name: 'My availability' })).toBeDisabled()
    await act(async () => finishRefresh({ data: { items: [], totalElements: 0, page: 0, size: 25 } }))
    await waitFor(() => expect(screen.queryByRole('dialog')).not.toBeInTheDocument())
    expect(screen.getByRole('button', { name: 'My availability' })).toBeEnabled()
    expect(screen.queryByRole('heading', { name: 'Record an unavailable period' })).not.toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Add New unavailable period' })).toHaveAttribute('aria-expanded', 'false')
  })
  it('shows an uncertain outcome after a lost save response and keeps entered values', async () => {
    const client = host(), fallback = client.request.getMockImplementation()!
    client.request.mockImplementation(async config => {
      if (config.method === 'POST') throw new Error('Fixture timeout')
      return fallback(config)
    })
    show(client)
    await openNewPeriod()
    fireEvent.change(await screen.findByLabelText('From date'), { target: { value: '2099-10-21' } })
    fireEvent.change(screen.getByLabelText('To date'), { target: { value: '2099-10-22' } })
    fireEvent.click(screen.getByRole('button', { name: 'Save unavailable period' }))
    expect(await screen.findByRole('alert')).toHaveTextContent('The result could not be confirmed. Refresh to check the period before trying again.')
    expect(screen.getByLabelText('From date')).toHaveValue('2099-10-21')
    expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
  })
  it('retains the original revision and unsaved values when an edited period refreshes', async () => {
    const client = host(), fallback = client.request.getMockImplementation()!
    let revision = 1
    client.request.mockImplementation(async config => {
      if (config.method === 'PUT') return { data: { id: 'fixture-period' } }
      if (String(config.url).includes('/periods')) return { data: { items: [{ id: 'fixture-period', ownerId: original, ownerName: profile.name, fromDate: '2099-10-21', toDate: '2099-10-22', status: 'SCHEDULED', revision, covers: [] }], totalElements: 1 } }
      return fallback(config)
    })
    show(client)
    fireEvent.click(await screen.findByRole('button', { name: 'Edit' }))
    const editor = within(screen.getByRole('heading', { name: 'Edit unavailable period' }).closest('section')!)
    fireEvent.change(editor.getByLabelText('To date'), { target: { value: '2099-10-25' } })
    revision = 2
    fireEvent.click(screen.getByRole('button', { name: 'Refresh' }))
    await waitFor(() => expect(screen.getByText(/Revision 2/)).toBeInTheDocument())
    expect(editor.getByLabelText('To date')).toHaveValue('2099-10-25')
    fireEvent.click(editor.getByRole('button', { name: 'Save unavailable period' }))
    await waitFor(() => expect(client.request.mock.calls.find(([config]) => config.method === 'PUT')?.[0].data).toMatchObject({ revision: 1, toDate: '2099-10-25' }))
  })
  it('keeps cancellation open after a failed request and closes only after acceptance', async () => {
    const client = host()
    const fallback = client.request.getMockImplementation()!
    let rejectCancellation = true
    client.request.mockImplementation(async config => {
      if (String(config.url).endsWith('/cancel') && rejectCancellation) throw { response: { status: 409, data: { message: 'Fixture cancellation failed' } } }
      if (String(config.url).includes('/periods') && config.method === 'GET') return { data: { items: [{ id: 'fixture-cancel', ownerId: original, ownerName: 'Fixture Original', fromDate: '2099-10-21', toDate: '2099-10-22', status: 'SCHEDULED', revision: 1, cancelled: false, covers: [] }], totalElements: 1, page: 0, size: 25 } }
      return fallback(config)
    })
    show(client)
    fireEvent.click(await screen.findByRole('button', { name: 'Cancel' }))
    fireEvent.click(screen.getByRole('button', { name: 'Confirm cancellation' }))
    expect(await screen.findByText('Fixture cancellation failed')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Keep schedule' })).toBeInTheDocument()
    rejectCancellation = false
    fireEvent.click(screen.getByRole('button', { name: 'Confirm cancellation' }))
    await screen.findByText('Period cancelled. Temporary authority has ended; unfinished transfers are being reconciled.')
    expect(screen.queryByRole('button', { name: 'Keep schedule' })).not.toBeInTheDocument()
  })
  it('edits a precise period ending at midnight without losing its end date', async () => {
    const client = host()
    const fallback = client.request.getMockImplementation()!
    client.request.mockImplementation(async config => {
      if (String(config.url).includes('/periods') && config.method === 'GET') return { data: { items: [{ id: 'fixture-timed', ownerId: original, ownerName: 'Fixture Original', fromDate: '2099-10-21', toDate: '2099-10-21', startsAt: '2099-10-21T01:00:00Z', endsAt: '2099-10-21T16:00:00Z', allDay: false, status: 'SCHEDULED', revision: 2, cancelled: false, covers: [] }], totalElements: 1, page: 0, size: 25 } }
      const response = await fallback(config)
      if (String(config.url).includes('/metadata')) return { data: { ...(response.data as object), periodTimes: true } }
      return response
    })
    show(client)
    fireEvent.click(await screen.findByRole('button', { name: 'Edit' }))
    const editor = within(screen.getByRole('heading', { name: 'Edit unavailable period' }).closest('section')!)
    expect(editor.getByLabelText('Start time')).toHaveValue('09:00')
    expect(editor.getByLabelText('To date')).toHaveValue('2099-10-22')
    fireEvent.change(editor.getByLabelText('End time'), { target: { value: '01:00' } })
    fireEvent.click(editor.getByRole('button', { name: 'Save unavailable period' }))
    await waitFor(() => expect(client.request.mock.calls.some(([config]) => config.method === 'PUT' && JSON.stringify(config.data).includes('2099-10-21T17:00:00.000Z'))).toBe(true))
  })
  it('saves exact Singapore start/end times when time support is enabled', async () => {
    const client = host()
    const fallback = client.request.getMockImplementation()!
    client.request.mockImplementation(async config => {
      const response = await fallback(config)
      if (String(config.url).includes('/metadata')) return { data: { ...(response.data as object), periodTimes: true } }
      return response
    })
    show(client)
    await openNewPeriod()
    fireEvent.click(await screen.findByRole('checkbox', { name: /^All day/ }))
    fireEvent.change(screen.getByLabelText('From date'), { target: { value: '2099-10-21' } })
    fireEvent.change(screen.getByLabelText('To date'), { target: { value: '2099-10-21' } })
    fireEvent.change(screen.getByLabelText('Start time'), { target: { value: '09:00' } })
    fireEvent.change(screen.getByLabelText('End time'), { target: { value: '15:30' } })
    fireEvent.click(screen.getByRole('button', { name: 'Save unavailable period' }))
    await waitFor(() => expect(client.request.mock.calls.some(([config]) => config.method === 'POST' && JSON.stringify(config.data).includes('2099-10-21T07:30:00.000Z'))).toBe(true))
  })
  it('records absence without cover and without any current tasks', async () => {
    const client = show()
    expect(await screen.findByRole('button', { name: 'Add New unavailable period' })).toHaveAttribute('aria-expanded', 'false')
    expect(screen.queryByRole('heading', { name: 'Record an unavailable period' })).not.toBeInTheDocument()
    await openNewPeriod()
    expect(screen.getByRole('button', { name: 'Add New unavailable period' })).toHaveAttribute('aria-expanded', 'true')
    await screen.findByRole('heading', { name: 'Record an unavailable period' })
    fireEvent.change(screen.getByLabelText('From date'), { target: { value: '2099-10-19' } })
    fireEvent.change(screen.getByLabelText('To date'), { target: { value: '2099-10-23' } })
    fireEvent.click(screen.getByRole('button', { name: 'Save unavailable period' }))
    await waitFor(() => expect(client.request.mock.calls.some(([config]) => config.method === 'POST' && JSON.stringify(config.data).includes('"covers":[]'))).toBe(true))
    expect(screen.queryByLabelText('Shared Entra group')).not.toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Supervisor management' })).not.toBeInTheDocument()
  })
  it('chooses explicit group and delegate without submitting on browse buttons', async () => {
    const client = show()
    await openNewPeriod()
    await screen.findByRole('heading', { name: 'Record an unavailable period' })
    fireEvent.click(screen.getByRole('checkbox', { name: 'Arrange cover for my assigned approvals and reviews' }))
    fireEvent.change(screen.getByLabelText('Shared Entra group'), { target: { value: '10000000-0000-0000-0000-000000000001' } })
    expect(client.request.mock.calls.some(([config]) => String(config.url).includes('/candidates'))).toBe(false)
    fireEvent.click(screen.getByRole('button', { name: /Primary delegate/ }))
    fireEvent.click(await screen.findByRole('option', { name: /Fixture Delegate/ }))
    expect(screen.queryByRole('listbox')).not.toBeInTheDocument()
    expect(screen.getByRole('button', { name: /Primary delegate Fixture Delegate/ })).toHaveFocus()
    expect(client.request.mock.calls.filter(([config]) => config.method === 'POST')).toHaveLength(0)
    fireEvent.change(screen.getByLabelText('From date'), { target: { value: '2099-10-19' } })
    fireEvent.change(screen.getByLabelText('To date'), { target: { value: '2099-10-23' } })
    fireEvent.click(screen.getByRole('button', { name: 'Save unavailable period' }))
    await waitFor(() => expect(client.request.mock.calls.some(([config]) => config.method === 'POST' && JSON.stringify(config.data).includes(delegate))).toBe(true))
  })
  it('searches within the dropdown, pages results and supports keyboard selection without saving', async () => {
    const client = host()
    const fallback = client.request.getMockImplementation()!
    client.request.mockImplementation(async config => {
      if (!String(config.url).includes('/candidates')) return fallback(config)
      const params = new URL(String(config.url), 'https://fixture.invalid').searchParams
      const next = params.get('cursor') === 'fixture-next'
      return { data: { items: params.get('search') === 'Nobody' ? [] : [{ ...profile, id: delegate, name: next ? 'Fixture Second' : 'Fixture Delegate', email: 'delegate@example.invalid' }], nextCursor: next ? null : 'fixture-next' } }
    })
    show(client)
    await openNewPeriod()
    await screen.findByRole('heading', { name: 'Record an unavailable period' })
    fireEvent.click(screen.getByRole('checkbox', { name: 'Arrange cover for my assigned approvals and reviews' }))
    fireEvent.change(screen.getByLabelText('Shared Entra group'), { target: { value: '10000000-0000-0000-0000-000000000001' } })
    fireEvent.click(screen.getByRole('button', { name: /Primary delegate/ }))
    await screen.findByRole('option', { name: /Fixture Delegate/ })
    const search = screen.getByRole('combobox', { name: 'Search delegates' })
    expect(search).toHaveFocus()
    fireEvent.click(screen.getByRole('button', { name: 'Next delegates' }))
    await screen.findByRole('option', { name: /Fixture Second/ })
    fireEvent.change(search, { target: { value: 'Nobody' } })
    expect(within(screen.getByRole('listbox')).queryByRole('option')).not.toBeInTheDocument()
    // Enter while a new search is pending must neither select a stale result nor submit the form.
    fireEvent.keyDown(search, { key: 'Enter' })
    await screen.findByText(/No eligible colleagues on this page/)
    await waitFor(() => expect(client.request.mock.calls.some(([config]) => String(config.url).includes('search=Nobody') && !String(config.url).includes('cursor='))).toBe(true))
    fireEvent.change(search, { target: { value: 'Fixture' } })
    await screen.findByRole('option', { name: /Fixture Delegate/ })
    fireEvent.keyDown(search, { key: 'ArrowDown' })
    expect(search.getAttribute('aria-activedescendant')).toBe(within(screen.getByRole('listbox')).getByRole('option').id)
    fireEvent.keyDown(search, { key: 'Enter' })
    expect(screen.queryByRole('listbox')).not.toBeInTheDocument()
    expect(screen.getByRole('button', { name: /Primary delegate Fixture Delegate/ })).toHaveFocus()
    expect(client.request.mock.calls.filter(([config]) => config.method === 'POST')).toHaveLength(0)
    fireEvent.click(screen.getByRole('button', { name: /Primary delegate/ }))
    fireEvent.keyDown(screen.getByRole('combobox', { name: 'Search delegates' }), { key: 'Escape' })
    expect(screen.queryByRole('listbox')).not.toBeInTheDocument()
    expect(screen.getByRole('button', { name: /Primary delegate Fixture Delegate/ })).toHaveFocus()
  })
  it('closes on outside interaction and never turns a typed search into a selected delegate', async () => {
    const client = show()
    await openNewPeriod()
    await screen.findByRole('heading', { name: 'Record an unavailable period' })
    fireEvent.click(screen.getByRole('checkbox', { name: 'Arrange cover for my assigned approvals and reviews' }))
    fireEvent.change(screen.getByLabelText('Shared Entra group'), { target: { value: '10000000-0000-0000-0000-000000000001' } })
    fireEvent.click(screen.getByRole('button', { name: /Primary delegate/ }))
    await screen.findByRole('option', { name: /Fixture Delegate/ })
    fireEvent.change(screen.getByRole('combobox', { name: 'Search delegates' }), { target: { value: 'Fixture' } })
    fireEvent.pointerDown(document.body)
    expect(screen.queryByRole('listbox')).not.toBeInTheDocument()
    fireEvent.change(screen.getByLabelText('From date'), { target: { value: '2099-10-19' } })
    fireEvent.change(screen.getByLabelText('To date'), { target: { value: '2099-10-23' } })
    fireEvent.click(screen.getByRole('button', { name: 'Save unavailable period' }))
    expect(await screen.findByRole('alert')).toHaveTextContent('Select a group and delegate')
    expect(client.request.mock.calls.filter(([config]) => config.method === 'POST')).toHaveLength(0)
  })
  it('exposes actual actor, original user and filterable audit evidence', async () => {
    const client = show(host(), '/my/availability/audit')
    expect(await screen.findByText('Fixture Delegate approved on behalf of Fixture Original')).toBeInTheDocument()
    expect(screen.getByRole('columnheader', { name: 'Case number' })).toBeInTheDocument()
    const row = screen.getByText('Fixture Delegate approved on behalf of Fixture Original').closest('tr')!
    expect(caseCell(row)).toHaveTextContent('FIXTURE-CASE')
    const trigger = screen.getByRole('button', { name: 'View event details' })
    fireEvent.click(trigger)
    const dialog = screen.getByRole('dialog', { name: 'Audit event details' })
    const table = within(dialog).getByRole('table', { name: 'Audit event details' })
    expect(within(dialog).getAllByRole('table')).toHaveLength(1)
    expect(within(table).getAllByRole('rowheader').map(term => term.textContent)).toEqual(['Original user', 'Delegate', 'Period set', 'Task', 'Before data', 'After data'])
    expect(within(table).getAllByRole('row').slice(0, 4).map(item => within(item).getByRole('cell').textContent)).toEqual(['Fixture Original', 'Fixture Delegate', 'Period dates unavailable', 'Fixture Approval'])
    expect(within(table).getByText('Fixture Original')).toBeInTheDocument()
    expect(within(table).getByText('Fixture Delegate')).toBeInTheDocument()
    expect(within(table).getByText('Fixture Approval')).toBeInTheDocument()
    expect(within(dialog).getByText('Period dates unavailable')).toBeInTheDocument()
    for (const value of [original, delegate, 'fixture-trace', 'fixture-root', 'fixture-event', 'fixture-task', 'fixture-rule', 'fixture-period']) expect(dialog).not.toHaveTextContent(value)
    const [before, after] = table.querySelectorAll('pre')
    expect(before.textContent).toBe('{\n  "Assigned to": "Fixture Original"\n}')
    expect(after.textContent).toBe('{\n  "Assigned to": "Fixture Delegate"\n}')
    expect(within(dialog).queryByText('Case number', { exact: true })).not.toBeInTheDocument()
    expect(within(dialog).queryByText('FIXTURE-CASE', { exact: true })).not.toBeInTheDocument()
    expect(row.querySelector('details')).toBeNull()
    const close = within(dialog).getByRole('button', { name: 'Close' })
    expect(close).toHaveFocus()
    // Backdrop hit-testing targets the dialog itself. Neither click path dismisses it.
    fireEvent.pointerDown(dialog, { clientX: 0, clientY: 0 })
    fireEvent.click(dialog, { clientX: 0, clientY: 0 })
    fireEvent.click(within(dialog).getByText('Fixture Approval'))
    expect(dialog).toBeInTheDocument()
    expect(dialog).toHaveAttribute('open')
    fireEvent.click(close)
    expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
    expect(trigger).toHaveFocus()
    fireEvent.change(screen.getByLabelText('Case number', { exact: true }), { target: { value: 'FIXTURE-CASE' } })
    fireEvent.click(screen.getByRole('button', { name: 'Apply audit filters' }))
    await waitFor(() => expect(client.request.mock.calls.some(([config]) => String(config.url).includes('businessKey=FIXTURE-CASE'))).toBe(true))
  })
  it('keeps nested covers and empty collections as JSON in their respective table rows', async () => {
    const client = host()
    const fallback = client.request.getMockImplementation()!
    client.request.mockImplementation(async config => {
      const response = await fallback(config)
      if (String(config.url).includes('/audit')) {
        const data = response.data as { items: Array<Record<string, unknown>> }
        Object.assign(data.items[0], { beforeValues: { covers: [{ delegateId: delegate, delegateName: 'Previous Cover', groupName: 'Finance approvers' }] }, afterValues: { covers: [] } })
      }
      return response
    })
    show(client, '/my/availability/audit')
    fireEvent.click(await screen.findByRole('button', { name: 'View event details' }))
    const snapshots = screen.getByRole('table', { name: 'Audit event details' })
    const [before, after] = snapshots.querySelectorAll('pre')
    expect(JSON.parse(before.textContent!)).toEqual({ Covers: [{ Delegate: 'Previous Cover', 'Approval group': 'Finance approvers' }] })
    expect(JSON.parse(after.textContent!)).toEqual({ Covers: [] })
    expect(snapshots).not.toHaveTextContent(delegate)
  })
  it('offers statuses in priority order and name-based filters without ID search fields', async () => {
    const client = show(host(true), '/my/availability/audit')
    await screen.findByRole('button', { name: 'Apply audit filters' })
    expect(screen.getByRole('table', { name: 'Audit events for currently pending tasks' })).toBeInTheDocument()
    expect(screen.getByText(/Showing events for currently pending tasks, including cover that needs attention/)).toBeInTheDocument()
    for (const label of ['Original user ID', 'Delegate user ID', 'Period ID', 'Task ID', 'Execution or root execution ID']) expect(screen.queryByLabelText(label, { exact: true })).not.toBeInTheDocument()
    const outcome = screen.getByRole('combobox', { name: 'Status' })
    expect(screen.getByRole('columnheader', { name: 'Status' })).toBeInTheDocument()
    expect(screen.queryByRole('columnheader', { name: 'Outcome' })).not.toBeInTheDocument()
    expect(screen.queryByRole('combobox', { name: 'Outcome' })).not.toBeInTheDocument()
    expect(within(outcome).getAllByRole('option').map(option => ({ value: (option as HTMLOptionElement).value, label: option.textContent }))).toEqual([
      { value: '', label: 'All statuses' }, { value: 'ACTIVE', label: 'Active' }, { value: 'NEEDS_ATTENTION', label: 'Needs attention' },
      { value: 'SUCCEEDED', label: 'Succeeded' }, { value: 'RETURNED', label: 'Returned' }, { value: 'SUPERSEDED', label: 'Superseded' },
      { value: 'APPROVED', label: 'Approved' }, { value: 'REJECTED', label: 'Rejected' }, { value: 'REVIEWED', label: 'Reviewed' },
      { value: 'CLOSED', label: 'Closed' }, { value: 'SKIPPED', label: 'Skipped' },
    ])
    fireEvent.change(outcome, { target: { value: 'NEEDS_ATTENTION' } })
    fireEvent.change(screen.getByLabelText('Person name or event description'), { target: { value: 'Fixture Original' } })
    fireEvent.click(screen.getByRole('button', { name: 'Apply audit filters' }))
    await waitFor(() => expect(client.request.mock.calls.some(([config]) => String(config.url).includes('outcome=NEEDS_ATTENTION') && String(config.url).includes('search=Fixture+Original'))).toBe(true))
    const selectedRequest = [...client.request.mock.calls].reverse().find(([config]) => String(config.url).includes('/audit'))![0]
    const params = new URL(String(selectedRequest.url), 'https://fixture.invalid').searchParams
    for (const key of ['ownerId', 'delegateId', 'periodId', 'taskId', 'processInstanceId']) expect(params.has(key)).toBe(false)
    fireEvent.change(outcome, { target: { value: '' } })
    fireEvent.click(screen.getByRole('button', { name: 'Apply audit filters' }))
    await waitFor(() => expect(String([...client.request.mock.calls].reverse().find(([config]) => String(config.url).includes('/audit'))![0].url)).not.toContain('outcome='))
  })
  it.each(['projection', 'snapshot'])('shows configured dates from the %s without exposing raw snapshots', async source => {
    const client = host()
    const fallback = client.request.getMockImplementation()!
    client.request.mockImplementation(async config => {
      const response = await fallback(config)
      if (String(config.url).includes('/audit')) {
        const data = response.data as { items: Array<Record<string, unknown>> }
        Object.assign(data.items[0], source === 'projection' ? { periodFromDate: '2026-10-16', periodToDate: '2026-10-18' } : { afterValues: { effectiveAssignee: delegate, fromDate: '2026-10-16', toDate: '2026-10-18' } })
      }
      return response
    })
    show(client, '/my/availability/audit')
    fireEvent.click(await screen.findByRole('button', { name: 'View event details' }))
    const dialog = screen.getByRole('dialog', { name: 'Audit event details' })
    expect(dialog).toHaveTextContent('16 Oct 2026 – 18 Oct 2026 (Asia/Singapore, inclusive)')
    expect(dialog).not.toHaveTextContent(delegate)
    expect(dialog).not.toHaveTextContent('effectiveAssignee')
  })
  it('supports the native Escape close request and restores focus', async () => {
    show(host(), '/my/availability/audit')
    const trigger = await screen.findByRole('button', { name: 'View event details' })
    fireEvent.click(trigger)
    const dialog = screen.getByRole('dialog', { name: 'Audit event details' })
    fireEvent(dialog, new Event('cancel', { cancelable: true }))
    expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
    expect(trigger).toHaveFocus()
  })
  it.each([['TEST', ''], ['API', 'Not a case'], [null, 'Unavailable']])('labels %s execution context without guessing from its business key', async (origin, label) => {
    show(host(false, origin), '/my/availability/audit')
    const summary = await screen.findByText('Fixture Delegate approved on behalf of Fixture Original')
    const cell = caseCell(summary.closest('tr')!)
    if (label) expect(cell).toHaveTextContent(label)
    else expect(cell).toBeEmptyDOMElement()
    expect(cell).not.toHaveTextContent('FIXTURE-CASE')
  })
  it('aborts owned requests and removes the shadow surface on unmount', async () => {
    const client = host(); const container = document.createElement('div'); document.body.append(container)
    mount(container, { apiClient: client, pathname: '/my/availability', navigate: vi.fn() })
    await waitFor(() => expect(client.request).toHaveBeenCalled())
    const signals = client.request.mock.calls.map(([config]) => config.signal as AbortSignal)
    unmount(container); unmount(container)
    expect(signals.every(signal => signal.aborted)).toBe(true)
    expect(container.shadowRoot?.childNodes.length).toBe(0)
    expect(() => mount(container, { apiClient: client, pathname: '/workflow/cases', navigate: vi.fn() })).toThrow()
    container.remove()
  })
})
