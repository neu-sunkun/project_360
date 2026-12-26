import { act, cleanup, fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import { forwardRef, useImperativeHandle, useState } from 'react'
import { MemoryRouter, Route, Routes } from 'react-router-dom'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { configureWorkflowPlatformRuntime } from '../../../../flowable-shared-components/src/platform/runtime'
import { DesignerPage } from './DesignerPage'

vi.mock('../../../../flowable-shared-components/src/components/BpmnEditor', () => ({ BpmnEditor: forwardRef(function Editor({ xml, disabled }: { xml: string; disabled: boolean }, ref) {
  const [value, setValue] = useState(xml)
  useImperativeHandle(ref, () => ({ saveXml: async () => value }))
  return <textarea aria-label="Live canvas" value={value} disabled={disabled} onChange={event => setValue(event.target.value)} />
}) }))
vi.mock('../../../../flowable-shared-components/src/components/BpmnReadOnlyViewer', () => ({
  BpmnReadOnlyViewer: ({ xml }: { xml: string }) => <div aria-label="Published workflow">{xml}</div>,
}))
vi.mock('../../../../flowable-shared-components/src/bpmn/validateDiagram', () => ({ validateDiagram: vi.fn().mockResolvedValue([]) }))

const id = '00000000-0000-0000-0000-000000000001'
const initialDraft = { id: 'draft-3', workflowDefinitionId: id, version: 3, status: 'DRAFT', bpmnXml: '<xml>original</xml>', lockVersion: 4 }
type Draft = typeof initialDraft
let currentDraft: Draft | null
let published: Draft[]
let streams: ReadableStreamDefaultController<Uint8Array>[]
let failRefresh: boolean
let rejectSave: boolean
const reply = (data: unknown, status = 200) => new Response(JSON.stringify(data), { status, headers: { 'Content-Type': 'application/json' } })
function broadcast() { streams.forEach(stream => stream.enqueue(new TextEncoder().encode('event: change\ndata: {}\n\n'))) }
beforeEach(() => {
  currentDraft = { ...initialDraft }; published = []; streams = []; failRefresh = false; rejectSave = false
  configureWorkflowPlatformRuntime({ workflowApiBasePath: '/workflow-api', fetcher: async (url, init = {}) => {
    if (url.endsWith('/changes')) return new Response(new ReadableStream({ start(controller) { streams.push(controller) } }), { headers: { 'Content-Type': 'text/event-stream' } })
    if (url.includes('workflow-watches')) return reply({ watching: false })
    if (url.endsWith('/draft/open') || url.endsWith('/dependency-review')) {
      if (failRefresh && url.endsWith('/draft/open')) return reply({ code: 'UNAVAILABLE', message: 'Refresh unavailable' }, 503)
      return reply({ revision: 0, draft: currentDraft, updates: [] })
    }
    if (url.endsWith('/draft') && init.method === 'PUT') {
      if (rejectSave || !currentDraft) return reply({ code: 'WORKFLOW_DRAFT_NOT_FOUND', message: 'Raw missing draft error' }, 404)
      const body = JSON.parse(String(init.body))
      if (body.lockVersion !== currentDraft.lockVersion) return reply({ code: 'DRAFT_CONCURRENTLY_MODIFIED', message: 'Raw stale save error' }, 409)
      currentDraft = { ...currentDraft, bpmnXml: body.bpmnXml, lockVersion: currentDraft.lockVersion + 1 }
      broadcast()
      return reply(currentDraft)
    }
    if (url.endsWith('/publish')) {
      const result = { ...currentDraft!, status: 'PUBLISHED' }; published = [result]; currentDraft = null; broadcast(); return reply(result)
    }
    if (url.endsWith('/versions')) return reply(published)
    if (url === `/workflow-api/workflow-definitions/${id}`) return reply({ definition: { id, name: 'Concurrent workflow', workflowType: 'MAIN' }, draft: currentDraft })
    return reply([])
  } })
})
afterEach(() => { cleanup(); configureWorkflowPlatformRuntime({}) })
function editor() {
  return render(<MemoryRouter initialEntries={[`/workflow/workflows/${id}/edit`]}><Routes>
    <Route path="/workflow/workflows/:id/edit" element={<DesignerPage />} />
    <Route path="/workflow/workflows/:id/versions" element={<div>Published versions</div>} />
  </Routes></MemoryRouter>)
}
async function externallyChanged(next: Draft | null) {
  currentDraft = next
  await act(async () => broadcast())
}

it('warns the second editor after the first saves and refresh loads the saved canvas', async () => {
  const first = within(editor().container)
  const second = within(editor().container)
  await first.findByLabelText('Live canvas'); await second.findByLabelText('Live canvas')
  await waitFor(() => expect(streams).toHaveLength(2))
  fireEvent.change(first.getByLabelText('Live canvas'), { target: { value: '<xml>first saved</xml>' } })
  fireEvent.change(second.getByLabelText('Live canvas'), { target: { value: '<xml>second unsaved</xml>' } })
  fireEvent.click(first.getByRole('button', { name: 'Save draft' }))
  await first.findByText('Draft version 3 saved')
  expect(first.queryByText(/This workflow has changed/)).not.toBeInTheDocument()
  expect(await second.findByRole('status')).toHaveTextContent('This workflow has changed in another session.')
  expect(second.getByLabelText('Live canvas')).toHaveValue('<xml>second unsaved</xml>')
  for (const name of ['Save draft', 'Validate', 'Publish']) expect(second.getByRole('button', { name })).toBeDisabled()
  fireEvent.click(second.getByRole('button', { name: 'Refresh' }))
  await waitFor(() => expect(second.getByLabelText('Live canvas')).toHaveValue('<xml>first saved</xml>'))
  expect(second.queryByRole('status')).not.toBeInTheDocument()
  expect(second.getByRole('button', { name: 'Save draft' })).toBeEnabled()
})

it('detects publication without clicking Publish and Refresh opens the latest immutable workflow', async () => {
  const first = within(editor().container)
  const second = within(editor().container)
  await first.findByLabelText('Live canvas'); await second.findByLabelText('Live canvas')
  await waitFor(() => expect(streams).toHaveLength(2))
  fireEvent.change(first.getByLabelText('Live canvas'), { target: { value: '<xml>published latest</xml>' } })
  fireEvent.change(second.getByLabelText('Live canvas'), { target: { value: '<xml>unsaved</xml>' } })
  fireEvent.click(first.getByRole('button', { name: 'Publish' }))
  await waitFor(() => expect(currentDraft).toBeNull())
  expect(first.queryByText(/This workflow has changed/)).not.toBeInTheDocument()
  await second.findByRole('status')
  expect(second.getByLabelText('Live canvas')).toHaveValue('<xml>unsaved</xml>')
  fireEvent.click(second.getByRole('button', { name: 'Refresh' }))
  expect(await second.findByText('Viewing published version 3')).toBeInTheDocument()
  expect(second.getByLabelText('Published workflow')).toHaveTextContent('<xml>published latest</xml>')
  expect(second.queryByLabelText('Live canvas')).not.toBeInTheDocument()
  expect(second.queryByRole('button', { name: 'Publish' })).not.toBeInTheDocument()
})

it('loads a replacement draft even when its revision counter is lower', async () => {
  editor(); await screen.findByLabelText('Live canvas')
  await externallyChanged({ ...initialDraft, id: 'draft-4', version: 4, lockVersion: 0, bpmnXml: '<xml>replacement</xml>' })
  fireEvent.click(await screen.findByRole('button', { name: 'Refresh' }))
  await waitFor(() => expect(screen.getByLabelText('Live canvas')).toHaveValue('<xml>replacement</xml>'))
  expect(screen.getByText('Draft 4')).toBeInTheDocument()
})

it('keeps unsaved work and the warning when Refresh fails, then permits retry', async () => {
  editor(); await screen.findByLabelText('Live canvas')
  fireEvent.change(screen.getByLabelText('Live canvas'), { target: { value: '<xml>keep me</xml>' } })
  await externallyChanged({ ...initialDraft, lockVersion: 5, bpmnXml: '<xml>latest</xml>' })
  failRefresh = true
  fireEvent.click(await screen.findByRole('button', { name: 'Refresh' }))
  await screen.findByText('Refresh unavailable')
  expect(screen.getByLabelText('Live canvas')).toHaveValue('<xml>keep me</xml>')
  failRefresh = false
  fireEvent.click(screen.getByRole('button', { name: 'Refresh' }))
  await waitFor(() => expect(screen.getByLabelText('Live canvas')).toHaveValue('<xml>latest</xml>'))
})

it('turns a missing-draft action race into the same warning instead of a raw error', async () => {
  editor(); await screen.findByLabelText('Live canvas')
  rejectSave = true
  fireEvent.click(screen.getByRole('button', { name: 'Publish' }))
  expect(await screen.findByRole('status')).toHaveTextContent('Refresh replaces them with the latest saved version.')
  expect(screen.queryByText('Raw missing draft error')).not.toBeInTheDocument()
})

it('turns an outdated-save race into the warning before live delivery', async () => {
  editor(); await screen.findByLabelText('Live canvas')
  currentDraft = { ...initialDraft, lockVersion: 5 }
  fireEvent.click(screen.getByRole('button', { name: 'Save draft' }))
  expect(await screen.findByRole('status')).toHaveTextContent('This workflow has changed in another session.')
  expect(screen.queryByText('Raw stale save error')).not.toBeInTheDocument()
})

it('does not warn on unchanged background reads', async () => {
  editor(); await screen.findByLabelText('Live canvas')
  await externallyChanged({ ...initialDraft })
  expect(screen.queryByRole('status')).not.toBeInTheDocument()
  expect(screen.getByRole('button', { name: 'Save draft' })).toBeEnabled()
})
