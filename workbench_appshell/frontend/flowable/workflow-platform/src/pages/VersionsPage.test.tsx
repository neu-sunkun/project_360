import { cleanup, fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import { MemoryRouter, Route, Routes } from 'react-router-dom'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { VersionsPage } from './VersionsPage'

const api = vi.hoisted(() => ({ getWorkflow: vi.fn(), versions: vi.fn(), workflowAudit: vi.fn() }))
vi.mock('../../../../flowable-shared-components/src/api/client', () => ({ api }))
const auditEvent = (id: number) => ({ id, summary: `Change ${id}`, action: 'DRAFT_SAVED', version: 2,
  actor: 'author', occurredAt: new Date(Date.UTC(2026, 9, 1, 0, 0, id)).toISOString(), details: {} })
function openPage() {
  render(<MemoryRouter initialEntries={['/workflow/workflows/workflow-1/versions']}>
    <Routes><Route path="/workflow/workflows/:id/versions" element={<VersionsPage />} /></Routes>
  </MemoryRouter>)
}
afterEach(() => { cleanup(); vi.restoreAllMocks() })
beforeEach(() => {
  vi.resetAllMocks()
  vi.spyOn(HTMLElement.prototype, 'scrollHeight', 'get').mockReturnValue(2000)
  vi.spyOn(document.documentElement, 'clientHeight', 'get').mockReturnValue(500)
  api.getWorkflow.mockResolvedValue({ definition: { id: 'workflow-1', name: 'Contract Amendment' } })
  api.versions.mockResolvedValue([1, 3, 2].map(version => ({
    id: `v-${version}`, version, status: version === 3 ? 'DRAFT' : 'PUBLISHED',
    createdAt: '2026-10-01T12:00:00Z', publishedAt: version === 3 ? undefined : '2026-10-02T12:00:00Z',
    flowableProcessDefinitionId: version === 3 ? undefined : `process-${version}`,
  })))
  api.workflowAudit.mockResolvedValue({ items: Array.from({ length: 25 }, (_, i) => auditEvent(50 - i)), page: 0, last: false })
})
it('shows versions newest first in a scrollable table with exact immutable links', async () => {
  openPage()
  await screen.findByRole('heading', { name: 'Contract Amendment' })
  const table = screen.getByRole('table', { name: 'Workflow versions' })
  const rows = within(table).getAllByRole('row').slice(1)
  expect(rows.map(row => within(row).getByRole('rowheader').textContent)).toEqual(['Version 3', 'Version 2', 'Version 1'])
  expect(within(rows[0]).getByRole('link', { name: 'Open draft' })).toHaveAttribute('href', '/workflow/workflows/workflow-1/edit')
  expect(within(rows[1]).getByRole('link', { name: 'View read-only' })).toHaveAttribute('href', '/workflow/workflows/workflow-1/versions/2')
  expect(within(rows[2]).getByRole('link', { name: 'View read-only' })).toHaveAttribute('href', '/workflow/workflows/workflow-1/versions/1')
  expect(screen.getByRole('region', { name: 'Scrollable workflow versions' })).toHaveAttribute('tabindex', '0')
})
it('shows 3 then ten more per expansion, retries a failed page and reaches the oldest audit', async () => {
  openPage()
  await screen.findByRole('heading', { name: 'Contract Amendment' })
  const section = screen.getByRole('region', { name: 'Definition audit' })
  const count = () => within(section).getAllByRole('listitem').length
  const expand = () => fireEvent.click(screen.getByRole('button', { name: 'Show more' }))
  expect(count()).toBe(3)
  expect(within(section).queryByRole('link', { name: 'Move to top' })).not.toBeInTheDocument()
  expand(); await waitFor(() => expect(count()).toBe(13))
  expect(within(section).getByRole('link', { name: 'Move to top' })).toBeInTheDocument()
  expand(); await waitFor(() => expect(count()).toBe(23))
  api.workflowAudit.mockRejectedValueOnce(new Error('Audit temporarily unavailable'))
  expand()
  await screen.findByText('Audit temporarily unavailable')
  expect(count()).toBe(23)
  api.workflowAudit.mockResolvedValueOnce({ items: Array.from({ length: 25 }, (_, i) => auditEvent(25 - i)), page: 1, last: true })
  expand(); await waitFor(() => expect(count()).toBe(33))
  expect(api.workflowAudit).toHaveBeenLastCalledWith('workflow-1', 1)
  expand(); await waitFor(() => expect(count()).toBe(43))
  expand(); await waitFor(() => expect(count()).toBe(50))
  expect(within(section).getByText('Change 1')).toBeInTheDocument()
  expect(screen.queryByRole('button', { name: 'Show more' })).not.toBeInTheDocument()
  expect(screen.queryByRole('button', { name: 'Show latest 3' })).not.toBeInTheDocument()
  const heading = within(section).getByRole('heading', { name: 'Definition audit' })
  const scroll = vi.fn()
  Object.defineProperty(heading, 'scrollIntoView', { value: scroll, configurable: true })
  const topLink = within(section).getByRole('link', { name: 'Move to top' })
  expect(section.lastElementChild).toContainElement(topLink)
  expect(within(section).getByRole('list').compareDocumentPosition(topLink) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy()
  fireEvent.click(topLink)
  expect(scroll).toHaveBeenCalledWith({ block: 'start' })
  expect(heading).toHaveFocus()
  expect(count()).toBe(50)
  expect(api.workflowAudit).toHaveBeenCalledTimes(3)
})
