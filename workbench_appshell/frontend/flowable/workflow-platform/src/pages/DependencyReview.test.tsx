import { cleanup, fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import { forwardRef, useImperativeHandle, useState } from 'react'
import { MemoryRouter, Route, Routes } from 'react-router-dom'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { focusManager } from '@tanstack/react-query'
import { configureWorkflowPlatformRuntime } from '../../../../flowable-shared-components/src/platform/runtime'
import { DesignerPage } from './DesignerPage'
import { WorkflowsPage } from './WorkflowsPage'

vi.mock('../../../../flowable-shared-components/src/components/BpmnEditor', () => ({ BpmnEditor: forwardRef(function Editor({ xml }: { xml: string }, ref) {
  const [value, setValue] = useState(xml)
  useImperativeHandle(ref, () => ({ saveXml: async () => value }))
  return <textarea aria-label="Live canvas" value={value} onChange={event => setValue(event.target.value)} />
}) }))
const id = '00000000-0000-0000-0000-000000000001'
const draft = { id: 'draft-2', workflowDefinitionId: id, version: 2, status: 'DRAFT', bpmnXml: '<xml>saved</xml>', lockVersion: 4 }
const definition = { id, key: 'fixture', name: 'Fixture workflow', status: 'DRAFT', workflowType: 'MAIN', latestDraftVersion: 2, needsReview: true }
const update = { elementId: 'rule', kind: 'DMN', dependencyId: 'decision-id', name: 'Routing decision', previousVersion: 1, targetVersion: 2 }
let snapshot: any
let watching: boolean
let posts: any[]
let rejectReview: boolean
const reply = (data: unknown, status = 200) => new Response(JSON.stringify(data), { status, headers: { 'Content-Type': 'application/json' } })
beforeEach(() => {
  snapshot = { revision: 2, draft, updates: [update] }; watching = false; posts = []; rejectReview = false
  configureWorkflowPlatformRuntime({ workflowApiBasePath: '/workflow-api', fetcher: async (url, init = {}) => {
    if (url.includes('/workflow-watches/')) {
      if (init.method === 'PUT') { posts.push(JSON.parse(String(init.body))); watching = JSON.parse(String(init.body)).watching }
      return reply({ watching })
    }
    if (url.endsWith('/draft/open') || url.endsWith('/dependency-review') && init.method !== 'POST') return reply(snapshot)
    if (url.endsWith('/dependency-review')) {
      const body = JSON.parse(String(init.body)); posts.push(body)
      if (rejectReview) return reply({ code: 'DEPENDENCY_REVIEW_CHANGED', message: 'Dependency updates changed. Your canvas is preserved.' }, 409)
      snapshot = { revision: 3, draft: { ...draft, bpmnXml: body.bpmnXml, lockVersion: 5 }, updates: [] }; return reply(snapshot)
    }
    if (url.endsWith('/versions') || url.includes('reusable-versions') || url.includes('published-versions') || url.includes('calendars') || url.includes('notification')) return reply([])
    if (url === '/workflow-api/workflow-definitions?type=MAIN') return reply([
      { ...definition, id: 'published', name: 'Published item', status: 'PUBLISHED', needsReview: undefined, latestDraftVersion: undefined },
      { ...definition, id: 'ordinary', name: 'Ordinary draft', needsReview: false },
      { ...definition, id: 'review', name: 'Review item' },
    ])
    return reply({ definition, draft })
  } })
})
afterEach(() => { cleanup(); configureWorkflowPlatformRuntime({}); focusManager.setFocused(undefined) })
function editor() { render(<MemoryRouter initialEntries={[`/workflow/workflows/${id}/edit`]}><Routes><Route path="/workflow/workflows/:id/edit" element={<DesignerPage />} /></Routes></MemoryRouter>) }

it('shows the pending versions and applies them using the live unsaved canvas', async () => {
  editor()
  expect(await screen.findByRole('status', { name: 'Pending dependency updates' })).toHaveTextContent('Routing decision')
  expect(screen.getByRole('button', { name: 'Publish' })).toBeDisabled()
  fireEvent.change(screen.getByLabelText('Live canvas'), { target: { value: '<xml>unsaved author work</xml>' } })
  fireEvent.click(screen.getByRole('button', { name: 'Apply updates and mark reviewed' }))
  await waitFor(() => expect(posts[0]).toMatchObject({ bpmnXml: '<xml>unsaved author work</xml>', lockVersion: 4, reviewRevision: 2, applyUpdates: true }))
  expect(await screen.findByText('Dependency updates applied. Validate the draft before publishing.')).toBeInTheDocument()
  expect(screen.getByLabelText('Live canvas')).toHaveValue('<xml>unsaved author work</xml>')
})
it('refreshes pending updates while preserving the canvas and retains it on a review conflict', async () => {
  snapshot = { ...snapshot, updates: [] }
  editor(); await screen.findByLabelText('Live canvas')
  fireEvent.change(screen.getByLabelText('Live canvas'), { target: { value: '<xml>still unsaved</xml>' } })
  snapshot = { ...snapshot, revision: 3, updates: [{ ...update, targetVersion: 3 }] }
  focusManager.setFocused(false); focusManager.setFocused(true)
  expect(await screen.findByRole('status', { name: 'Pending dependency updates' })).toHaveTextContent('v3')
  expect(screen.getByLabelText('Live canvas')).toHaveValue('<xml>still unsaved</xml>')
  rejectReview = true
  fireEvent.click(screen.getByRole('button', { name: 'Keep selected versions for this draft' }))
  expect(await screen.findByText('Dependency updates changed. Your canvas is preserved.')).toBeInTheDocument()
  expect(screen.getByLabelText('Live canvas')).toHaveValue('<xml>still unsaved</xml>')
})
it('allows personal watching and unwatching without submitting a recipient or owner', async () => {
  editor()
  const watch = await screen.findByRole('button', { name: 'Watch this workflow' })
  await waitFor(() => expect(watch).toBeEnabled()); fireEvent.click(watch)
  fireEvent.click(await screen.findByRole('button', { name: 'Watching workflow' }))
  await waitFor(() => expect(posts).toEqual([{ watching: true }, { watching: false }]))
})
it('uses the existing status column and puts review items before ordinary drafts and published items', async () => {
  render(<MemoryRouter><WorkflowsPage /></MemoryRouter>)
  await screen.findByText('Review item')
  const rows = within(screen.getByRole('table', { name: 'Workflows' })).getAllByRole('row')
  expect(rows[1]).toHaveTextContent('Review item'); expect(rows[1]).toHaveTextContent('Needs review')
  expect(rows[2]).toHaveTextContent('Ordinary draft'); expect(rows[2]).toHaveTextContent('Draft')
  expect(rows[3]).toHaveTextContent('Published item')
})
