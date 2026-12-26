import { cleanup, fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import { Link, MemoryRouter, Route, Routes } from 'react-router-dom'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { CaseConfigurationDetailPage } from './CaseConfigurationDetailPage'
import { CaseConfigurationAwaitingPublicationPage, CaseConfigurationPage } from './CaseConfigurationPage'
import { CaseConfigurationAuthoringPage } from './CaseConfigurationAuthoringPage'
import { configureWorkflowPlatformRuntime } from '../../../../flowable-shared-components/src/platform/runtime'

const api = vi.hoisted(() => ({
  listRequestTypes: vi.fn(), getRequestType: vi.fn(), configurationAudit: vi.fn(),
  workflowCatalog: vi.fn(), createRequestType: vi.fn(), updateWorkflowRoute: vi.fn(),
  addNumberingScheme: vi.fn(),
}))
vi.mock('../../../../flowable-shared-components/src/api/client', () => ({ api }))

const workflows = [
  { workflowDefinitionId: 'workflow-1', workflowKey: 'contractApproval', workflowName: 'Contract approval', version: 2 },
  { workflowDefinitionId: 'workflow-2', workflowKey: 'contractApprovalV3', workflowName: 'Contract approval next', version: 3 },
]
const requestType = {
  id: 7, code: 'CONTRACT', name: 'Contract', description: 'Contract request',
  workflowDefinitionKey: 'contractApproval', active: true,
  payloadFields: ['amount', 'reference'],
  numberingSchemes: [{
    id: 11, version: 1, prefix: 'CON', sequenceLength: 7, resetFrequency: 'YEARLY' as const,
    effectiveFrom: '2026-01-01', changeReason: 'Initial configuration', createdAt: '2026-01-01T00:00:00Z',
  }],
  createdAt: '2026-01-01T00:00:00Z', updatedAt: '2026-01-01T00:00:00Z',
}
const auditPage = {
  items: [{
    id: 2, requestTypeId: 7, entityType: 'REQUEST_TYPE', entityId: 7, action: 'PAYLOAD_FIELDS_CHANGED',
    actor: 'local-publisher', changedAt: '2026-01-02T00:00:00Z', summary: 'Case data fields changed',
    details: { previousPayloadFields: [], newPayloadFields: ['amount', 'reference'], reason: 'Allow fields' },
  }, {
    id: 1, requestTypeId: 7, entityType: 'REQUEST_TYPE', entityId: 7, action: 'CREATED',
    actor: 'local-admin', changedAt: '2026-01-01T00:00:00Z', summary: 'Request type created',
    details: { code: 'CONTRACT', newPrefix: 'CON', version: 1, reason: 'Initial configuration' },
  }],
  page: 0, size: 25, totalElements: 2, totalPages: 1, first: true, last: true,
}

afterEach(() => {
  cleanup()
  vi.clearAllMocks()
  configureWorkflowPlatformRuntime({})
})

function mockApis() {
  api.listRequestTypes.mockResolvedValue([requestType])
  api.getRequestType.mockResolvedValue(requestType)
  api.configurationAudit.mockResolvedValue(auditPage)
  api.workflowCatalog.mockResolvedValue(workflows)
  api.createRequestType.mockResolvedValue(requestType)
  api.updateWorkflowRoute.mockResolvedValue(requestType)
  api.addNumberingScheme.mockResolvedValue({
    ...requestType,
    numberingSchemes: [{
      ...requestType.numberingSchemes[0], id: 12, version: 2, prefix: 'NEW', effectiveFrom: '2026-10-01',
    }, requestType.numberingSchemes[0]],
  })
}

function renderRoutes(initialPath = '/workflow/case-configuration') {
  render(<MemoryRouter initialEntries={[initialPath]}><Routes>
    <Route path="/workflow/case-configuration" element={<CaseConfigurationPage />} />
    <Route path="/workflow/case-configuration/awaiting-publication" element={<CaseConfigurationAwaitingPublicationPage />} />
    <Route path="/workflow/case-configuration/authoring" element={<CaseConfigurationAuthoringPage />} />
    <Route path="/workflow/case-configuration/:id" element={<CaseConfigurationDetailPage />} />
  </Routes></MemoryRouter>)
}

describe('case configuration list', () => {
  it('shows created prefixes in a responsive table with an explicit open action', async () => {
    mockApis()
    renderRoutes()

    const table = await screen.findByRole('table', { name: 'Case prefix configurations' })
    expect(table.closest('main')).toHaveClass('responsive-page', 'configuration-page')
    expect(within(table).getByText('CON')).toBeInTheDocument()
    expect(within(table).getByText('V1')).toBeInTheDocument()
    expect(within(table).getByRole('link', { name: 'Open' })).toHaveAttribute('href', '/workflow/case-configuration/7')
  })

})

describe('case configuration detail', () => {
  it('shows immutable prefix history and the audit timeline', async () => {
    mockApis()
    renderRoutes('/workflow/case-configuration/7')

    expect(await screen.findByRole('table', { name: 'Prefix version history' })).toBeInTheDocument()
    expect(screen.getByText('amount, reference')).toBeInTheDocument()
    expect(screen.getByText('Configuration timeline')).toBeInTheDocument()
    expect(screen.getByText('None → amount, reference')).toBeInTheDocument()
    expect(screen.getByText('Request type created')).toBeInTheDocument()
    expect(screen.getByText('Actor: local-admin')).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Change workflow route' })).not.toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Create prefix version' })).not.toBeInTheDocument()
  })
})

