import { cleanup, fireEvent, render, screen, within } from '@testing-library/react'
import { MemoryRouter } from 'react-router-dom'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { configureWorkflowPlatformRuntime } from '../../../../flowable-shared-components/src/platform/runtime'
import { WorkflowsPage } from './WorkflowsPage'
import { DecisionsPage } from './DecisionsPage'
import { CaseConfigurationPage } from './CaseConfigurationPage'
import { EmailTemplateEditorPage } from '../../../email-template-editor/src/EmailTemplateEditorPage'

beforeEach(() => configureWorkflowPlatformRuntime({ workflowApiBasePath: '/api/v1', caseApiBasePath: '/case-api/api/v1' }))
afterEach(() => { cleanup(); vi.restoreAllMocks(); configureWorkflowPlatformRuntime({}) })

function serve(routes: Record<string, unknown>) {
  return vi.spyOn(globalThis, 'fetch').mockImplementation(async (input) => {
    const path = String(input)
    if (!(path in routes)) throw new Error(`Unexpected HTTP request: ${path}`)
    return new Response(JSON.stringify(routes[path]), { status: 200, headers: { 'Content-Type': 'application/json' } })
  })
}

function search(nameLabel: string, name: string, status?: string) {
  fireEvent.change(screen.getByRole('searchbox', { name: nameLabel }), { target: { value: name } })
  if (status !== undefined) fireEvent.change(screen.getByRole('combobox', { name: 'Status' }), { target: { value: status } })
  fireEvent.submit(screen.getByRole('button', { name: 'Search' }).closest('form')!)
}

function statusOptions() {
  return within(screen.getByRole('combobox', { name: 'Status' })).getAllByRole('option').map((option) => option.textContent)
}

it('combines workflow name and displayed status, keeps full-list choices and the type filter', async () => {
  const base = { key: 'key-only', workflowType: 'MAIN', status: 'PUBLISHED', latestPublishedVersion: 1 }
  const http = serve({
    '/api/v1/workflow-definitions?type=MAIN': [
      { ...base, id: 'review', name: 'Loan review', needsReview: true },
      { ...base, id: 'draft', name: 'Loan draft', latestDraftVersion: 2 },
      { ...base, id: 'published', name: 'Loan final' },
      { ...base, id: 'archived', name: 'Old work', status: 'ARCHIVED' },
    ],
    '/api/v1/workflow-definitions?type=REUSABLE': [{ ...base, id: 'reuse', name: 'Reusable work', workflowType: 'REUSABLE' }],
  })
  render(<MemoryRouter><WorkflowsPage /></MemoryRouter>)
  await screen.findByText('Loan review')
  expect(statusOptions()).toEqual(['All statuses', 'ARCHIVED', 'Draft', 'Needs review', 'Published'])

  search('Workflow Name', '  LOAN  ', 'Draft')
  expect(screen.getByText('Loan draft')).toBeInTheDocument()
  expect(screen.queryByText('Loan final')).not.toBeInTheDocument()
  expect(screen.queryByText('Loan review')).not.toBeInTheDocument()
  expect(statusOptions()).toContain('Published')
  search('Workflow Name', 'loan', 'Needs review')
  expect(screen.getByText('Loan review')).toBeInTheDocument()
  expect(screen.queryByText('Loan draft')).not.toBeInTheDocument()
  search('Workflow Name', '.*', '')
  expect(screen.getByRole('status')).toHaveTextContent('No workflows match your search.')
  fireEvent.click(screen.getByRole('button', { name: 'Clear' }))
  expect(screen.getByText('Loan final')).toBeInTheDocument()
  expect(http).toHaveBeenCalledTimes(1)

  fireEvent.click(screen.getByRole('button', { name: 'REUSABLE' }))
  await screen.findByText('Reusable work')
  expect(screen.queryByText('Loan final')).not.toBeInTheDocument()
  expect(statusOptions()).toEqual(['All statuses', 'Published'])
})

it('combines decision name/status and distinguishes no matches from an empty catalogue', async () => {
  serve({ '/api/v1/decision-definitions': [
    { id: 'draft', key: 'one', name: 'Approval routing', status: 'DRAFT', latestDraftVersion: 1 },
    { id: 'published', key: 'two', name: 'Approval limits', status: 'PUBLISHED', latestPublishedVersion: 1 },
  ] })
  render(<MemoryRouter><DecisionsPage /></MemoryRouter>)
  await screen.findByText('Approval routing')
  expect(statusOptions()).toEqual(['All statuses', 'DRAFT', 'PUBLISHED'])
  search('Name', '  APPROVAL ', 'PUBLISHED')
  expect(screen.getByText('Approval limits')).toBeInTheDocument()
  expect(screen.queryByText('Approval routing')).not.toBeInTheDocument()
  expect(statusOptions()).toContain('DRAFT')
  search('Name', 'one', '')
  expect(screen.getByRole('status')).toHaveTextContent('No decisions match your search.')
  fireEvent.click(screen.getByRole('button', { name: 'Clear' }))
  expect(screen.getByText('Approval routing')).toBeInTheDocument()
  expect(screen.getByRole('searchbox', { name: 'Name' })).toHaveValue('')
  expect(screen.getByRole('combobox', { name: 'Status' })).toHaveValue('')
})

