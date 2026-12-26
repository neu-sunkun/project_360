import { cleanup, fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import { MemoryRouter } from 'react-router-dom'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { api } from '../../../../flowable-shared-components/src/api/client'
import { BusinessCalendarsPage } from './BusinessCalendarsPage'

vi.mock('../../../../flowable-shared-components/src/api/client', () => ({
  api: {
    listBusinessCalendars: vi.fn(),
    createBusinessCalendar: vi.fn(),
  },
}))

describe('BusinessCalendarsPage', () => {
  afterEach(cleanup)
  beforeEach(() => {
    vi.mocked(api.listBusinessCalendars).mockResolvedValue([{
      id: 7, code: 'SG', name: 'Singapore calendar', timeZone: 'Asia/Singapore',
      latestPublishedVersion: 1, draftVersion: 2,
      createdAt: '2026-09-24T00:00:00Z', updatedAt: '2026-09-24T00:00:00Z',
    }])
  })

  it('lists version state and opens the create dialog with explicit actions', async () => {
    render(<MemoryRouter><BusinessCalendarsPage /></MemoryRouter>)

    expect(await screen.findByText('Singapore calendar')).toBeInTheDocument()
    expect(screen.getByText('v2 draft')).toBeInTheDocument()
    expect(screen.getByRole('link', { name: 'Open' })).toHaveAttribute('href', '/workflow/business-calendars/7')

    fireEvent.click(screen.getByRole('button', { name: 'Create calendar' }))
    const dialog = screen.getByRole('dialog', { name: 'Create business calendar' })
    expect(dialog).toBeInTheDocument()
    expect(dialog).toHaveClass('create-calendar-dialog')
    expect(within(dialog).getByLabelText('Name').closest('.form-grid')).toBeNull()
    expect(within(dialog).getByLabelText(/^Time zone/).closest('.create-calendar-details')).not.toBeNull()
    expect(within(dialog).getByLabelText(/^Effective from/).closest('.create-calendar-details')).not.toBeNull()
    expect(within(dialog).getByText('The calendar becomes available from this date.')).toBeInTheDocument()
    expect(within(dialog).getByRole('button', { name: 'Cancel' })).toHaveAttribute('type', 'button')
    expect(within(dialog).getByRole('button', { name: 'Create calendar' })).toHaveAttribute('type', 'submit')
  })

  it('submits an initial draft with weekday choices', async () => {
    vi.mocked(api.createBusinessCalendar).mockResolvedValue({
      id: 9, code: 'CAL-000009', name: 'Malaysia', timeZone: 'Asia/Kuala_Lumpur',
      createdAt: '2026-09-24T00:00:00Z', updatedAt: '2026-09-24T00:00:00Z', versions: [],
    })
    render(<MemoryRouter><BusinessCalendarsPage /></MemoryRouter>)
    await screen.findByText('Singapore calendar')
    fireEvent.click(screen.getByRole('button', { name: 'Create calendar' }))
    const dialog = screen.getByRole('dialog', { name: 'Create business calendar' })
    expect(within(dialog).queryByLabelText('Calendar code')).not.toBeInTheDocument()
    expect(within(dialog).queryByLabelText('Change reason')).not.toBeInTheDocument()
    expect(within(dialog).getByText(/code is generated automatically/i)).toBeInTheDocument()
    fireEvent.change(screen.getByLabelText('Name'), { target: { value: 'Malaysia' } })
    fireEvent.change(screen.getByLabelText(/^Time zone/), { target: { value: 'Asia/Kuala_Lumpur' } })
    fireEvent.click(within(dialog).getByRole('button', { name: 'Create calendar' }))

    await waitFor(() => expect(api.createBusinessCalendar).toHaveBeenCalledWith({
      name: 'Malaysia', description: undefined, timeZone: 'Asia/Kuala_Lumpur',
      effectiveFrom: expect.any(String), workingDays: ['MONDAY', 'TUESDAY', 'WEDNESDAY', 'THURSDAY', 'FRIDAY'],
    }))
  })
})
