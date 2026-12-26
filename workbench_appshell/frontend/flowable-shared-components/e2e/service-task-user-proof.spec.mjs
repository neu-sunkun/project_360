import { createRequire } from 'node:module'
import { delimiter, dirname } from 'node:path'

const require = createRequire(import.meta.url)
const { test, expect } = require(require.resolve('playwright/test', { paths: [process.cwd(), ...process.env.PATH.split(delimiter).map(dirname)] }))

const workflowId = 'ab6a6f86-0e07-4810-9696-39eb30b74542'
const workflowBase = '/fixture-api/services/workflow-platform/api/v1'
const casesBase = '/fixture-api/services/workflow-platform-cases/api/v1'
const draftPath = `/authoring/WORKFLOW/${workflowId}/mine`
const refusedSubmission = workflowBase + draftPath + '/submit'
const refusal = 'Review order requires a workflow task role.'
const time = '2026-12-08T00:00:00Z'
const bpmn = `<bpmn:definitions xmlns:bpmn="http://www.omg.org/spec/BPMN/20100524/MODEL" id="Definitions_1" targetNamespace="https://example.test">
  <bpmn:process id="review-order" isExecutable="true">
    <bpmn:startEvent id="start" />
    <bpmn:userTask id="review" name="Review order" />
    <bpmn:endEvent id="end" />
    <bpmn:sequenceFlow id="start-review" sourceRef="start" targetRef="review" />
    <bpmn:sequenceFlow id="review-end" sourceRef="review" targetRef="end" />
  </bpmn:process>
</bpmn:definitions>`
const workflow = { id: workflowId, key: 'review-order', name: 'Order workflow', workflowType: 'MAIN', latestPublishedVersion: 0 }
const assignees = [
  { id: 'local-alice', name: 'Alice Tan', email: 'alice@example.test', enabled: true },
  { id: 'local-bob', name: 'Bob Lim', email: 'bob@example.test', enabled: true },
]
const pageResult = items => ({ items, page: 0, size: 25, totalElements: items.length, totalPages: items.length ? 1 : 0, first: true, last: true })
const sampleCase = (id, caseNumber) => ({
  id, caseNumber, requestTypeCode: 'ORDER', requestTypeName: 'Order', status: 'PENDING_APPROVAL',
  payload: {}, createdBy: 'local-alice', createdAt: time,
  workflow: { workflowDefinitionKey: workflow.key, workflowDefinitionVersion: 1, workflowInstanceId: `process-${id}`, status: 'RUNNING' },
})
const externalCase = sampleCase(51, 'PIF-51')
const internalCase = sampleCase(52, 'INTERNAL-52')
const approvalTask = {
  id: 'task-52', name: 'Review order', taskDefinitionKey: 'review', processInstanceId: 'process-52',
  processDefinitionId: 'definition-1', assignee: 'local-alice', candidateGroups: [], priority: 50,
  createdAt: time, completionAction: 'APPROVAL', canComplete: false, canReassign: false, canApprove: true,
}

class ServiceTaskProofPage {
  constructor(page) {
    this.page = page
    this.errors = []
    this.roleWrites = []
    this.requiredRoleReads = []
    this.draftWrites = []
    this.submissions = []
    this.assigneeWrites = []
    page.on('pageerror', error => this.errors.push(error.message))
    page.on('console', message => {
      if (message.type() !== 'error') return
      const url = new URL(message.location().url || page.url())
      if (url.pathname !== refusedSubmission || !message.text().includes('400')) this.errors.push(message.text())
    })
    page.on('requestfailed', request => {
      if (request.failure()?.errorText !== 'net::ERR_ABORTED') this.errors.push(`${request.url()}: ${request.failure()?.errorText}`)
    })
    page.on('response', response => {
      if (response.status() < 400) return
      const path = new URL(response.url()).pathname
      if (path !== refusedSubmission || response.status() !== 400) this.errors.push(`${response.status()} ${path}`)
    })
  }