it('filters configuration versions by request type name/code and their displayed effective-date status', async () => {
  const scheme = { version: 1, sequenceLength: 7, resetFrequency: 'YEARLY', effectiveFrom: '2000-01-01' }
  serve({
    '/case-api/api/v1/workflow-catalog/main': [],
    '/case-api/api/v1/request-types': [
      { id: 1, code: 'LEAVE', name: 'Time off', workflowDefinitionKey: 'timeOff', numberingSchemes: [
        { ...scheme, id: 11, prefix: 'ACT' },
        { ...scheme, id: 12, prefix: 'OLD', effectiveTo: '2001-01-01' },
        { ...scheme, id: 13, prefix: 'NEW', effectiveFrom: '2999-01-01' },
      ] },
      { id: 2, code: 'LOAN', name: 'Loan', workflowDefinitionKey: 'loan', numberingSchemes: [{ ...scheme, id: 21, prefix: 'LOA' }] },
    ],
  })
  render(<MemoryRouter><CaseConfigurationPage /></MemoryRouter>)
  await screen.findByText('ACT')
  expect(statusOptions()).toEqual(['All statuses', 'Active', 'Expired', 'Future'])
  search('Request Type', '  lEaVe ', 'Future')
  expect(screen.getByText('NEW')).toBeInTheDocument()
  expect(screen.queryByText('ACT')).not.toBeInTheDocument()
  expect(screen.queryByText('LOA')).not.toBeInTheDocument()
  expect(statusOptions()).toContain('Expired')
  search('Request Type', 'TIME OFF', 'Expired')
  expect(screen.getByText('OLD')).toBeInTheDocument()
  search('Request Type', 'missing', '')
  expect(screen.getByRole('status')).toHaveTextContent('No configurations match your search.')
  fireEvent.click(screen.getByRole('button', { name: 'Clear' }))
  expect(screen.getByText('ACT')).toBeInTheDocument()
  expect(screen.getByText('LOA')).toBeInTheDocument()
})

it('combines email template name and displayed status with full-list choices and Clear', async () => {
  const http = serve({
    '/services/workflow-platform-notifications/api/v1/template-authoring/access': { domain: 'EMAIL_TEMPLATE', actor: 'editor', editor: true, publisher: false },
    '/services/workflow-platform-notifications/api/v1/templates': [],
    '/services/workflow-platform-notifications/api/v1/templates?includeDrafts=true': [
    { key: 'workflow.approval', description: 'Review request', latestVersion: 2, hasDraft: true, updatedAt: '2026-01-01T00:00:00Z' },
    { key: 'workflow.new', latestVersion: 0, hasDraft: true, updatedAt: '2026-01-01T00:00:00Z' },
    { key: 'case.result', description: 'workflow description only', latestVersion: 1, updatedAt: '2026-01-01T00:00:00Z' },
  ] })
  render(<EmailTemplateEditorPage />)
  await screen.findByText('workflow.approval')
  expect(statusOptions()).toEqual(['All statuses', 'Draft', 'Published'])
  fireEvent.change(screen.getByRole('combobox', { name: 'Status' }), { target: { value: 'Draft' } })
  expect(screen.getByText('case.result')).toBeInTheDocument()
  search('Template Name', '  WORKFLOW. ', 'Draft')
  expect(screen.getByText('workflow.approval')).toBeInTheDocument()
  expect(screen.queryByText('case.result')).not.toBeInTheDocument()
  expect(screen.getByText('workflow.new')).toBeInTheDocument()
  expect(statusOptions()).toEqual(['All statuses', 'Draft', 'Published'])
  search('Template Name', 'workflow.', 'Published')
  expect(screen.getByRole('status')).toHaveTextContent('No email templates match your search.')
  search('Template Name', '.*', '')
  expect(screen.getByRole('status')).toHaveTextContent('No email templates match your search.')
  fireEvent.click(screen.getByRole('button', { name: 'Clear' }))
  expect(screen.getByText('case.result')).toBeInTheDocument()
  expect(screen.getByRole('searchbox', { name: 'Template Name' })).toHaveValue('')
  expect(screen.getByRole('combobox', { name: 'Status' })).toHaveValue('')
  expect(http.mock.calls.filter(([url]) => String(url).endsWith('/templates?includeDrafts=true'))).toHaveLength(1)
})

it.each([true, false])('offers only statuses available in the email catalogue (has draft: %s)', async hasDraft => {
  serve({
    '/services/workflow-platform-notifications/api/v1/template-authoring/access': { domain: 'EMAIL_TEMPLATE', actor: 'editor', editor: true, publisher: false },
    '/services/workflow-platform-notifications/api/v1/templates': [],
    '/services/workflow-platform-notifications/api/v1/templates?includeDrafts=true': [
    { key: 'workflow.only', latestVersion: hasDraft ? 0 : 1, hasDraft, updatedAt: '2026-01-01T00:00:00Z' },
  ] })
  render(<EmailTemplateEditorPage />)
  await screen.findByText('workflow.only')
  expect(statusOptions()).toEqual(['All statuses', hasDraft ? 'Draft' : 'Published'])
})