const gateway = '/services/workflow-platform-cases/api/v1/configuration-authoring'
const draftContent = {
  code: 'CONTRACT', name: 'Contract', description: 'Contract request', workflowDefinitionKey: 'contractApproval',
  numberingScheme: { prefix: 'CON', effectiveFrom: '2026-01-01', effectiveTo: null },
}
const draft = {
  id: 'case-draft', resourceKey: 'CONTRACT', owner: 'case-editor', revision: 1, baseVersion: 1,
  state: 'DRAFT', note: '', updatedAt: '2026-01-01T00:00:00Z',
  publishedVersion: null, latestPublishedVersion: 1, staleBase: false,
}
const response = (data: unknown, status = 200) => new Response(JSON.stringify(data), { status })
const snapshot = (changes = {}, content = draftContent) => ({
  draft: { ...draft, ...changes }, content, contentSha256: 'case-revision-hash',
  contributors: [draft.owner], canPublish: false, latestPublishedVersion: 1, staleBase: false,
})

const fieldLists = [{ payloadFields: null }, { payloadFields: ['amount'] }]
it.each(fieldLists)('saves a case draft with case data fields $payloadFields', async ({ payloadFields }) => {
  mockApis()
  const content = { ...draftContent, payloadFields }
  const fetcher = vi.fn(async (url: string, init?: RequestInit) => {
    const path = url.replace(gateway, '')
    if (path === '/access') return response({ domain: 'CASE_CONFIGURATION', actor: draft.owner, editor: true, publisher: false })
    if (path === '/mine?page=0&size=25') return response({ items: [draft], page: 0, size: 25, totalPages: 1, totalElements: 1 })
    if (path === '/drafts') {
      expect(JSON.parse(String(init?.body))).toEqual({ resourceKey: 'CONTRACT' })
      return response(snapshot({}, content))
    }
    if (path === '/drafts/case-draft' && init?.method === 'PUT') {
      const body = JSON.parse(String(init.body))
      expect(body.revision).toBe(1)
      expect(body.content).toEqual({ ...content, workflowDefinitionKey: 'contractApprovalV3',
        payloadFields: payloadFields ? ['amount', 'reference'] : null })
      return response(snapshot({ revision: 2 }, body.content))
    }
    throw new Error('Unexpected request ' + url)
  })
  configureWorkflowPlatformRuntime({ fetcher, caseApiBasePath: gateway.replace('/configuration-authoring', '') })
  renderRoutes('/workflow/case-configuration/7')
  fireEvent.click(await screen.findByRole('link', { name: 'Edit' }))
  expect(await screen.findByRole('heading', { name: 'CONTRACT · R1' })).toBeInTheDocument()
  await waitFor(() => expect(screen.getByRole('option', { name: /Contract approval next/ })).toBeInTheDocument())
  const fields = screen.getByLabelText('Case data fields')
  if (payloadFields) {
    expect(fields).toHaveValue('amount')
    fireEvent.change(fields, { target: { value: 'amount\nreference\n' } })
  } else {
    expect(screen.getByText('Unchanged')).toBeInTheDocument()
  }
  fireEvent.change(screen.getByLabelText('Published main workflow'), { target: { value: 'contractApprovalV3' } })
  expect(screen.getByRole('button', { name: 'Submit for publication' })).toBeDisabled()
  fireEvent.click(screen.getByRole('button', { name: 'Save draft' }))
  expect(await screen.findByText('Personal draft saved. Published configuration is unchanged.')).toBeInTheDocument()
  expect(api.updateWorkflowRoute).not.toHaveBeenCalled()
  expect(fetcher.mock.calls.every(([url]) => url.startsWith(gateway))).toBe(true)
  expect(screen.queryByRole('button', { name: 'Publish selected revision' })).not.toBeInTheDocument()
})

