import { createRequire } from 'node:module'
import { delimiter, dirname } from 'node:path'

const require = createRequire(import.meta.url)
const { test, expect } = require(require.resolve('playwright/test', { paths: [process.cwd(), ...process.env.PATH.split(delimiter).map(dirname)] }))

const updatedAt = '2026-11-25T01:00:00Z'
const owner = 'entra-11111111-1111-1111-1111-111111111111-22222222-2222-2222-2222-222222222222'
const draft = { id: 'draft-1', owner, state: 'SUBMITTED', updatedAt, revision: 2, baseVersion: 1, staleBase: false }
const bpmnXml = `<bpmn:definitions xmlns:bpmn="http://www.omg.org/spec/BPMN/20100524/MODEL" targetNamespace="urn:fixture">
  <bpmn:process id="contract" isExecutable="true"><bpmn:startEvent id="start" /></bpmn:process>
</bpmn:definitions>`
const dmnXml = `<definitions xmlns="https://www.omg.org/spec/DMN/20191111/MODEL/" id="definitions" namespace="urn:fixture">
  <decision id="contract" name="Contract">
    <decisionTable id="table" hitPolicy="UNIQUE">
      <input id="input"><inputExpression id="expression" typeRef="string"><text>request</text></inputExpression></input>
      <output id="output" name="result" typeRef="string" />
      <rule id="rule"><inputEntry id="condition"><text>-</text></inputEntry><outputEntry id="result"><text>"approved"</text></outputEntry></rule>
    </decisionTable>
  </decision>
</definitions>`
const scenarios = [
  { route: 'workflows', title: 'Workflows', kind: 'WORKFLOW', entity: 'Contract workflow', definition: 'workflow-definitions' },
  { route: 'decisions', title: 'Decisions', kind: 'DECISION', entity: 'Contract decision', definition: 'decision-definitions' },
  { route: 'case-configuration', title: 'Case configuration', domain: 'CASE_CONFIGURATION', entity: 'CONTRACT' },
  { route: 'email-templates', title: 'Email template configuration', domain: 'EMAIL_TEMPLATE', entity: 'workflow.notice' },
]

