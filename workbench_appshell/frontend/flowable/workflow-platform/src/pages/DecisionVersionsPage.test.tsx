import { cleanup, fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import { MemoryRouter, Route, Routes } from 'react-router-dom'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { DecisionVersionsPage } from './DecisionVersionsPage'

const api = vi.hoisted(() => ({ getDecision: vi.fn(), decisionVersions: vi.fn(), decisionAudit: vi.fn() }))
vi.mock('../../../../flowable-shared-components/src/api/client', () => ({ api }))

function auditEvent(id: number) {
  return { id, summary: `Change ${id}`, action: 'DRAFT_SAVED', version: id,
    actor: 'author', occurredAt: new Date(Date.UTC(2026, 9, 1, 0, 0, id)).toISOString(), details: {} }
}
function openPage() {
  render(<MemoryRouter initialEntries={['/workflow/decisions/decision-1/versions']}>
    <Routes><Route path="/workflow/decisions/:id/versions" element={<DecisionVersionsPage />} /></Routes>
  </MemoryRouter>)
}

afterEach(() => { cleanup(); vi.restoreAllMocks() })

beforeEach(() => {
  vi.resetAllMocks()
  vi.spyOn(HTMLElement.prototype, 'scrollHeight', 'get').mockReturnValue(2000)
  vi.spyOn(document.documentElement, 'clientHeight', 'get').mockReturnValue(500)
  api.getDecision.mockResolvedValue({ definition: { id: 'decision-1', name: 'Approval Routing' } })
  api.decisionVersions.mockResolvedValue([1, 3, 2].map((version) => ({
    id: `version-${version}`, version, status: version === 3 ? 'DRAFT' : 'PUBLISHED',
    createdAt: '2026-09-25T12:00:00Z', publishedAt: version === 3 ? undefined : '2026-09-26T12:00:00Z',
    flowableDecisionKey: version === 3 ? undefined : `approvalRouting__v${version}`,
  })))
  api.decisionAudit.mockResolvedValue({ items: [5, 4, 3, 2, 1].map(auditEvent), page: 0, last: false })
})

describe('decision version history', () => {
  it('shows a semantic table newest first, preserving exact version and draft navigation', async () => {
    openPage()
    await screen.findByRole('heading', { name: 'Approval Routing' })
    const table = screen.getByRole('table', { name: 'Decision versions' })
    const rows = within(table).getAllByRole('row').slice(1)
    expect(rows.map((row) => within(row).getByRole('rowheader').textContent)).toEqual(['Version 3', 'Version 2', 'Version 1'])
    expect(within(rows[0]).getByRole('link', { name: 'Open draft' })).toHaveAttribute('href', '/workflow/decisions/decision-1/edit')
    expect(within(rows[1]).getByRole('link', { name: 'View read-only' })).toHaveAttribute('href', '/workflow/decisions/decision-1/versions/2')
    expect(within(rows[2]).getByRole('link', { name: 'View read-only' })).toHaveAttribute('href', '/workflow/decisions/decision-1/versions/1')
    expect(screen.getByRole('region', { name: 'Scrollable decision versions' })).toHaveAttribute('tabindex', '0')
  })

  it('reveals ten more audits per click and moves to the top without collapsing fetched records', async () => {
    api.decisionAudit.mockResolvedValueOnce({ items: Array.from({ length: 25 }, (_, i) => auditEvent(50 - i)), page: 0, last: false })
    openPage()
    await screen.findByRole('heading', { name: 'Approval Routing' })
    const section = screen.getByRole('region', { name: 'Definition audit' })
    const count = () => within(section).getAllByRole('listitem').length
    expect(count()).toBe(3)
    expect(within(section).queryByRole('link', { name: 'Move to top' })).not.toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: 'Show more' }))
    await waitFor(() => expect(count()).toBe(13))
    expect(within(section).getByRole('link', { name: 'Move to top' })).toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: 'Show more' }))
    await waitFor(() => expect(count()).toBe(23))
    expect(api.decisionAudit).toHaveBeenCalledTimes(1)
    api.decisionAudit.mockResolvedValueOnce({ items: Array.from({ length: 11 }, (_, i) => auditEvent(25 - i)), page: 1, last: true })
    fireEvent.click(screen.getByRole('button', { name: 'Show more' }))
    await waitFor(() => expect(count()).toBe(33))
    expect(api.decisionAudit).toHaveBeenLastCalledWith('decision-1', 1)
    fireEvent.click(screen.getByRole('button', { name: 'Show more' }))
    await waitFor(() => expect(count()).toBe(36))
    expect(screen.queryByRole('button', { name: 'Show more' })).not.toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Show latest 3' })).not.toBeInTheDocument()
    const heading = within(section).getByRole('heading', { name: 'Definition audit' })
    const scroll = vi.fn()
    Object.defineProperty(heading, 'scrollIntoView', { value: scroll, configurable: true })
    const topLink = within(section).getByRole('link', { name: 'Move to top' })
    expect(section.lastElementChild).toContainElement(topLink)
    fireEvent.click(topLink)
    expect(scroll).toHaveBeenCalledWith({ block: 'start' })
    expect(count()).toBe(36)
    expect(api.decisionAudit).toHaveBeenCalledTimes(2)
  })
  it('omits expansion when all audit events fit in the preview', async () => {
    api.decisionAudit.mockResolvedValue({ items: [auditEvent(2), auditEvent(1)], page: 0, last: true })
    api.decisionVersions.mockResolvedValue([])
    openPage()
    await screen.findByRole('heading', { name: 'Approval Routing' })
    expect(screen.getByText('No decision versions available.')).toBeInTheDocument()
    expect(screen.getAllByRole('listitem')).toHaveLength(2)
    expect(screen.queryByRole('link', { name: 'Move to top' })).not.toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Show more' })).not.toBeInTheDocument()
  })
})
