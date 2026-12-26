import { fileURLToPath } from 'node:url'
import { expect, test } from '@playwright/test'

const origin = process.env.WORKBENCH_E2E_URL ?? 'http://127.0.0.1:5194'
const path = '/workflow/cases'
const manifest = '/ui/cases/manifest.json'
const caseApi = '/api/services/workflow-platform-cases/api/v1/cases'

for (const width of [390, 1440]) {
  test(`Create case shows allowed fields and reports rejected data at ${width}px`, async ({ page }) => {
    await page.setViewportSize({ width, height: 900 })
    const errors = []
    const submitted = []
    page.on('pageerror', error => errors.push(error.message))
    page.on('console', message => {
      if (message.type() === 'error' && !(message.text().includes('status of 400')
          && message.location().url === origin + caseApi)) errors.push(message.text())
    })
    page.on('response', result => {
      if (result.status() >= 400 && !(result.status() === 400 && result.url() === origin + caseApi))
        errors.push(`${result.status()} ${result.url()}`)
    })
    page.on('requestfailed', request => {
      if (request.failure()?.errorText !== 'net::ERR_ABORTED') errors.push(request.url())
    })
    await page.route(`${origin}/ui/cases/*`, route => {
      const file = new URL(route.request().url()).pathname.split('/').at(-1)
      return route.fulfill({ path: fileURLToPath(new URL(`../../mfe-cases/dist/${file}`, import.meta.url)) })
    })
    await page.route(`${origin}/api/**`, route => {
      const { pathname } = new URL(route.request().url())
      if (pathname === '/api/notifications/stream' || pathname === caseApi + '/changes')
        return route.fulfill({ contentType: 'text/event-stream', body: ': connected\n\n' })
      if (pathname === caseApi && route.request().method() === 'POST') {
        const data = route.request().postDataJSON()
        submitted.push(data)
        return 'other' in data.payload
          ? route.fulfill({ status: 400, json: { code: 'UNDEFINED_CASE_FIELD', message: 'Undefined case fields: other' } })
          : route.fulfill({ status: 201, json: { id: 42 } })
      }
      const responses = {
        '/api/auth/config': { mode: 'backend' },
        '/api/auth/session': { idleTimeoutMs: 300000 },
        '/api/me': { provider: 'entra', oid: 'case-fixture', name: 'Case viewer fixture', roles: ['operations'] },
        '/api/business-date': { businessDate: '2026-12-22' },
        '/api/modules': { modules: [{ key: 'cases', path, label: 'Cases', group: 'Workflow', abbr: 'CA', type: 'federated', manifestUrl: manifest }] },
        '/api/notifications/summary': { unreadCount: 0, items: [] },
        '/api/services/workflow-platform/api/v1/workflow-definitions': [],
        [caseApi + '/page']: { items: [], page: 0, size: 25, totalPages: 0, totalElements: 0 },
        [caseApi.replace('/cases', '/request-types')]: [
          { id: 1, code: 'CONTRACT', name: 'Contract', active: true, payloadFields: ['amount', 'reference'] },
          { id: 2, code: 'EMPTY', name: 'Empty', active: true, payloadFields: [] },
        ],
      }
      if (Object.hasOwn(responses, pathname)) return route.fulfill({ json: responses[pathname] })
      return route.fulfill({ status: 500, json: { message: 'Unexpected fixture request' } })
    })
    await page.goto(`${origin}${path}/new`)
    await expect(page.getByRole('heading', { name: 'Create case' })).toBeVisible()
    await expect(page.getByText('Allowed case data fields: amount, reference')).toBeVisible()
    const type = page.getByRole('combobox', { name: /Request type/ })
    await type.selectOption('EMPTY')
    await expect(page.getByText('No case data fields are defined for this request type')).toBeVisible()
    await type.selectOption('CONTRACT')
    const payload = page.getByRole('textbox', { name: 'Case data (JSON)' })
    const submit = page.getByRole('button', { name: 'Create and start workflow' })
    await payload.fill('{"other":1}')
    await submit.click()
    await expect(page.getByRole('alert')).toContainText('Use only the case data fields defined for this request type')
    const checkWidth = async () => {
      expect(await page.locator('main.page').evaluate(el => el.scrollWidth - el.clientWidth)).toBeLessThanOrEqual(0)
      expect(await page.evaluate(() => document.documentElement.scrollWidth - window.innerWidth)).toBeLessThanOrEqual(0)
    }
    await checkWidth()
    const toggle = page.getByTitle('Collapse navigation')
    if (await toggle.isVisible()) {
      await toggle.click()
      await expect.poll(() => page.locator('.wb-sidebar').evaluate(el => Math.round(el.getBoundingClientRect().width))).toBe(60)
      await checkWidth()
    }
    await payload.fill('{"amount":500}')
    await submit.click()
    await expect(page).toHaveURL(origin + path)
    expect(submitted).toEqual([
      { requestTypeCode: 'CONTRACT', payload: { other: 1 } },
      { requestTypeCode: 'CONTRACT', payload: { amount: 500 } },
    ])
    expect(errors).toEqual([])
  })
}

