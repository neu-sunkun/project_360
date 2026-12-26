import { afterEach, expect, it, vi } from 'vitest'
import { api } from './client'
import { configureWorkflowPlatformRuntime } from '../platform/runtime'

afterEach(() => configureWorkflowPlatformRuntime({}))
it('lists all incidents through Workflow Service with no implicit status or category filter', async () => {
  const fetcher = vi.fn().mockImplementation(async () => new Response('{}', { status: 200 }))
  configureWorkflowPlatformRuntime({ fetcher, workflowApiBasePath: '/workflow-api' })
  await api.listIncidents()
  expect(fetcher.mock.calls[0][0]).toBe('/workflow-api/incidents?page=0&size=25')
  expect(fetcher.mock.calls[0][1].headers).toEqual({ 'Content-Type': 'application/json' })
  await api.listIncidents({ status: 'RESOLVED', category: 'PROCESS_START', severity: 'ERROR' }, 2, 50)
  expect(fetcher.mock.calls[1][0]).toBe('/workflow-api/incidents?page=2&size=50&status=RESOLVED&category=PROCESS_START&severity=ERROR')
})
