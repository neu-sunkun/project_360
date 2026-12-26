import { afterEach, expect, it, vi } from 'vitest'
import { api } from './client'
import { configureWorkflowPlatformRuntime } from '../platform/runtime'

afterEach(() => configureWorkflowPlatformRuntime({}))

it('keeps Workflow and Cases mutation data intact while leaving identity to the authenticated gateway', async () => {
  const fetcher = vi.fn(async (_url: string, _init?: RequestInit) => new Response('{}'))
  configureWorkflowPlatformRuntime({ fetcher, workflowApiBasePath: '/services/workflow-platform/api/v1', caseApiBasePath: '/services/workflow-platform-cases/api/v1' })
  const workflow = { name: 'Approval', workflowType: 'MAIN' as const }
  const businessCase = { requestTypeCode: 'TEST', payload: { value: 10 } }
  await api.createWorkflow(workflow)
  await api.createCase(businessCase)
  const file = new File(['Date,Name\n2026-10-08,Holiday'], 'dates.csv', { type: 'text/csv' })
  await api.previewCalendarImport(1, file)
  const calls = fetcher.mock.calls
  expect(calls[0][0]).toBe('/services/workflow-platform/api/v1/workflow-definitions')
  expect(calls[1][0]).toBe('/services/workflow-platform-cases/api/v1/cases')
  expect(JSON.parse(calls[0][1]!.body as string)).toEqual(workflow)
  expect(JSON.parse(calls[1][1]!.body as string)).toEqual(businessCase)
  for (const [, init] of calls) expect(new Headers(init?.headers).has('x-actor')).toBe(false)
  // The browser sets the multipart boundary; attribution must not add an upload header/default.
  expect(new Headers(calls[2][1]?.headers).has('content-type')).toBe(false)
  expect((calls[2][1]!.body as FormData).get('file')).toBe(file)
})
