import { expect, test } from '@playwright/test'

const origin = process.env.WORKBENCH_E2E_URL ?? 'http://127.0.0.1:5194'
const profile = {
  provider: 'entra', oid: 'publisher-fixture', name: 'Test Publisher',
  roles: ['workflow-publisher', 'decision-publisher', 'workflow-editor', 'decision-editor'],
}
const modules = ['workflows', 'decisions'].map(key => ({
  key, path: `/workflow/${key}`, label: key === 'workflows' ? 'Workflows' : 'Decisions',
  group: 'Workflow', abbr: key === 'workflows' ? 'WF' : 'DMN', type: 'local', appId: 'workflow-platform',
}))
const older = '2026-11-24T01:00:00Z'
const latest = '2026-11-24T04:00:00Z'

for (const width of [390, 1440]) {
  test(`Case configuration displays and saves case data fields at ${width}px`, async ({ page }) => {
    const path = '/workflow/case-configuration'
    const caseApi = '/api/services/workflow-platform-cases/api/v1'
    const authoring = caseApi + '/configuration-authoring'
    const errors = []
    const scheme = { id: 1, prefix: 'CON', version: 1, effectiveFrom: '2026-01-01', effectiveTo: null }
    const item = { id: 7, code: 'CONTRACT', name: 'Contract', active: true,
      workflowDefinitionKey: 'contract', numberingSchemes: [scheme], payloadFields: ['amount'] }
    const draft = { id: 'case-draft', resourceKey: item.code, owner: profile.oid, state: 'DRAFT',
      revision: 1, baseVersion: 1, latestPublishedVersion: 1, staleBase: false, updatedAt: latest }
    const content = { code: item.code, name: item.name, workflowDefinitionKey: 'contract',
      numberingScheme: { prefix: scheme.prefix, effectiveFrom: scheme.effectiveFrom, effectiveTo: null },
      payloadFields: item.payloadFields }
    const snapshot = { draft, content, latestPublishedVersion: 1, staleBase: false, canPublish: false,
      contributors: [profile.oid], contentSha256: 'case-revision-hash' }
    await page.setViewportSize({ width, height: 900 })
    page.on('pageerror', error => errors.push(error.message))
    page.on('console', message => { if (message.type() === 'error') errors.push(message.text()) })
    page.on('response', result => { if (result.status() >= 400) errors.push(`${result.status()} ${result.url()}`) })
    page.on('requestfailed', request => {
      if (request.failure()?.errorText !== 'net::ERR_ABORTED') errors.push(request.url())
    })
    await page.route(`${origin}/api/**`, route => {
      const { pathname } = new URL(route.request().url())
      const method = route.request().method()
      if (pathname === '/api/notifications/stream')
        return route.fulfill({ contentType: 'text/event-stream', body: ': connected\n\n' })
      if (pathname === authoring + '/drafts/case-draft' && method === 'PUT') {
        const body = route.request().postDataJSON()
        expect(body.content.payloadFields).toEqual(['amount', 'reference'])
        return route.fulfill({ json: { ...snapshot, content: body.content, draft: { ...draft, revision: 2 } } })
      }
      const responses = {
        '/api/auth/config': { mode: 'backend' },
        '/api/auth/session': { idleTimeoutMs: 300000 },
        '/api/me': profile,
        '/api/business-date': { businessDate: '2026-12-22' },
        '/api/modules': { modules: [{ key: 'case-configuration', path, label: 'Case configuration',
          group: 'Workflow', abbr: 'CA', type: 'local', appId: 'workflow-platform' }] },
        '/api/notifications/summary': { unreadCount: 0, items: [] },
        [caseApi + '/request-types/7']: item,
        [caseApi + '/request-types/7/audit']: { items: [], last: true, page: 0 },
        [caseApi + '/workflow-catalog/main']: [{ workflowDefinitionId: 'contract', workflowKey: 'contract',
          workflowName: 'Contract approval', version: 1 }],
        [authoring + '/access']: { domain: 'CASE_CONFIGURATION', actor: profile.oid, editor: true, publisher: true },
        [authoring + '/mine']: { items: [draft], page: 0, size: 25, totalElements: 1, totalPages: 1 },
        [authoring + '/candidates']: { items: [], page: 0, size: 25, totalElements: 0, totalPages: 0 },
        [authoring + '/drafts']: snapshot,
        [authoring + '/drafts/case-draft']: { ...snapshot, draft: { ...draft, state: 'SUBMITTED', owner: 'case-editor' },
          content: { ...content, payloadFields: null } },
      }
      if (Object.hasOwn(responses, pathname)) return route.fulfill({ json: responses[pathname] })
      errors.push(`Unexpected API request ${method} ${pathname}`)
      return route.fulfill({ status: 500, json: { message: 'Missing mock' } })
    })
    const checkWidth = async () => {
      const surface = page.locator('.workflow-local-surface')
      expect(await surface.evaluate(el => el.scrollWidth - el.clientWidth)).toBeLessThanOrEqual(0)
      expect(await page.evaluate(() => document.documentElement.scrollWidth - window.innerWidth)).toBeLessThanOrEqual(0)
    }
    await page.goto(`${origin}${path}/7`)
    await expect(page.getByText('amount', { exact: true })).toBeVisible()
    await checkWidth()
    const toggle = page.getByTitle('Collapse navigation')
    const sidebar = page.locator('.wb-sidebar')
    const resizeSidebar = async sidebarWidth => {
      await toggle.click()
      await expect.poll(() => sidebar.evaluate(el => Math.round(el.getBoundingClientRect().width))).toBe(sidebarWidth)
      await checkWidth()
    }
    if (await toggle.isVisible()) {
      await resizeSidebar(60)
      await resizeSidebar(240)
    }
    await page.getByRole('link', { name: 'Edit' }).click()
    const fields = page.getByRole('textbox', { name: 'Case data fields' })
    await expect(fields).toHaveValue('amount')
    await fields.fill('amount\nreference')
    await page.getByRole('button', { name: 'Save draft' }).click()
    await expect(page.getByRole('heading', { name: 'CONTRACT · R2' })).toBeVisible()
    await checkWidth()
    if (await toggle.isVisible()) await resizeSidebar(60)
    await page.goto(`${origin}${path}/authoring?draft=case-draft`)
    await expect(fields).toHaveAttribute('readonly', '')
    await expect(page.getByText('Unchanged', { exact: true })).toBeVisible()
    await checkWidth()
    if (await toggle.isVisible()) await resizeSidebar(60)
    expect(errors).toEqual([])
  })
}

