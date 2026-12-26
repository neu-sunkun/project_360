import { createRequire } from 'node:module'
import { delimiter, dirname } from 'node:path'
import { fileURLToPath } from 'node:url'

const require = createRequire(import.meta.url)
const { test, expect } = require(require.resolve('playwright/test', {
  paths: [process.cwd(), ...process.env.PATH.split(delimiter).map(dirname)],
}))
const origin = process.env.WORKBENCH_E2E_URL ?? 'http://127.0.0.1:5194'
const casesAssets = new URL('../../mfe-cases/dist/', import.meta.url)
const workflowApi = '/api/services/workflow-platform/api/v1'
const caseApi = '/api/services/workflow-platform-cases/api/v1'
const mainId = '00000000-0000-4000-8000-000000000001'
const childId = '00000000-0000-4000-8000-000000000002'
const nestedId = '00000000-0000-4000-8000-000000000003'
const child = { callActivityId: 'review', processInstanceId: 'child-run', workflowKey: 'child_review', workflowVersion: 2, status: 'COMPLETED' }
const item = {
  id: 7, caseNumber: 'CASE-7', requestTypeName: 'Contract request', requestTypeCode: 'CONTRACT',
  status: 'PENDING_APPROVAL', payload: {}, createdBy: 'case-user', createdAt: '2026-10-21T00:00:00Z',
  workflow: { workflowDefinitionKey: 'contract', workflowDefinitionVersion: 1, workflowInstanceId: 'root-run', status: 'RUNNING' },
}

const call = (node, key, id, version) =>
  `<callActivity id="${node}" calledElement="${key}" app:reusableWorkflowId="${id}" app:reusableWorkflowVersion="${version}"/>`
const bpmn = (process, node, body) => `<definitions xmlns="http://www.omg.org/spec/BPMN/20100524/MODEL"
  xmlns:app="https://uobkh.example/workflow-platform/bpmn" xmlns:bpmndi="http://www.omg.org/spec/BPMN/20100524/DI"
  xmlns:dc="http://www.omg.org/spec/DD/20100524/DC" targetNamespace="https://example.com/test">
  <process id="${process}">${body}</process>
  <bpmndi:BPMNDiagram id="diagram"><bpmndi:BPMNPlane id="plane" bpmnElement="${process}">
    <bpmndi:BPMNShape id="shape" bpmnElement="${node}"><dc:Bounds x="80" y="80" width="100" height="80"/></bpmndi:BPMNShape>
  </bpmndi:BPMNPlane></bpmndi:BPMNDiagram></definitions>`
const mainXml = bpmn('contract', 'review', call('review', child.workflowKey, childId, 2))
const childXml = bpmn(child.workflowKey, 'signoff', call('signoff', 'signoff', nestedId, 3))
const nestedXml = bpmn('signoff', 'approval', '<userTask id="approval" name="Final sign-off"/>')
const diagram = (processInstanceId, bpmnXml, childProcesses = []) => ({
  processInstanceId, bpmnXml, childProcesses, completedActivityIds: [], activeActivityIds: [],
})

