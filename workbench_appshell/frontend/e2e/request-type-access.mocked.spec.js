import { fileURLToPath } from 'node:url'
import { expect, test } from '@playwright/test'

const origin = process.env.WORKBENCH_E2E_URL ?? 'http://127.0.0.1:5194'
const path = '/admin/access'
const manifestUrl = '/ui/admin/manifest.json'
const adminArtifact = file => fileURLToPath(new URL(`../../mfe-admin/dist/${file}`, import.meta.url))
const role = { id: 'role-fixture', code: 'order-reviewer', display_name: 'Order reviewer', is_active: true }
const pifOrder = { code: 'PIF_ORDER', name: 'PIF Order' }
const accountClosure = { code: 'ACCOUNT_CLOSURE', name: 'Account Closure' }
const auditNote = 'Enable order processing for this role'
const grantsPath = '/api/rbac/request-type-access'

class RoleRequestTypes {
  constructor(page) {
    this.page = page
    this.action = page.getByRole('row').filter({ hasText: role.display_name }).getByRole('button', { name: 'Request types' })
    this.dialog = page.getByRole('dialog', { name: `Request types for ${role.display_name}` })
    this.note = this.dialog.getByRole('textbox', { name: 'Audit Note' })
    this.save = this.dialog.locator('button[type="submit"]')
  }

  groupFor(type) {
    return this.dialog.getByRole('group', { name: `Permission for ${type.name} (${type.code})` })
  }

  radio(type, levelLabel) {
    return this.groupFor(type).getByRole('radio', { name: levelLabel, exact: true })
  }

  async chooseLevel(type, levelLabel) {
    await this.groupFor(type).locator('label.rta-seg-opt .rta-seg-text').getByText(levelLabel, { exact: true }).click()
  }

  async open() {
    await this.action.click()
    await expect(this.dialog).toBeVisible()
    await expect(this.radio(pifOrder, 'Read')).toBeEnabled()
  }

  async checkDialogFits() {
    const viewport = this.page.viewportSize()
    const bounds = await this.dialog.boundingBox()
    expect(bounds.x).toBeGreaterThanOrEqual(0)
    expect(bounds.y).toBeGreaterThanOrEqual(0)
    expect(bounds.x + bounds.width).toBeLessThanOrEqual(viewport.width)
    expect(bounds.y + bounds.height).toBeLessThanOrEqual(viewport.height)
    if (viewport.width <= 640) {
      expect(Math.round(bounds.width)).toBe(viewport.width)
      expect(Math.round(bounds.height)).toBe(viewport.height)
    } else {
      expect(bounds.width).toBeLessThan(viewport.width)
      if (viewport.width >= 1024) {
        expect(Math.abs(bounds.width - viewport.width * 0.9)).toBeLessThanOrEqual(2)
        expect(Math.abs(bounds.height - viewport.height * 0.9)).toBeLessThanOrEqual(2)
      }
    }
    const overflow = await this.dialog.evaluate(dialog => ({
      dlgScrollX: dialog.scrollWidth - dialog.clientWidth,
      docScrollX: document.documentElement.scrollWidth - window.innerWidth,
      docScrollY: document.documentElement.scrollHeight - window.innerHeight,
      toolbarScrollX: dialog.querySelector('.rta-toolbar').scrollWidth - dialog.querySelector('.rta-toolbar').clientWidth,
      subbarScrollX: dialog.querySelector('.rta-subbar').scrollWidth - dialog.querySelector('.rta-subbar').clientWidth,
    }))
    expect(overflow.dlgScrollX).toBeLessThanOrEqual(0)
    expect(overflow.docScrollX).toBeLessThanOrEqual(0)
    expect(overflow.docScrollY).toBeLessThanOrEqual(0)
    expect(overflow.toolbarScrollX).toBeLessThanOrEqual(0)
    expect(overflow.subbarScrollX).toBeLessThanOrEqual(0)
  }
}

async function setupMockRoutes(page, errors, onPatch) {
  let current = { grants: { [pifOrder.code]: 'READ' }, version: 'original' }
  page.on('pageerror', error => errors.push(error.message))
  page.on('console', message => { if (message.type() === 'error') errors.push(message.text()) })
  page.on('response', response => { if (response.status() >= 400) errors.push(`${response.status()} ${response.url()}`) })
  page.on('requestfailed', request => {
    if (request.failure()?.errorText !== 'net::ERR_ABORTED') errors.push(`${request.failure()?.errorText} ${request.url()}`)
  })
  await page.route(`${origin}/ui/admin/*`, async route => {
    const file = new URL(route.request().url()).pathname.split('/').at(-1)
    await route.fulfill({ path: adminArtifact(file) })
  })
  await page.route(`${origin}/api/**`, async route => {
    const request = route.request()
    const { pathname } = new URL(request.url())
    if (request.method() === 'PATCH' && pathname === `${grantsPath}/${role.code}`) {
      const patch = request.postDataJSON()
      onPatch(patch)
      current = { grants: patch.grants, version: 'updated' }
      return route.fulfill({ json: { saved: true } })
    }
    if (request.method() === 'GET' && pathname === '/api/notifications/stream') {
      return route.fulfill({ contentType: 'text/event-stream', body: ': connected\n\n' })
    }
    const responses = {
      '/api/auth/config': { mode: 'backend' },
      '/api/auth/session': { idleTimeoutMs: 300000 },
      '/api/me': { provider: 'entra', oid: 'admin-fixture', name: 'Test administrator', roles: ['superadmin'] },
      '/api/modules': { modules: [{ key: 'access', path, label: 'Access Rights', group: 'Administration', abbr: 'AR', type: 'federated', manifestUrl }] },
      '/api/notifications/summary': { unreadCount: 0, items: [] },
      '/api/rbac/dashboard': { metrics: {}, roleDistribution: [], recentChanges: [], sync: { is_fresh: true }, capabilities: { managePrivileged: true } },
      '/api/rbac/roles': { items: [role], total: 1 },
      [grantsPath]: { roles: [{ ...role, ...current }], canManage: true },
      '/api/services/workflow-platform-cases/api/v1/request-types': [pifOrder, accountClosure],
    }
    if (request.method() === 'GET' && Object.hasOwn(responses, pathname)) return route.fulfill({ json: responses[pathname] })
    errors.push(`Unexpected API request ${request.method()} ${pathname}`)
    return route.fulfill({ status: 500, json: { message: 'Missing mock' } })
  })
}