  async open(view, admin = false) {
    const roles = [
      { id: 'role-pif', code: 'pif_ops', display_name: 'PIF Ops', is_active: true, workflow_task_role: false },
      { id: 'role-admin', code: 'admin', display_name: 'Administrator', is_active: true, workflow_task_role: false },
    ]
    const draft = { id: 'draft-one', kind: 'WORKFLOW', definitionId: workflowId, owner: 'local-alice', baseVersion: 0,
      content: bpmn, revision: 1, state: 'DRAFT', note: '', publishedVersion: null, createdAt: time, updatedAt: time }
    const snapshot = { draft, reviewRevision: 1, updates: [], staleBase: false, contentSha256: 'a'.repeat(64), authors: ['local-alice'] }
    const externalTask = { ...approvalTask, id: 'task-51', processInstanceId: 'process-51', externalApplication: 'PIF',
      completionAction: 'COMPLETE', canApprove: false, canReassign: admin }
    await this.page.route('**/fixture-api/**', async route => {
      const request = route.request()
      const url = new URL(request.url())
      const path = url.pathname
      const method = request.method()
      const json = (data, status = 200) => route.fulfill({ json: data, status })
      if (request.headers().accept?.includes('text/event-stream')) return route.continue()
      if (path === '/fixture-api/rbac/dashboard' && method === 'GET') return json({ capabilities: { managePrivileged: true }, metrics: {}, roleDistribution: [], sync: {}, recentChanges: [] })
      if (path === '/fixture-api/rbac/roles' && method === 'GET') return json({ items: roles, total: roles.length })
      const role = roles.find(item => path === '/fixture-api/rbac/roles/' + item.id)
      if (role && method === 'PATCH') {
        const body = request.postDataJSON()
        this.roleWrites.push({ id: role.id, body })
        role.workflow_task_role = body.workflowTaskRole
        role.display_name = body.displayName
        return json(role)
      }
      if (path === '/fixture-api/notifications/workflow-watches/' + workflowId) return json({ watching: true })
      if (path === casesBase + '/business-calendars') return json([])
      if (path === casesBase + '/cases/page') return json({ ...pageResult([externalCase, internalCase]), snapshotToken: 'case-page-fixture' })
      if (path === casesBase + '/cases/51' || path === casesBase + '/cases/51/workflow/sync') return json(externalCase)
      if (path.startsWith(workflowBase + '/')) {
        const endpoint = path.slice(workflowBase.length)
        if (endpoint === '/workflow-task-roles' && method === 'GET') {
          this.requiredRoleReads.push(path)
          return json([{ code: 'pif_ops', label: 'PIF Ops' }])
        }
        if (endpoint === '/authoring/access') return json({ id: 'local-alice', editor: true, publisher: false, kind: 'WORKFLOW' })
        if (endpoint === '/authoring/WORKFLOW/owned') return json(pageResult([]))
        if (endpoint === draftPath && method === 'PUT') {
          const body = request.postDataJSON()
          this.draftWrites.push(body)
          draft.content = body.content
          draft.revision += 1
          return json(snapshot)
        }
        if (endpoint === draftPath || endpoint === draftPath + '/open') return json(snapshot)
        if (endpoint === draftPath + '/submit' && method === 'POST') {
          this.submissions.push(request.postDataJSON())
          return json({ code: 'REQUIRED_ROLE_MISSING', message: refusal }, 400)
        }
        if (endpoint === '/workflow-definitions/' + workflowId) return json({ definition: workflow })
        if (endpoint === '/workflow-definitions') return json([workflow])
        if (['/workflow-definitions/reusable-versions', '/decision-definitions/published-versions', '/notification-templates',
          '/notification-templates/versions', '/process-instances/process-51/group-voting'].includes(endpoint)) return json([])
        if (endpoint === '/tasks/case-page') return json([
          { processInstanceId: 'process-51', available: true, tasks: [externalTask] },
          { processInstanceId: 'process-52', available: true, tasks: [approvalTask] },
        ])
        if (endpoint === '/tasks' && url.searchParams.get('processInstanceId') === 'process-51') return json([externalTask])
        if (endpoint === '/process-instances/process-51') return json({ processInstanceId: 'process-51', workflowDefinitionId: workflowId,
          workflowKey: workflow.key, workflowVersion: 1, status: 'WAITING', variables: {} })
        if (endpoint === '/process-instances/process-51/diagram') return json({ processInstanceId: 'process-51', bpmnXml: bpmn,
          completedActivityIds: ['start'], activeActivityIds: ['review'], childProcesses: [] })
        if (endpoint === '/process-instances/process-51/timeline') return json(pageResult([]))
        if (endpoint === '/workflow-definitions/' + workflowId + '/versions/1') return json({ bpmnXml: bpmn })
        if (endpoint === '/directory/users') return json({ ...pageResult(assignees), provider: 'local' })
        const user = assignees.find(item => endpoint === '/directory/users/' + item.id)
        if (user) return json(user)
        if (endpoint === '/tasks/task-51/assignee' && method === 'PUT') {
          const body = request.postDataJSON()
          this.assigneeWrites.push(body)
          externalTask.assignee = body.assignee
          return route.fulfill({ status: 204 })
        }
      }
      this.errors.push(`Unexpected API request: ${method} ${path}`)
      return json({ message: 'Unexpected fixture request' }, 500)
    })
    await this.page.goto('/service-task-user-proof.html?view=' + view + (admin ? '&admin=1' : ''))
  }

