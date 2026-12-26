import {cleanup, render, screen, waitFor} from '@testing-library/react'
import {MemoryRouter, Outlet, Route, Routes} from 'react-router-dom'
import {afterEach, beforeEach, expect, it, vi} from 'vitest'
import WorkbenchWorkflowRoutes from './WorkbenchWorkflowRoutes'

beforeEach(() => {
  vi.stubGlobal('ResizeObserver', class { observe() {} disconnect() {} })
})
afterEach(() => { cleanup(); vi.unstubAllGlobals() })

function open(path: string) {
  const request = vi.fn(async ({url}: {url: string}) => ({status: 200,
    data: url.includes('/incidents?')
      ? {items: [], page: 0, size: 25, totalElements: 0, totalPages: 0} : url.includes('/owned?') ? {items: [], size: 100, totalElements: 0} : [],
    headers: {'content-type': 'application/json'}}))
  // Match Workbench's layout -> catch-all module -> local route nesting.
  render(<MemoryRouter initialEntries={[path]}><Routes>
    <Route path="/" element={<Outlet />}>
      <Route path="*" element={<WorkbenchWorkflowRoutes apiClient={{request}} roles={['sup','workflow-editor']} />} />
    </Route>
  </Routes></MemoryRouter>)
  return request
}

it('renders actual Workflow pages under the shell router and uses its API client', async () => {
  const request = open('/workflow/workflows')
  expect(await screen.findByRole('heading', {name: 'Workflows'})).toBeInTheDocument()
  await waitFor(() => expect(request).toHaveBeenCalledWith(expect.objectContaining({
    url: '/services/workflow-platform/api/v1/workflow-definitions?type=MAIN', method: 'GET',
  })))
  expect(screen.getByRole('link', {name: 'Create workflow'})).toHaveAttribute('href', '/workflow/workflows/new')
})

it('renders the actual Email editor under the same shell router and API client', async () => {
  const request = open('/workflow/email-templates')
  expect(await screen.findByRole('heading', {name: 'Email template configuration'})).toBeInTheDocument()
  await waitFor(() => expect(request).toHaveBeenCalledWith(expect.objectContaining({
    url: '/services/workflow-platform-notifications/api/v1/templates', method: 'GET',
  })))
  expect(request).toHaveBeenCalledWith(expect.objectContaining({
    url: '/services/workflow-platform-notifications/api/v1/template-authoring/access', method: 'GET',
  }))
  expect(screen.queryByRole('navigation')).not.toBeInTheDocument()
})

it('opens all Workflow incidents at the existing registered module path', async () => {
  const request = open('/workflow/dead-letters')
  expect(await screen.findByRole('heading', {name: 'Workflow Incidents'})).toBeInTheDocument()
  await waitFor(() => expect(request).toHaveBeenCalledWith(expect.objectContaining({
    url: '/services/workflow-platform/api/v1/incidents?page=0&size=25', method: 'GET',
  })))
  expect(screen.queryByRole('link', {name: 'Notification recovery'})).not.toBeInTheDocument()
})

it('redirects the retired Notification DLQ route to Workflow Incidents without Notification API calls', async () => {
  const request = open('/workflow/dead-letters/notifications')
  expect(await screen.findByRole('heading', {name: 'Workflow Incidents'})).toBeInTheDocument()
  await waitFor(() => expect(request).toHaveBeenCalledWith(expect.objectContaining({
    url: '/services/workflow-platform/api/v1/incidents?page=0&size=25', method: 'GET',
  })))
  expect(request.mock.calls.some(([config]) => config.url.includes('workflow-platform-notifications'))).toBe(false)
})