for (const viewport of [
  { width: 390, height: 844 },
  { width: 1366, height: 768 },
  { width: 1440, height: 900 },
]) {
  test(`Access Rights saves a role's request type access at ${viewport.width}x${viewport.height}`, async ({ page }) => {
    const errors = []
    const patches = []

    await page.setViewportSize(viewport)
    await setupMockRoutes(page, errors, patch => patches.push(patch))

    const editor = new RoleRequestTypes(page)
    await page.goto(origin + path)
    await expect(page.getByRole('heading', { name: 'Access Rights' })).toBeVisible()
    await page.getByRole('tab', { name: 'Roles', exact: true }).click()
    await editor.open()
    await editor.checkDialogFits()

    await expect(editor.save).toBeDisabled()
    // Primary buttons keep their own text colour and size; the dialog's form-control reset must not override them
    await expect(editor.save).toHaveCSS('color', 'rgb(255, 255, 255)')
    await expect(editor.save).toHaveCSS('font-weight', '600')
    await expect(editor.save).toHaveCSS('font-size', '12px')
    await editor.dialog.getByRole('checkbox', { name: `Select ${pifOrder.name} (${pifOrder.code})` }).check()
    const bulkWrite = editor.dialog.locator('.rta-bulk-btn--write')
    await expect(bulkWrite).toHaveCSS('color', 'rgb(255, 255, 255)')
    await expect(bulkWrite).toHaveCSS('font-size', '11px')
    await editor.dialog.getByRole('checkbox', { name: `Select ${pifOrder.name} (${pifOrder.code})` }).uncheck()
    await expect(editor.radio(pifOrder, 'Read')).toBeChecked()
    await expect(editor.radio(accountClosure, 'None')).toBeChecked()

    // Row move: None -> Read moves Account Closure to Granted, then revert moves back and disables Save
    await editor.chooseLevel(accountClosure, 'Read')
    await expect(editor.dialog.locator('#rta-group-list-granted .rta-row[data-code="ACCOUNT_CLOSURE"]')).toBeVisible()
    await expect(editor.dialog.getByRole('button', { name: 'Granted (2)' })).toBeVisible()
    await expect(editor.save).toBeEnabled()
    await editor.dialog.getByRole('button', { name: `Revert ${accountClosure.name} to None` }).click()
    await expect(editor.dialog.locator('#rta-group-list-not-granted .rta-row[data-code="ACCOUNT_CLOSURE"]')).toBeVisible()
    await expect(editor.save).toBeDisabled()

    // Read -> Read & Write stays in Granted and requires Audit Note
    await editor.chooseLevel(pifOrder, 'Read & Write')
    await expect(editor.dialog.locator('#rta-group-list-granted .rta-row[data-code="PIF_ORDER"]')).toBeVisible()
    await expect(editor.save).toBeEnabled()
    await editor.save.click()
    await expect(editor.dialog).toBeVisible()
    expect(patches).toEqual([])
    await expect(editor.note).toBeFocused()
    await editor.note.fill(`  ${auditNote}  `)
    await editor.save.click()

    await expect(editor.dialog).toBeHidden()
    await expect(page.getByRole('status').filter({ hasText: `Request type access updated for ${role.display_name}.` })).toBeVisible()
    expect(patches).toEqual([{ grants: { [pifOrder.code]: 'WRITE' }, version: 'original', auditNote }])

    if (viewport.width >= 1024) {
      const sidebar = page.locator('.wb-sidebar')
      await expect(sidebar).toHaveCSS('width', '240px')
      await sidebar.getByTitle('Collapse navigation').click()
      await expect(sidebar).toHaveCSS('width', '60px')
    }
    await editor.open()
    await editor.checkDialogFits()
    await expect(editor.radio(pifOrder, 'Read & Write')).toBeChecked()
    await editor.dialog.getByRole('button', { name: 'Cancel', exact: true }).click()
    await expect(editor.dialog).toBeHidden()
    expect(errors).toEqual([])
  })
}

for (const viewport of [
  { width: 640, height: 768 },
  { width: 641, height: 768 },
]) {
  test(`Request Type Access dialog fits cleanly across the ${viewport.width}px breakpoint`, async ({ page }) => {
    const errors = []
    await page.setViewportSize(viewport)
    await setupMockRoutes(page, errors, () => {})

    const editor = new RoleRequestTypes(page)
    await page.goto(origin + path)
    await expect(page.getByRole('heading', { name: 'Access Rights' })).toBeVisible()
    await page.getByRole('tab', { name: 'Roles', exact: true }).click()
    await editor.open()
    await editor.checkDialogFits()
    await editor.dialog.getByRole('button', { name: 'Cancel', exact: true }).click()
    await expect(editor.dialog).toBeHidden()
    expect(errors).toEqual([])
  })
}