it.each(['publisher', 'count failure', 'editor'] as const)('gates the Case publication list and count (%s)', async role => {
  mockApis()
  const submitted = { ...draft, state: 'SUBMITTED' }
  const fetcher = vi.fn(async (url: string, init?: RequestInit) => {
    const path = url.replace(gateway, '')
    if (path === '/access') return response({ domain: 'CASE_CONFIGURATION', actor: 'publisher', editor: true, publisher: role !== 'editor' })
    if (path.startsWith('/mine?')) return response({ items: [], totalPages: 0, totalElements: 0 })
    if (path.startsWith('/candidates?')) return role === 'count failure' ? response({}, 503)
      : response({ items: path.includes('page=1') ? [submitted] : [{ ...submitted, resourceKey: 'OTHER' }], totalPages: 2, totalElements: 27 })
    if (path === '/drafts/case-draft' && !init?.method) return response(snapshot({ state: 'SUBMITTED' }))
    throw new Error('Unexpected request ' + url)
  })
  configureWorkflowPlatformRuntime({ fetcher, caseApiBasePath: gateway.replace('/configuration-authoring', '') })
  const awaitingPath = '/workflow/case-configuration/awaiting-publication'
  renderRoutes(role === 'editor' ? awaitingPath : undefined)
  if (role === 'editor') {
    expect(await screen.findByRole('heading', { name: 'Case configuration' })).toBeInTheDocument()
    await screen.findByRole('link', { name: 'My drafts' })
    expect(screen.queryByRole('link', { name: /Awaiting Publication/ })).toBeNull()
    expect(await screen.findByRole('cell', { name: 'Active' })).toBeInTheDocument()
    expect(fetcher.mock.calls.some(([url]) => url.includes('/candidates?'))).toBe(false)
    return
  }
  const link = await screen.findByRole('link', { name: role === 'publisher' ? 'Awaiting Publication (27)' : 'Awaiting Publication' })
  expect(link).toHaveAttribute('href', awaitingPath)
  expect(link).toHaveClass('primary-button')
  expect(screen.queryByRole('link', { name: 'Review drafts' })).toBeNull()
  if (role === 'publisher') {
    const status = await screen.findByRole('cell', { name: 'Awaiting publication' })
    expect(within(status).getByText('Awaiting publication')).toHaveClass('badge')
    expect(screen.getByRole('option', { name: 'Awaiting publication' })).toBeInTheDocument()
    expect(fetcher.mock.calls.some(([url]) => url.endsWith('/candidates?page=1&size=25'))).toBe(true)
  }
  fireEvent.click(link)
  expect(await screen.findByRole('heading', { name: 'Awaiting publication' })).toBeInTheDocument()
  if (role === 'publisher') {
    const list = await screen.findByRole('table', { name: 'Drafts waiting for publication' })
    expect(within(list).queryByRole('button', { name: /^Publish/ })).toBeNull()
    fireEvent.click(screen.getByRole('button', { name: 'Next page of submitted drafts' }))
    fireEvent.click(await screen.findByRole('button', { name: 'Review CONTRACT' }))
    expect(await screen.findByRole('heading', { name: 'CONTRACT · R1' })).toBeInTheDocument()
    expect(screen.getByLabelText('Name')).toHaveAttribute('readonly')
    expect(screen.getByLabelText('Case data fields')).toHaveAttribute('readonly')
    fireEvent.click(screen.getByRole('button', { name: 'Back to awaiting publication' }))
    expect(await screen.findByRole('heading', { name: 'Awaiting publication' })).toBeInTheDocument()
    expect(await screen.findByRole('button', { name: 'Review OTHER' })).toBeInTheDocument()
  } else {
    expect(await screen.findByRole('button', { name: 'Retry' })).toBeInTheDocument()
  }
})

