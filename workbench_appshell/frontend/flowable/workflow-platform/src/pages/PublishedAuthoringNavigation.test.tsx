import { cleanup, fireEvent, render, screen } from '@testing-library/react'
import { MemoryRouter, Route, Routes } from 'react-router-dom'
import { afterEach, expect, it, vi } from 'vitest'
import { configureWorkflowPlatformRuntime } from '../../../../flowable-shared-components/src/platform/runtime'
import { WorkflowsPage } from './WorkflowsPage'
import { DecisionsPage } from './DecisionsPage'
import { WorkflowVersionPage } from './WorkflowVersionPage'
import { DecisionVersionPage } from './DecisionVersionPage'

vi.mock('../../../../flowable-shared-components/src/components/BpmnReadOnlyViewer', () => ({ BpmnReadOnlyViewer: ({ xml }: { xml: string }) => <div aria-label="Published diagram">{xml}</div> }))
vi.mock('../../../../flowable-shared-components/src/components/DmnReadOnlyViewer', () => ({ DmnReadOnlyViewer: ({ xml }: { xml: string }) => <div aria-label="Published diagram">{xml}</div> }))
afterEach(() => { cleanup();configureWorkflowPlatformRuntime({}) })

const variants = [
  { kind: 'MAIN', root: '/workflow/workflows', endpoint: 'workflow-definitions', List: WorkflowsPage, View: WorkflowVersionPage },
  { kind: 'REUSABLE', root: '/workflow/workflows', endpoint: 'workflow-definitions', List: WorkflowsPage, View: WorkflowVersionPage },
  { kind: 'DECISION', root: '/workflow/decisions', endpoint: 'decision-definitions', List: DecisionsPage, View: DecisionVersionPage },
]

it.each(variants)('$kind does not show authoring controls for the other domain roles', async variant => {
  mount(variant, variant.kind === 'DECISION' ? ['workflow-editor', 'workflow-publisher'] : ['decision-editor', 'decision-publisher'])
  fireEvent.click(await screen.findByRole('link', { name: 'Open' }))
  await screen.findByLabelText('Published diagram')
  expect(screen.queryByRole('link', { name: 'Edit' })).not.toBeInTheDocument()
  expect(screen.queryByRole('link', { name: 'Review drafts' })).not.toBeInTheDocument()
  expect(screen.queryByRole('button', { name: /Export XML/ })).not.toBeInTheDocument()
})

function mount(variant: typeof variants[number], roles: string[], draft = false) {
  const requests: Array<{ path: string; method: string }> = []
  const gateway = '/api/services/workflow-platform/api/v1'
  const casesGateway = '/api/services/workflow-platform-cases/api/v1'
  const definition = { id: 'example', key: 'example', name: 'Published example', workflowType: variant.kind, status: 'PUBLISHED', latestPublishedVersion: 3, ...(draft ? { latestDraftVersion: 4 } : {}) }
  configureWorkflowPlatformRuntime({ roles, workflowApiBasePath: gateway, caseApiBasePath: casesGateway, fetcher: async (path, init) => {
    requests.push({ path, method: init?.method ?? 'GET' })
    if (!path.startsWith(gateway) && !path.startsWith(casesGateway)) throw new Error('Request bypassed configured Gateway')
    const route = path.slice(gateway.length)
    const data = route.includes('/owned?') || route.endsWith('/awaiting-publication') ? { items: [], size: 100, totalElements: 0 }
      : route === `/${variant.endpoint}/example/versions/3` ? { id: 'version-three', version: 3, status: 'PUBLISHED', bpmnXml: '<published />', dmnXml: '<published />' }
      : route === `/${variant.endpoint}/example` ? { definition }
      : route.split('?')[0] === `/${variant.endpoint}` ? [definition] : []
    return new Response(JSON.stringify(data), { headers: { 'Content-Type': 'application/json' } })
  } })
  const { root, List, View } = variant
  render(<MemoryRouter initialEntries={[root]}><Routes>
    <Route path={root} element={<List />} />
    <Route path={`${root}/:id/versions/:version`} element={<View />} />
    <Route path={`${root}/:id/edit`} element={<div>Personal draft editor destination</div>} />
  </Routes></MemoryRouter>)
  return requests
}

it.each(variants)('$kind opens the published version read-only, then offers Edit inside the view', async variant => {
  const requests = mount(variant, [variant.kind === 'DECISION' ? 'decision-editor' : 'workflow-editor'])
  const open = await screen.findByRole('link', { name: 'Open' })
  expect(open).toHaveAttribute('href', `${variant.root}/example/versions/3?from=${variant.kind === 'DECISION' ? 'decisions' : 'workflows'}`)
  fireEvent.click(open)
  expect(await screen.findByLabelText('Published diagram')).toHaveTextContent('<published />')
  expect(screen.getByRole('link', { name: variant.kind === 'DECISION' ? '← Decisions' : '← Workflows' })).toHaveAttribute('href', variant.root)
  expect(requests.every(request => request.method === 'GET')).toBe(true)
  const edit = screen.getByRole('link', { name: 'Edit' })
  expect(edit).toHaveAttribute('href', `${variant.root}/example/edit`)
  fireEvent.click(edit)
  expect(await screen.findByText('Personal draft editor destination')).toBeInTheDocument()
})

it.each(variants)('$kind keeps publisher-only viewing separate from editing', async variant => {
  mount(variant, [variant.kind === 'DECISION' ? 'decision-publisher' : 'workflow-publisher'])
  fireEvent.click(await screen.findByRole('link', { name: 'Open' }))
  await screen.findByLabelText('Published diagram')
  expect(screen.queryByRole('link', { name: 'Edit' })).not.toBeInTheDocument()
  expect(screen.queryByRole('link', { name: 'Review drafts' })).toBeNull()
  fireEvent.click(screen.getByRole('link', { name: variant.kind === 'DECISION' ? '← Decisions' : '← Workflows' }))
  expect(await screen.findByRole('link', { name: 'Open' })).toBeInTheDocument()
})

it.each(variants)('$kind retains Edit when a draft exists beside a publication', async variant => {
  mount(variant, [variant.kind === 'DECISION' ? 'decision-editor' : 'workflow-editor'], true)
  expect(await screen.findByRole('link', { name: 'Edit' })).toHaveAttribute('href', `${variant.root}/example/edit`)
  expect(screen.queryByRole('link', { name: 'Open' })).not.toBeInTheDocument()
})
