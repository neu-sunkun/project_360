import { afterEach, expect, it, vi } from 'vitest'
import { api } from './client'
import { configureWorkflowPlatformRuntime } from '../platform/runtime'

afterEach(() => configureWorkflowPlatformRuntime({}))

it('sends combined text and ISO dates to the paged Case API without altering other search characters', async () => {
  const fetcher = vi.fn(async (_url: string, _init?: RequestInit) => new Response('{}'))
  configureWorkflowPlatformRuntime({ fetcher, caseApiBasePath: '/services/workflow-platform-cases/api/v1' })
  await api.listCases(2, 50, 'CA_% &', '2026-10-11', '2026-10-12')
  const url = new URL(fetcher.mock.calls[0][0] as string, 'http://localhost')
  expect(url.pathname).toBe('/services/workflow-platform-cases/api/v1/cases/page')
  expect(Object.fromEntries(url.searchParams)).toEqual({ page: '2', size: '50', stable: 'true', search: 'CA_% &', createdFrom: '2026-10-11', createdTo: '2026-10-12' })
})

it('omits blank date filters and keeps the existing default request', async () => {
  const fetcher = vi.fn(async (_url: string, _init?: RequestInit) => new Response('{}'))
  configureWorkflowPlatformRuntime({ fetcher, caseApiBasePath: '/case-api/api/v1' })
  await api.listCases()
  expect(fetcher).toHaveBeenLastCalledWith('/case-api/api/v1/cases/page?page=0&size=25&stable=true', expect.any(Object))
  await api.listCases(0, 25, '', '', '2026-10-12')
  expect(fetcher).toHaveBeenLastCalledWith('/case-api/api/v1/cases/page?page=0&size=25&stable=true&createdTo=2026-10-12', expect.any(Object))
})

it('passes the saved snapshot token without losing applied filters', async () => {
  const fetcher=vi.fn(async(_url:string,_init?:RequestInit)=>new Response('{}'))
  configureWorkflowPlatformRuntime({fetcher,caseApiBasePath:'/case-api/api/v1'})
  await api.listCases(2,25,'Contract','2026-10-11','','saved-snapshot')
  const url=new URL(fetcher.mock.calls[0][0] as string,'http://localhost')
  expect(Object.fromEntries(url.searchParams)).toEqual({page:'2',size:'25',stable:'true',snapshot:'saved-snapshot',search:'Contract',createdFrom:'2026-10-11'})
})