for (const { key, path, label } of modules) {
  const isWorkflow = key === 'workflows'
  const kind = isWorkflow ? 'WORKFLOW' : 'DECISION'
  const endpoint = `${isWorkflow ? 'workflow' : 'decision'}-definitions`
  const definitions = [
    { id: 'ordinary', name: 'Ordinary draft', status: 'DRAFT', workflowType: 'MAIN', latestDraftVersion: 1 },
    { id: 'waiting', name: 'Waiting definition', status: 'PUBLISHED', workflowType: 'MAIN', latestPublishedVersion: 2 },
    { id: 'latest', name: 'Newest submission', status: 'PUBLISHED', workflowType: 'REUSABLE', latestPublishedVersion: 1 },
  ].map(row => ({ ...row, key: row.id }))
  const items = [
    { definitionId: 'waiting', definitionName: 'Waiting definition', type: isWorkflow ? 'MAIN' : kind, count: 2, latestSubmittedAt: older },
    { definitionId: 'latest', definitionName: 'Newest submission', type: isWorkflow ? 'REUSABLE' : kind, count: 1, latestSubmittedAt: latest },
  ]

  for (const width of [390, 1440]) {
    test(`${label} publication catalogue and review at ${width}px`, async ({ page }) => {
      const errors = []
      let releasePublication
      const initialPublication = new Promise(resolve => { releasePublication = resolve })
      page.on('pageerror', error => errors.push(error.message))
      page.on('console', message => { if (message.type() === 'error') errors.push(message.text()) })
      page.on('response', response => { if (response.status() >= 400) errors.push(`${response.status()} ${response.url()}`) })
      page.on('requestfailed', request => {
        if (request.failure()?.errorText !== 'net::ERR_ABORTED') errors.push(`${request.failure()?.errorText} ${request.url()}`)
      })
      await page.setViewportSize({ width, height: 900 })
      await page.route(url => url.origin === origin && url.pathname.startsWith('/api/'), async route => {
        const url = new URL(route.request().url())
        const requestPath = url.pathname.replace(/^\/api\/services\/workflow-platform(?:-cases)?\/api\/v1/, '')
        const shortlistType = url.searchParams.get('type')
        const emptyPage = { items: [], totalElements: 0, size: 100 }
        const responses = {
          '/api/auth/config': { mode: 'backend' },
          '/api/auth/session': { idleTimeoutMs: 300000 },
          '/api/me': profile,
          '/api/modules': { modules },
          '/api/notifications/summary': { unreadCount: 0, items: [] },
          [`/authoring/${kind}/awaiting-publication`]: { items },
          [`/authoring/${kind}/owned`]: emptyPage,
          '/authoring/access': { id: profile.oid, kind, editor: true, publisher: true },
          [`/${endpoint}`]: definitions.filter(row => !shortlistType || row.workflowType === shortlistType),
          [`/${endpoint}/latest`]: { definition: definitions[2] },
          [`/authoring/${kind}/latest/mine`]: { draft: null, updates: [], authors: [], reviewRevision: 0 },
          [`/authoring/${kind}/latest/drafts`]: { ...emptyPage, totalElements: 1 },
          '/workflow-definitions/reusable-versions': [],
          '/decision-definitions/published-versions': [],
          '/business-calendars': [],
          '/notification-templates': [],
          '/notification-templates/versions': [],
        }
        if (['/changes', '/api/notifications/stream'].includes(requestPath)) return route.fulfill({ status: 200, contentType: 'text/event-stream', body: ': connected\n\n' })
        if (requestPath === `/authoring/${kind}/awaiting-publication`) await initialPublication
        if (Object.hasOwn(responses, requestPath)) return route.fulfill({ json: responses[requestPath] })
        errors.push(`Unexpected API request ${route.request().method()} ${requestPath}`)
        return route.fulfill({ status: 500, json: { message: 'Missing mock' } })
      })

      const catalogue = page.getByRole('table', { name: label, exact: true })
      const review = page.getByRole('table', { name: 'Drafts waiting for publication' })
      const names = table => table.locator('[data-label="Name"] strong')
      const checkWidth = async () => {
        const surface = page.locator('.workflow-local-surface')
        expect(await surface.evaluate(el => el.scrollWidth - el.clientWidth)).toBeLessThanOrEqual(0)
      }
      const toggleSidebar = page.getByTitle('Collapse navigation')
      const resizeSidebar = async sidebarWidth => {
        await toggleSidebar.click()
        await expect.poll(() => page.locator('.wb-sidebar').evaluate(el => Math.round(el.getBoundingClientRect().width))).toBe(sidebarWidth)
        await checkWidth()
      }

      await page.goto(origin + path)
      await expect(page.getByRole('heading', { name: label })).toBeVisible()
      try {
        await page.getByRole('combobox', { name: 'Status', exact: true }).selectOption('Awaiting publication')
        await page.getByRole('button', { name: 'Search' }).click()
        await expect(page.getByText('Loading submitted drafts…')).toBeVisible()
        await expect(page.getByText(`No ${key} match your search.`)).toBeHidden()
      } finally {
        releasePublication()
      }
      await expect(page.getByText('Awaiting publication (2)')).toBeVisible()
      await page.getByRole('button', { name: 'Clear' }).click()
      await expect(catalogue.locator('[data-label="Status"]').first()).toContainText(isWorkflow ? 'Published' : 'PUBLISHED')
      await expect(names(catalogue)).toHaveText(isWorkflow ? ['Waiting definition', 'Ordinary draft'] : ['Waiting definition', 'Newest submission', 'Ordinary draft'])
      await checkWidth()
      if (await toggleSidebar.isVisible()) await resizeSidebar(60)
      await page.getByRole('combobox', { name: 'Status', exact: true }).selectOption('Awaiting publication')
      await page.getByRole('button', { name: 'Search' }).click()
      await expect(names(catalogue)).toHaveText(isWorkflow ? ['Waiting definition'] : ['Waiting definition', 'Newest submission'])
      if (isWorkflow) {
        await page.getByRole('button', { name: 'REUSABLE', exact: true }).click()
        await expect(names(catalogue)).toHaveText(['Newest submission'])
        await expect(catalogue.getByText('Awaiting publication (1)')).toBeVisible()
        await page.getByRole('button', { name: 'MAIN', exact: true }).click()
        await expect(names(catalogue)).toHaveText(['Waiting definition'])
      }

      await page.getByRole('link', { name: 'Review drafts (3)' }).click()
      await expect(page).toHaveURL(`${origin}${path}/review`)
      await expect(names(review)).toHaveText(['Newest submission', 'Waiting definition'])
      await expect(review.locator('time').first()).toHaveAttribute('datetime', latest)
      await expect(review.locator('[data-label="Submitted drafts"]').first()).toHaveText('1')
      await expect(review.getByText(isWorkflow ? 'REUSABLE' : 'DECISION', { exact: true }).first()).toBeVisible()
      await checkWidth()
      if (await toggleSidebar.isVisible()) await resizeSidebar(240)
      await review.getByRole('link', { name: 'Review drafts for Newest submission' }).click()
      await expect(page).toHaveURL(`${origin}${path}/latest/edit?tab=publish`)
      await expect(page.getByRole('region', { name: 'Drafts for publication' })).toBeVisible()
      await expect(page.getByRole('button', { name: 'Drafts for publication (1)' })).toBeVisible()
      expect(errors).toEqual([])
    })
  }
}