test('Cases refreshes from page one when the snapshot no longer matches access', async ({ page }) => {
  const errors = []
  const reads = []
  let accessChanged = false
  page.on('pageerror', error => errors.push(error.message))
  page.on('console', message => {
    if (message.type() === 'error' && !message.text().includes('the server responded with a status of 409'))
      errors.push(message.text())
  })
  page.on('response', response => {
    if (response.status() >= 400 && !(response.status() === 409 && new URL(response.url()).pathname === caseApi + '/page'))
      errors.push(`${response.status()} ${response.url()}`)
  })
  page.on('requestfailed', request => {
    if (request.failure()?.errorText !== 'net::ERR_ABORTED') errors.push(request.url())
  })
  await page.route(`${origin}/ui/cases/*`, async route => {
    const file = new URL(route.request().url()).pathname.split('/').at(-1)
    await route.fulfill({ path: fileURLToPath(new URL(`../../mfe-cases/dist/${file}`, import.meta.url)) })
  })
  await page.route(`${origin}/api/**`, async route => {
    const { pathname, searchParams } = new URL(route.request().url())
    if (pathname === '/api/notifications/stream' || pathname === caseApi + '/changes')
      return route.fulfill({ contentType: 'text/event-stream', body: ': connected\n\n' })
    if (pathname === caseApi + '/page') {
      const number = Number(searchParams.get('page'))
      const snapshot = searchParams.get('snapshot')
      reads.push({ number, snapshot })
      if (number > 0 && snapshot === 'before-access-change') {
        accessChanged = true
        return route.fulfill({ status: 409, json: { code: 'CASE_SNAPSHOT_FILTER_CHANGED', message: 'Snapshot filters changed' } })
      }
      const item = { id: accessChanged ? 2 : 1, caseNumber: accessChanged ? 'CURRENT-CASE' : 'PREVIOUS-CASE',
        requestTypeName: 'Contract', requestTypeCode: 'CONTRACT', status: 'COMPLETED', createdAt: '2026-10-01T00:00:00Z',
        workflow: { workflowDefinitionKey: 'contract', status: 'COMPLETED' } }
      return route.fulfill({ json: { items: [item], page: number, size: 25, totalPages: accessChanged ? 1 : 3,
        totalElements: accessChanged ? 1 : 60, snapshotToken: accessChanged ? 'after-access-change' : 'before-access-change' } })
    }
    const responses = {
      '/api/auth/config': { mode: 'backend' },
      '/api/auth/session': { idleTimeoutMs: 300000 },
      '/api/me': { provider: 'entra', oid: 'case-fixture', name: 'Case viewer fixture', roles: ['operations'] },
      '/api/modules': { modules: [{ key: 'cases', path, label: 'Cases', group: 'Workflow', abbr: 'CA', type: 'federated', manifestUrl: manifest }] },
      '/api/notifications/summary': { unreadCount: 0, items: [] },
      '/api/services/workflow-platform/api/v1/workflow-definitions': [{ key: 'contract', name: 'Contract workflow' }],
    }
    if (Object.hasOwn(responses, pathname)) return route.fulfill({ json: responses[pathname] })
    return route.fulfill({ status: 500, json: { message: 'Unexpected fixture request' } })
  })

  await page.goto(origin + path)
  await expect(page.getByRole('link', { name: 'PREVIOUS-CASE' })).toBeVisible()
  await page.getByRole('button', { name: 'Next Page' }).click()
  await expect(page.getByRole('alert')).toContainText('Select Refresh to load current results.')
  expect(reads.at(-1)).toEqual({ number: 1, snapshot: 'before-access-change' })
  await page.getByRole('button', { name: 'Refresh', exact: true }).click()
  await expect(page.getByRole('link', { name: 'CURRENT-CASE' })).toBeVisible()
  await expect(page.getByText('Page 1 of 1')).toBeVisible()
  await expect(page.getByRole('alert')).toHaveCount(0)
  expect(reads.at(-1)).toEqual({ number: 0, snapshot: null })
  expect(errors).toEqual([])
})
