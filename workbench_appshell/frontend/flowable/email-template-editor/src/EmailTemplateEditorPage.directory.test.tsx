import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react'
import { afterEach, expect, it, vi } from 'vitest'
import { EmailTemplateEditorPage } from './EmailTemplateEditorPage'

afterEach(cleanup)
const id = 'entra-11111111-1111-1111-1111-111111111111-22222222-2222-2222-2222-222222222222'
const base = '/services/workflow-platform-notifications/api/v1'

it.each([true, false])('uses readable creators throughout configuration and history (directory available: %s)', async available => {
  const version = { key: 'workflow.approval', version: 1, channel: 'EMAIL', subject: 'Approval',
    textBody: 'Body', htmlBody: '<html><body>Body</body></html>', createdBy: id, createdAt: '2026-10-06T00:00:00Z' }
  const fetcher = vi.fn(async (url: string) => {
    if (url.endsWith('/directory/users/' + id)) return new Response(JSON.stringify({ name: 'Tan Sin Hao' }), { status: available ? 200 : 503 })
    if (url.endsWith('/versions')) return new Response(JSON.stringify([version]))
    return new Response(JSON.stringify([{ key: version.key, latestVersion: 1, updatedAt: version.createdAt }]))
  })
  render(<EmailTemplateEditorPage apiBaseUrl={base} fetcher={fetcher} />)
  fireEvent.click(await screen.findByRole('button', { name: 'Open' }))
  // Raw Entra IDs are never shown; an unresolved user falls back to "Unknown user".
  const name = available ? 'Tan Sin Hao' : 'Unknown user'
  await waitFor(() => expect(screen.getAllByText(name)).toHaveLength(3))
  fireEvent.click(screen.getByRole('button', { name: 'View history' }))
  await waitFor(() => expect(screen.getAllByText(name)).toHaveLength(4))
  expect(screen.queryByText(id)).not.toBeInTheDocument()
  const directoryCalls = fetcher.mock.calls.filter(([url]) => url.includes('/directory/users/'))
  expect(directoryCalls).toEqual([['/services/workflow-platform/api/v1/directory/users/' + id]])
  expect(version.createdBy).toBe(id)
})