test('a case user loads the workflow panel and nested approval plan', async ({ page }) => {
  const errors = []
  const authoringReads = []
  const catalogQueries = []
  const scopedReads = []
  page.on('pageerror', error => errors.push(error.message))
  page.on('console', message => { if (message.type() === 'error') errors.push(message.text()) })
  page.on('response', response => { if (response.status() >= 400) errors.push(`${response.status()} ${response.url()}`) })
  page.on('requestfailed', request => {
    if (request.failure()?.errorText !== 'net::ERR_ABORTED') errors.push(`${request.failure()?.errorText} ${request.url()}`)
  })
  await page.route(`${origin}/ui/cases/*`, async route => {
    const file = new URL(route.request().url()).pathname.split('/').at(-1)
    await route.fulfill({ path: fileURLToPath(new URL(file, casesAssets)) })
  })
  await page.route(`${origin}/api/**`, async route => {
    const url = new URL(route.request().url())
    const path = url.pathname.replace(workflowApi, '/workflow').replace(caseApi, '/case-api')
    if (/^\/workflow\/workflow-definitions\/[^/]+(?:\/versions\/[^/]+)?$/.test(path)) {
      authoringReads.push(path)
      return route.fulfill({ status: 403, json: { code: 'AUTHORING_FORBIDDEN' } })
    }
    if (path === '/workflow/workflow-definitions') catalogQueries.push(url.search)
    if (path.includes('/workflow-versions/')) scopedReads.push(path)
    if (['/case-api/cases/changes', '/api/notifications/stream'].includes(path)) {
      return route.fulfill({ contentType: 'text/event-stream', body: ': connected\n\n' })
    }
    const responses = {
      '/api/auth/config': { mode: 'backend' },
      '/api/auth/session': { idleTimeoutMs: 300000 },
      '/api/me': { provider: 'entra', oid: 'case-user', name: 'Case Viewer', roles: ['case-user'] },
      '/api/modules': { modules: [{ key: 'cases', path: '/workflow/cases', label: 'Cases', group: 'Workflow',
        type: 'federated', manifestUrl: '/ui/cases/manifest.json' }] },
      '/api/notifications/summary': { unreadCount: 0, items: [] },
      '/case-api/cases/7': item,
      '/case-api/cases/7/workflow/sync': item,
      '/workflow/tasks': [],
      '/workflow/workflow-definitions': [
        { id: mainId, name: 'Contract approval', workflowType: 'MAIN' },
        { id: childId, name: 'Compliance review', workflowType: 'REUSABLE' },
      ],
      '/workflow/process-instances/root-run': { processInstanceId: 'root-run', workflowDefinitionId: mainId,
        workflowKey: 'contract', workflowVersion: 1, status: 'RUNNING', variables: {} },
      '/workflow/process-instances/child-run': { ...child, workflowDefinitionId: childId, variables: {} },
      '/workflow/process-instances/root-run/diagram': diagram('root-run', mainXml, [child]),
      '/workflow/process-instances/child-run/diagram': diagram('child-run', childXml),
      '/workflow/process-instances/root-run/timeline': { items: [], totalPages: 0, size: 50, last: true },
      '/workflow/process-instances/root-run/group-voting': [],
      [`/workflow/process-instances/root-run/workflow-versions/${childId}/2`]: { bpmnXml: childXml },
      [`/workflow/process-instances/root-run/workflow-versions/${nestedId}/3`]: { bpmnXml: nestedXml },
    }
    if (Object.hasOwn(responses, path)) return route.fulfill({ json: responses[path] })
    errors.push(`Unexpected API request ${route.request().method()} ${path}`)
    return route.fulfill({ status: 500, json: { message: 'Missing mock' } })
  })

  await page.goto(`${origin}/workflow/cases/7`)
  await expect(page.getByRole('heading', { name: 'CASE-7' })).toBeVisible()
  await expect(page.getByRole('heading', { name: 'Main workflow diagram' })).toBeVisible()
  await expect(page.getByRole('link', { name: 'View workflow for this case' })).toHaveCount(0)
  await expect(page.getByText(/Contract approval v1 · completed/)).toBeVisible()
  await expect(page.getByRole('heading', { name: 'Approval progress' })).toBeVisible()
  await expect(page.getByText('Required approvals').locator('..')).toContainText('1')
  await page.getByRole('button', { name: 'Open Child review v2', exact: true }).click()
  await expect(page.getByRole('heading', { name: 'Reusable workflow diagram' })).toBeVisible()
  await expect(page.getByRole('link', { name: 'View workflow for this case' })).toHaveCount(0)
  await expect(page.getByText(/Compliance review v2 · completed/)).toBeVisible()
  expect(catalogQueries).toEqual([''])
  expect(scopedReads).toEqual([
    `/workflow/process-instances/root-run/workflow-versions/${childId}/2`,
    `/workflow/process-instances/root-run/workflow-versions/${nestedId}/3`,
  ])
  expect(authoringReads).toEqual([])
  expect(errors).toEqual([])
})
