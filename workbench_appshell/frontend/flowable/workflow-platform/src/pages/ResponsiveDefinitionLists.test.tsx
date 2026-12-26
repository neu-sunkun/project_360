import { cleanup, render, screen } from '@testing-library/react'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { configureWorkflowPlatformRuntime } from '../../../../flowable-shared-components/src/platform/runtime'
import { MemoryRouter } from 'react-router-dom'
import { WorkflowsPage } from './WorkflowsPage'
import { DecisionsPage } from './DecisionsPage'
import responsiveStyles from '../../../../flowable-shared-components/src/responsive.css?raw'

const api = vi.hoisted(() => ({ listWorkflows: vi.fn(), listDecisions: vi.fn() }))
vi.mock('../../../../flowable-shared-components/src/api/client', () => ({ api, authoringApi: { owned: async () => ({ items: [], size: 100, totalElements: 0 }) } }))
beforeEach(() => configureWorkflowPlatformRuntime({ roles: ['workflow-editor', 'decision-editor'] }))
afterEach(() => { cleanup(); vi.clearAllMocks(); configureWorkflowPlatformRuntime({}) })

it('provides labelled workflow cells for narrow-screen cards without removing actions', async () => {
  api.listWorkflows.mockResolvedValue([{ id: 'wf', name: 'Approval workflow', key: 'approval', workflowType: 'MAIN', status: 'PUBLISHED', latestPublishedVersion: 1 }])
  render(<MemoryRouter><WorkflowsPage /></MemoryRouter>)
  const table = screen.getByRole('table', { name: 'Workflows' })
  expect(table).toHaveClass('responsive-data-list')
  expect(await screen.findByText('Approval workflow')).toBeInTheDocument()
  for (const label of ['Name', 'Type', 'Status', 'Version']) expect(table.querySelector(`[role="cell"][data-label="${label}"]`)).not.toBeNull()
  expect(screen.getByRole('link', { name: 'Open' })).toHaveAttribute('href', '/workflow/workflows/wf/versions/1?from=workflows')
  expect(screen.getByRole('button', { name: 'Delete' })).toBeDisabled()
})

it('provides labelled decision cells and retains immutable publication protection', async () => {
  api.listDecisions.mockResolvedValue([{ id: 'dmn', name: 'Approval routing', key: 'routing', status: 'PUBLISHED', latestPublishedVersion: 2 }])
  render(<MemoryRouter><DecisionsPage /></MemoryRouter>)
  const table = screen.getByRole('table', { name: 'Decisions' })
  expect(table).toHaveClass('responsive-data-list')
  expect(await screen.findByText('Approval routing')).toBeInTheDocument()
  for (const label of ['Name', 'Status', 'Version']) expect(table.querySelector(`[role="cell"][data-label="${label}"]`)).not.toBeNull()
  expect(screen.getByRole('link', { name: 'Versions' })).toHaveAttribute('href', '/workflow/decisions/dmn/versions')
  expect(screen.getByRole('button', { name: 'Delete' })).toBeDisabled()
})

it('ships iframe-scoped pagination and designer breakpoint rules in every module entry', () => {
  // CSS contract coverage, not a substitute for browser viewport/layout testing.
  expect(responsiveStyles).toMatch(/label\.case-page-size\s*\{\s*display: flex/)
  expect(responsiveStyles).toContain('@media (max-width: 900px)')
  expect(responsiveStyles).toContain('@media (max-width: 600px)')
  expect(responsiveStyles).toMatch(/\.case-pagination-buttons button\s*\{[^}]*min-height: 44px/)
  expect(responsiveStyles).toMatch(/\.designer-shell, \.bpmn-readonly-viewer\)[^}]*grid-template-columns: minmax\(0, 1fr\)/)
})