  async editRole(name) {
    await this.page.getByRole('tab', { name: 'Roles', exact: true }).click()
    await this.page.getByRole('row').filter({ hasText: name }).getByRole('button', { name: 'Edit role' }).click()
    return this.page.getByRole('dialog', { name: 'Edit role' })
  }

  async saveRole(dialog) {
    await dialog.getByLabel('Audit Note').fill('Browser fixture role update')
    await dialog.getByRole('button', { name: 'Save changes' }).click()
    await expect(dialog).toBeHidden()
  }

  healthy() { expect(this.errors).toEqual([]) }
}

test('Service task user proof: Access Roles persists the flag and excludes admin', async ({ page }) => {
  const ui = new ServiceTaskProofPage(page)
  await ui.open('access')
  await expect(page.getByRole('heading', { name: 'Access Rights' })).toBeVisible()
  let dialog = await ui.editRole('PIF Ops')
  let flag = dialog.getByRole('checkbox', { name: 'Workflow task role' })
  await expect(flag).not.toBeChecked()
  await flag.check()
  await ui.saveRole(dialog)
  await page.reload()
  dialog = await ui.editRole('PIF Ops')
  flag = dialog.getByRole('checkbox', { name: 'Workflow task role' })
  await expect(flag).toBeChecked()
  await flag.uncheck()
  await ui.saveRole(dialog)
  await page.reload()
  dialog = await ui.editRole('PIF Ops')
  await expect(dialog.getByRole('checkbox', { name: 'Workflow task role' })).not.toBeChecked()
  await dialog.getByRole('button', { name: 'Cancel' }).click()
  dialog = await ui.editRole('Administrator')
  await expect(dialog.getByRole('checkbox', { name: 'Workflow task role' })).toHaveCount(0)
  await ui.saveRole(dialog)
  expect(ui.roleWrites.map(({ id, body }) => [id, body.workflowTaskRole])).toEqual([
    ['role-pif', true], ['role-pif', false], ['role-admin', undefined],
  ])
  ui.healthy()
})