for (const scenario of scenarios) {
  test(`${scenario.title} opens its awaiting publication list and reviews its submission`, async ({ page }) => {
    const errors = []
    page.on('pageerror', error => errors.push(error.message))
    page.on('console', message => {
      if (message.type() !== 'error') return
      const text = message.text()
      if (scenario.domain === 'EMAIL_TEMPLATE' &&
        text === "Blocked script execution in 'about:srcdoc' because the document's frame is sandboxed and the 'allow-scripts' permission is not set.") return
      errors.push(text)
    })
    page.on('requestfailed', request => {
      if (request.failure()?.errorText !== 'net::ERR_ABORTED') errors.push(`${request.url()} ${request.failure()?.errorText}`)
    })
    page.on('response', response => { if (response.status() >= 400) errors.push(`${response.status()} ${response.url()}`) })
    const item = { ...draft, resourceKey: scenario.entity, latestPublishedVersion: 1 }
    const definition = { id: 'definition-1', name: scenario.entity, key: 'contract', workflowType: 'MAIN',
      status: 'PUBLISHED', latestPublishedVersion: 1 }
    const requestType = { id: 1, code: scenario.entity, name: scenario.entity, workflowDefinitionKey: 'contract',
      numberingSchemes: [{ id: 1, version: 1, prefix: 'CON', effectiveFrom: '2020-01-01' }] }
    const snapshot = { draft: item, latestPublishedVersion: 1, staleBase: false, contentSha256: 'saved-sha',
      canPublish: true, contributors: [owner],
      content: scenario.domain === 'EMAIL_TEMPLATE'
        ? { key: scenario.entity, subject: 'Contract email', textBody: 'Contract notice', htmlBody: null }
        : { code: scenario.entity, name: 'Contract request', workflowDefinitionKey: 'contract', numberingScheme: null },
    }
    await page.route('**/services/**', async route => {
      const request = route.request()
      const url = new URL(request.url())
      const path = url.pathname.split('/api/v1')[1]
      if (path === '/changes') return route.fulfill({ contentType: 'text/event-stream', body: ': connected\n\n' })
      if (path === `/${scenario.definition}`) return route.fulfill({ json: [definition] })
      if (path === `/${scenario.definition}/definition-1`) return route.fulfill({ json: { definition } })
      if (path === `/${scenario.definition}/definition-1/versions/1`) return route.fulfill({ json: {
        id: 'version-1', version: 1, status: 'PUBLISHED', bpmnXml, dmnXml,
      } })
      if (path === '/request-types') return route.fulfill({ json: [requestType] })
      if (path === '/request-types/1') return route.fulfill({ json: requestType })
      if (path === '/request-types/1/audit') return route.fulfill({ json: { items: [], page: 0, last: true } })
      if (path === '/templates') return route.fulfill({ json: [{
        key: scenario.entity, latestVersion: 1, updatedAt, hasDraft: false,
      }] })
      if (path === `/templates/${scenario.entity}/versions`) return route.fulfill({ json: [{
        ...snapshot.content, version: 1, channel: 'EMAIL', createdAt: updatedAt, createdBy: owner,
      }] })
      if (['/workflow-catalog/main', '/workflow-definitions/reusable-versions',
        '/decision-definitions/published-versions', '/business-calendars', '/notification-templates', '/notification-templates/versions'].includes(path)) {
        return route.fulfill({ json: [] })
      }
      if (path === '/authoring/access') return route.fulfill({ json: { kind: scenario.kind, id: 'publisher', publisher: true, editor: false } })
      if (path.endsWith('/access') && scenario.domain) return route.fulfill({ json: { domain: scenario.domain, actor: 'publisher', publisher: true, editor: false } })
      if (path.endsWith('/awaiting-publication')) return route.fulfill({ json: { items: [{
        definitionId: 'definition-1', definitionName: scenario.entity, type: scenario.kind === 'WORKFLOW' ? 'MAIN' : 'DECISION',
        count: 1, latestSubmittedAt: updatedAt,
      }] } })
      if (path.endsWith('/candidates') || path.endsWith('/definition-1/drafts')) return route.fulfill({ json: {
        items: [item], page: 0, size: 25, totalElements: 1, totalPages: 1,
      } })
      if (path.endsWith(`/directory/users/${owner}`)) return route.fulfill({ json: { id: owner, name: 'Contract Author' } })
      if (path.endsWith('/drafts/draft-1')) return route.fulfill({ json: snapshot })
      errors.push(`Unexpected request ${request.method()} ${path}`)
      return route.fulfill({ status: 500, json: {} })
    })

    await page.goto(`/workflow/${scenario.route}`)
    await expect(page.getByRole('heading', { name: scenario.title, exact: true })).toBeVisible()
    const awaiting = page.getByRole(scenario.domain === 'EMAIL_TEMPLATE' ? 'button' : 'link', { name: 'Awaiting Publication (1)', exact: true })
    await expect(awaiting).toHaveClass(/(?:^|\s)primary-button(?:\s|$)/)
    const catalogueRow = page.getByRole('row').filter({ hasText: scenario.entity })
    const status = catalogueRow.locator('[data-label="Status"]')
    await expect(status).toHaveText('Awaiting publication')
    await expect(status.locator('.badge.draft')).toHaveCount(0)
    await expect(catalogueRow.getByRole('link', { name: 'Review drafts' })).toHaveCount(0)
    if (scenario.kind) {
      const open = catalogueRow.getByRole('link', { name: 'Open' })
      await expect(open).toHaveAttribute('href', `/workflow/${scenario.route}/definition-1/versions/1?from=${scenario.route}`)
      await open.click()
      await expect(page.getByText(`Historical ${scenario.kind.toLowerCase()} version 1`)).toBeVisible()
      await expect(page.getByRole('link', { name: 'Review drafts' })).toHaveCount(0)
      await expect(page.getByRole('alert')).toHaveCount(0)
      await page.getByRole('link', { name: `← ${scenario.title}` }).click()
    } else if (scenario.domain === 'CASE_CONFIGURATION') {
      await catalogueRow.getByRole('link', { name: 'Open' }).click()
      await expect(page.getByRole('table', { name: 'Prefix version history' })).toBeVisible()
      await expect(page.getByRole('link', { name: 'Review drafts' })).toHaveCount(0)
      await page.getByRole('link', { name: '← Case configuration' }).click()
    } else {
      await catalogueRow.getByRole('button', { name: 'Open' }).click()
      await expect(page.getByRole('heading', { name: 'Version 1 configuration' })).toBeVisible()
      await expect(page.getByRole('button', { name: 'Review drafts' })).toHaveCount(0)
      await page.getByRole('button', { name: '← Email template configuration' }).click()
    }
    await awaiting.click()
    await expect(page.getByRole('heading', { name: 'Awaiting publication' })).toBeVisible()
    const row = page.getByRole('row').filter({ hasText: scenario.entity })
    await expect(row).toBeVisible()
    await expect(row.getByRole('button', { name: /^Publish/ })).toHaveCount(0)
    const review = row.getByRole(scenario.domain ? 'button' : 'link', { name: `Review ${scenario.entity}`, exact: true })
    await expect(review).toBeVisible()
    if (scenario.domain) {
      await expect(row.getByText('Contract Author')).toBeVisible()
      await review.click()
      await expect(page.getByRole('heading', { name: `${scenario.entity} · R2` })).toBeVisible()
      if (scenario.domain === 'EMAIL_TEMPLATE') {
        await expect(page.getByTitle('Rendered email preview')).toHaveAttribute('sandbox', '')
      }
      await page.getByRole('button', { name: 'Back to awaiting publication' }).click()
      await expect(page.getByRole('heading', { name: 'Awaiting publication' })).toBeVisible()
    } else {
      await review.click()
      await expect(page).toHaveURL(new RegExp(`/workflow/${scenario.route}/definition-1/edit\\?tab=publish$`))
      await expect(page.getByRole('heading', { name: 'Drafts for publication' })).toBeVisible()
      await expect(page.getByRole('link', { name: '← Awaiting publication' })).toBeVisible()
      await expect(page.getByRole('row').filter({ hasText: 'Contract Author' })
        .getByRole('button', { name: 'Review draft' })).toBeVisible()
    }
    expect(errors).toEqual([])
  })
}
