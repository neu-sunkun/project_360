import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react'
import { MemoryRouter, Route, Routes } from 'react-router-dom'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { api } from '../../../../flowable-shared-components/src/api/client'
import type { BusinessCalendar, CalendarAuditEvent } from '../../../../flowable-shared-components/src/api/types'
import { BusinessCalendarDetailPage } from './BusinessCalendarDetailPage'

vi.mock('../../../../flowable-shared-components/src/api/client', () => ({
  api: {
    getBusinessCalendar: vi.fn(),
    businessCalendarAudit: vi.fn(),
    updateBusinessCalendarDraft: vi.fn(),
  },
}))

const calendar: BusinessCalendar = {
  id: 7,
  code: 'CAL-000007',
  name: 'Singapore calendar',
  timeZone: 'Asia/Singapore',
  createdAt: '2026-09-24T00:00:00Z',
  updatedAt: '2026-09-24T00:00:00Z',
  versions: [{
    id: 11,
    version: 2,
    status: 'DRAFT',
    effectiveFrom: '2027-01-01',
    workingDays: ['MONDAY', 'TUESDAY', 'WEDNESDAY', 'THURSDAY', 'FRIDAY'],
    changeReason: 'Prepare the 2027 calendar',
    createdBy: 'creator',
    createdAt: '2026-09-24T00:00:00Z',
    exceptions: [],
  }],
}

const editAudit: CalendarAuditEvent = {
  id: 21,
  calendarId: 7,
  versionId: 11,
  action: 'DRAFT_UPDATED',
  actor: 'editor',
  occurredAt: '2026-09-24T01:00:00Z',
  summary: 'Draft settings updated',
  details: {
    version: 2,
    reason: 'Align with the revised policy',
    before: { effectiveFrom: '2027-01-01', workingDays: ['MONDAY', 'TUESDAY', 'WEDNESDAY', 'THURSDAY', 'FRIDAY'] },
    after: { effectiveFrom: '2027-02-01', workingDays: ['MONDAY', 'TUESDAY', 'WEDNESDAY', 'THURSDAY'] },
  },
}

describe('BusinessCalendarDetailPage', () => {
  afterEach(cleanup)

  beforeEach(() => {
    vi.clearAllMocks()
    vi.mocked(api.getBusinessCalendar).mockResolvedValue(calendar)
    vi.mocked(api.businessCalendarAudit).mockResolvedValue({
      items: [editAudit], page: 0, size: 25, totalElements: 1, totalPages: 1, first: true, last: true,
    })
    vi.mocked(api.updateBusinessCalendarDraft).mockResolvedValue(calendar.versions[0])
  })

  it('requires a fresh reason for every draft settings save and exposes history', async () => {
    render(<MemoryRouter initialEntries={['/workflow/business-calendars/7']}><Routes>
      <Route path="/workflow/business-calendars/:id" element={<BusinessCalendarDetailPage />} />
    </Routes></MemoryRouter>)

    expect(await screen.findByRole('heading', { name: 'Singapore calendar' })).toBeInTheDocument()
    const historyLink = screen.getByRole('link', { name: 'View history' })
    expect(historyLink).toHaveAttribute('href', '#calendar-change-history')

    const reason = screen.getByLabelText(/Reason for this edit/)
    expect(reason).toBeRequired()
    expect(reason).toHaveValue('')
    fireEvent.change(reason, { target: { value: 'Correct the working week' } })
    fireEvent.click(screen.getByRole('button', { name: 'Save draft settings' }))

    await waitFor(() => expect(api.updateBusinessCalendarDraft).toHaveBeenCalledWith(7, expect.objectContaining({
      changeReason: 'Correct the working week',
    })))
    await waitFor(() => expect(reason).toHaveValue(''))
  })

  it('renders an edit reason and readable before and after values in the append-only timeline', async () => {
    render(<MemoryRouter initialEntries={['/workflow/business-calendars/7']}><Routes>
      <Route path="/workflow/business-calendars/:id" element={<BusinessCalendarDetailPage />} />
    </Routes></MemoryRouter>)

    expect(await screen.findByText('Draft settings updated')).toBeInTheDocument()
    expect(screen.getByText('Align with the revised policy')).toBeInTheDocument()
    expect(screen.getByLabelText('Changed settings')).toHaveTextContent('Effective From')
    expect(screen.getByLabelText('Changed settings')).toHaveTextContent('2027-01-01')
    expect(screen.getByLabelText('Changed settings')).toHaveTextContent('2027-02-01')
    expect(screen.queryByText('[object Object]')).not.toBeInTheDocument()
  })
})
