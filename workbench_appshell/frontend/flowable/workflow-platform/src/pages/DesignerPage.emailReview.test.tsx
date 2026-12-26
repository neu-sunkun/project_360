import { forwardRef, useEffect, useImperativeHandle, useState } from 'react'
import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react'
import { MemoryRouter, Route, Routes } from 'react-router-dom'
import { afterEach, expect, it, vi } from 'vitest'
import { configureWorkflowPlatformRuntime } from '../../../../flowable-shared-components/src/platform/runtime'
import { DesignerPage } from './DesignerPage'

vi.mock('../../../../flowable-shared-components/src/components/BpmnEditor', () => ({ BpmnEditor: forwardRef(function Editor({ xml }: { xml: string }, ref) {
  const [value, setValue] = useState(xml)
  useEffect(() => setValue(xml), [xml])
  useImperativeHandle(ref, () => ({ saveXml: async () => value }))
  return <textarea aria-label="Live BPMN" value={value} onChange={event => setValue(event.target.value)} />
}) }))
vi.mock('../../../../flowable-shared-components/src/components/BpmnReadOnlyViewer', () => ({ BpmnReadOnlyViewer: () => null }))
vi.mock('../../../../flowable-shared-components/src/bpmn/validateDiagram', () => ({ validateDiagram: vi.fn().mockResolvedValue([]) }))
vi.mock('../../../../flowable-shared-components/src/platform/live', () => ({ followModuleChanges: vi.fn() }))

afterEach(() => { cleanup(); vi.restoreAllMocks(); configureWorkflowPlatformRuntime({}) })

function arrange(conflict = false, unavailableCatalogue = false) {
  let catalogueReads = 0
  let draft = { id: 'draft', workflowDefinitionId: 'workflow', version: 2, status: 'DRAFT', lockVersion: 3, bpmnXml: '<workflow templateVersion="1" />' }
  let revision = 4
  let updates = [{ elementId: 'email', kind: 'EMAIL_TEMPLATE', dependencyId: 'opaque-template-id', name: 'workflow.approval', previousVersion: 1, targetVersion: 2 }]
  const response = (value: unknown, status = 200) => new Response(JSON.stringify(value), { status, headers: { 'Content-Type': 'application/json' } })
  const http = vi.fn(async (input: string, init?: RequestInit) => {
    const path = input.replace('/api/v1', '')
    if (input.startsWith('/notifications/workflow-watches/')) return response({ watching: true })
    if (path === '/workflow-definitions/workflow') return response({ definition: { id: 'workflow', name: 'Approval', workflowType: 'MAIN' }, draft })
    if (path.endsWith('/draft/open')) return response({ draft, revision, updates })
    if (path.endsWith('/dependency-review')) {
      if (init?.method === 'POST') {
        if (conflict) return response({ code: 'DEPENDENCY_REVIEW_CHANGED', message: 'Review changed; your edits are preserved.' }, 409)
        const body = JSON.parse(String(init.body))
        draft = { ...draft, lockVersion: 4, bpmnXml: body.applyUpdates ? body.bpmnXml.replace('templateVersion="1"', 'templateVersion="2"') : body.bpmnXml }
        revision = 5
        updates = []
      }
      return response({ draft, revision, updates })
    }
    if (path === '/notification-templates') return response([{ key: 'workflow.approval', latestVersion: 2 }])
    if (path === '/notification-templates/versions') {
      if (++catalogueReads > 1 && unavailableCatalogue) return response({ code: 'NOTIFICATION_SERVICE_UNAVAILABLE', message: 'Template catalogue is unavailable.' }, 503)
      return response([{ key: 'workflow.approval', version: 2, subject: 'Updated' }])
    }
    if (path.endsWith('/versions') || path.endsWith('reusable-versions') || path.endsWith('published-versions') || path.endsWith('business-calendars')) return response([])
    throw new Error(`Unexpected request: ${input}`)
  })
  configureWorkflowPlatformRuntime({ fetcher: http, workflowApiBasePath: '/api/v1', caseApiBasePath: '/api/v1' })
  render(<MemoryRouter initialEntries={['/workflow/workflows/workflow/edit']}><Routes>
    <Route path="/workflow/workflows/:id/edit" element={<DesignerPage />} />
  </Routes></MemoryRouter>)
  return http
}

it.each([true, false])('reviews an email update with current unsaved XML (apply: %s)', async apply => {
  const http = arrange()
  await screen.findByRole('status', { name: 'Pending dependency updates' })
  expect(screen.getByRole('link', { name: 'workflow.approval' })).toHaveAttribute('href', '/workflow/email-templates?templateKey=workflow.approval&version=2')
  expect(screen.getByText(/Email template/)).toBeInTheDocument()
  const live = '<workflow templateVersion="1" name="Unsaved change" />'
  fireEvent.change(screen.getByLabelText('Live BPMN'), { target: { value: live } })
  fireEvent.click(screen.getByRole('button', { name: apply ? 'Apply updates and mark reviewed' : 'Keep selected versions for this draft' }))
  await waitFor(() => expect(screen.getByLabelText('Live BPMN')).toHaveValue(apply ? live.replace('"1"', '"2"') : live))
  const command = http.mock.calls.find(([url, init]) => url.endsWith('/dependency-review') && init?.method === 'POST')
  expect(JSON.parse(String(command?.[1]?.body))).toEqual({ bpmnXml: live, lockVersion: 3, reviewRevision: 4, applyUpdates: apply })
  expect(screen.queryByRole('status', { name: 'Pending dependency updates' })).not.toBeInTheDocument()
})

it('retains unsaved editor content after a stale email dependency review is rejected', async () => {
  arrange(true)
  await screen.findByRole('status', { name: 'Pending dependency updates' })
  const live = '<workflow templateVersion="1" name="Keep my work" />'
  fireEvent.change(screen.getByLabelText('Live BPMN'), { target: { value: live } })
  fireEvent.click(screen.getByRole('button', { name: 'Apply updates and mark reviewed' }))
  expect(await screen.findByText('Review changed; your edits are preserved.')).toBeInTheDocument()
  expect(screen.getByLabelText('Live BPMN')).toHaveValue(live)
})

it.each([true, false])('preserves work during a catalogue outage and permits Keep (apply: %s)', async apply => {
  const http = arrange(false, true)
  await screen.findByRole('status', { name: 'Pending dependency updates' })
  const live = '<workflow templateVersion="1" name="Offline author work" />'
  fireEvent.change(screen.getByLabelText('Live BPMN'), { target: { value: live } })
  fireEvent.click(screen.getByRole('button', { name: apply ? 'Apply updates and mark reviewed' : 'Keep selected versions for this draft' }))
  if (apply) expect(await screen.findByText('Template catalogue is unavailable.')).toBeInTheDocument()
  else await waitFor(() => expect(screen.queryByRole('status', { name: 'Pending dependency updates' })).not.toBeInTheDocument())
  expect(screen.getByLabelText('Live BPMN')).toHaveValue(live)
  expect(http.mock.calls.filter(([url, init]) => url.endsWith('/dependency-review') && init?.method === 'POST')).toHaveLength(apply ? 0 : 1)
})