test('Service task user proof: Designer saves with or without a role and displays the submit refusal', async ({ page }) => {
  const ui = new ServiceTaskProofPage(page)
  await ui.open('designer')
  await expect(page.getByRole('heading', { name: 'Order workflow' })).toBeVisible()
  await expect(page.getByText('All changes saved · Draft R1')).toBeVisible()
  await page.locator('[data-element-id="review"] .djs-hit-all').click()
  const check = page.getByRole('checkbox', { name: 'Check required role?' })
  const picker = page.getByRole('combobox', { name: 'Required role' })
  await expect(check).not.toBeChecked()
  await expect(picker).toHaveCount(0)
  expect(ui.requiredRoleReads).toEqual([])
  await check.check()
  await expect(picker).toBeVisible()
  await picker.selectOption({ label: 'PIF Ops' })
  expect(ui.requiredRoleReads).toContain(workflowBase + '/workflow-task-roles')
  await page.getByRole('button', { name: 'Save draft', exact: true }).click()
  await expect(page.getByText('All changes saved · Draft R2')).toBeVisible()
  expect(ui.draftWrites[0].content).toContain('app:checkRequiredRole="true"')
  expect(ui.draftWrites[0].content).toContain('app:requiredRole="pif_ops"')
  await check.uncheck()
  await expect(picker).toHaveCount(0)
  await check.check()
  await expect(picker).toHaveValue('')
  await page.getByRole('button', { name: 'Save draft', exact: true }).click()
  await expect(page.getByText('All changes saved · Draft R3')).toBeVisible()
  expect(ui.draftWrites[1].content).toContain('app:checkRequiredRole="true"')
  expect(ui.draftWrites[1].content).not.toContain('app:requiredRole=')
  await page.getByRole('button', { name: 'Submit for publication' }).click()
  const dialog = page.getByRole('dialog', { name: 'Submit for publication' })
  await dialog.getByLabel('Change reason').fill('Browser fixture submission')
  await dialog.getByRole('button', { name: 'Submit for publication' }).click()
  await expect(dialog.getByRole('alert')).toHaveText(refusal)
  expect(ui.submissions).toEqual([{ revision: 3, note: 'Browser fixture submission' }])
  ui.healthy()
})

test('Service task user proof: Cases list and detail show external handling and preserve internal approval', async ({ page }) => {
  const ui = new ServiceTaskProofPage(page)
  await ui.open('cases')
  await expect(page.getByRole('heading', { name: 'Cases', exact: true })).toBeVisible()
  const external = page.getByRole('row').filter({ hasText: 'PIF-51' })
  await expect(external.getByText('Handled in PIF', { exact: true })).toBeVisible()
  await expect(external.getByRole('button', { name: /approve|reject|complete work|save assignee/i })).toHaveCount(0)
  const internal = page.getByRole('row').filter({ hasText: 'INTERNAL-52' })
  await expect(internal.getByRole('button', { name: 'Approve INTERNAL-52' })).toBeEnabled()
  await expect(internal.getByText('Handled in PIF', { exact: true })).toHaveCount(0)
  await external.getByRole('link', { name: 'View case' }).click()
  await expect(page.getByRole('heading', { name: 'PIF-51' })).toBeVisible()
  await expect(page.getByText('Handled in PIF', { exact: true })).toBeVisible()
  await expect(page.getByRole('button', { name: /^(approve|reject|complete work|browse users|save assignee)$/i })).toHaveCount(0)
  ui.healthy()
})

test('Service task user proof: Cases detail permits server-authorized admin reassignment', async ({ page }) => {
  const ui = new ServiceTaskProofPage(page)
  await ui.open('cases', true)
  await expect(page.getByRole('heading', { name: 'PIF-51' })).toBeVisible()
  await expect(page.getByText('Handled in PIF', { exact: true })).toBeVisible()
  const assignee = page.getByRole('combobox', { name: 'Assignee - Review order' })
  await expect(assignee).toBeEnabled()
  await assignee.selectOption({ label: 'Bob Lim' })
  await page.getByRole('button', { name: 'Save assignee' }).click()
  await expect(page.getByRole('status').filter({ hasText: 'Assignee saved' })).toBeVisible()
  expect(ui.assigneeWrites).toEqual([{ assignee: 'local-bob' }])
  await expect(page.getByRole('button', { name: /^(approve|reject|complete work)$/i })).toHaveCount(0)
  ui.healthy()
})