it('fails closed for Case authoring when the access response belongs to another domain', async () => {
  mockApis()
  const fetcher = vi.fn(async () => response({ domain: 'EMAIL_TEMPLATE', actor: 'email-editor', editor: true, publisher: true }))
  configureWorkflowPlatformRuntime({ fetcher, caseApiBasePath: gateway.replace('/configuration-authoring', '') })
  renderRoutes()
  expect(await screen.findByText(/Authoring permissions are unavailable for this module/)).toBeInTheDocument()
  expect(screen.queryByRole('link', { name: 'Create configuration' })).not.toBeInTheDocument()
  expect(screen.queryByRole('link', { name: /Awaiting Publication/ })).not.toBeInTheDocument()
  expect(screen.getByRole('link', { name: 'Open' })).toBeInTheDocument()
})

it('omits the duplicate draft review link for a publisher on the Case detail page', async () => {
  mockApis()
  const fetcher = vi.fn(async () => response({ domain: 'CASE_CONFIGURATION', actor: 'publisher', editor: true, publisher: true }))
  configureWorkflowPlatformRuntime({ fetcher, caseApiBasePath: gateway.replace('/configuration-authoring', '') })
  renderRoutes('/workflow/case-configuration/7')
  expect(await screen.findByRole('link', { name: 'Edit' })).toBeInTheDocument()
  expect(screen.queryByRole('link', { name: 'Review drafts' })).toBeNull()
})

it('opens the selected resource when navigating between case authoring query links', async () => {
  mockApis()
  const opened: string[] = []
  const fetcher = vi.fn(async (url: string, init?: RequestInit) => {
    const path = url.replace(gateway, '')
    if (path === '/access') return response({ domain: 'CASE_CONFIGURATION', actor: draft.owner, editor: true, publisher: false })
    if (path.startsWith('/mine?')) return response({ items: [], page: 0, size: 25, totalPages: 0, totalElements: 0 })
    if (path === '/drafts' && init?.method === 'POST') {
      const { resourceKey } = JSON.parse(String(init.body)) as { resourceKey: string }
      opened.push(resourceKey)
      return response(snapshot({ id: 'draft-' + resourceKey, resourceKey }, { ...draftContent, code: resourceKey, name: resourceKey + ' personal draft' }))
    }
    throw new Error('Unexpected request ' + url)
  })
  configureWorkflowPlatformRuntime({ fetcher, caseApiBasePath: gateway.replace('/configuration-authoring', '') })
  render(<MemoryRouter initialEntries={['/workflow/case-configuration/authoring?code=CONTRACT']}>
    <Link to="/workflow/case-configuration/authoring?code=ONBOARDING">Edit onboarding</Link>
    <Routes><Route path="/workflow/case-configuration/authoring" element={<CaseConfigurationAuthoringPage />} /></Routes>
  </MemoryRouter>)
  expect(await screen.findByLabelText('Name')).toHaveValue('CONTRACT personal draft')
  fireEvent.click(screen.getByRole('link', { name: 'Edit onboarding' }))
  await waitFor(() => expect(screen.getByLabelText('Name')).toHaveValue('ONBOARDING personal draft'))
  expect(screen.getByRole('heading', { name: 'ONBOARDING · R1' })).toBeInTheDocument()
  expect(opened).toEqual(['CONTRACT', 'ONBOARDING'])
})
