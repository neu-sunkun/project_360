import { createRequire } from 'node:module'
import { delimiter, dirname } from 'node:path'

// npx installs Playwright temporarily; its bin directory is inherited by test workers.
const require = createRequire(import.meta.url)
const { test, expect } = require(require.resolve('playwright/test', { paths: [process.cwd(), ...process.env.PATH.split(delimiter).map(dirname)] }))

const baseTask = {
  id: 'task-1', name: 'Prepare case', taskDefinitionKey: 'prepare',
  processInstanceId: 'process-1', processDefinitionId: 'definition-1',
  assignee: 'local-alice', candidateGroups: [], priority: 50,
  createdAt: '2026-10-01T00:00:00Z', completionAction: 'COMPLETE',
  canComplete: false, canReassign: false, canApprove: false,
}
const users = [
  { id: 'local-alice', name: 'Alice Tan', email: 'alice@example.test', enabled: true },
  { id: 'local-bob', name: 'Bob Lim', email: 'bob@example.test', enabled: true },
]

class TaskActionsPage {
  constructor(page) { this.page = page; this.errors = []; this.commands = []; this.directoryReads = 0 }
  async open(task) {
    this.page.on('pageerror', error => this.errors.push(error.message))
    this.page.on('console', message => { if (message.type() === 'error') this.errors.push(message.text()) })
    this.page.on('requestfailed', request => this.errors.push(request.url() + ': ' + request.failure()?.errorText))
    this.page.on('response', response => { if (response.status() >= 400) this.errors.push(`${response.status()} ${response.url()}`) })
    await this.page.route('**/fixture-api/**', async route => {
      const request = route.request()
      const path = new URL(request.url()).pathname
      if (path === '/fixture-api/task') return route.fulfill({ json: { ...baseTask, ...task } })
      if (path === '/fixture-api/directory/users') {
        this.directoryReads++
        return route.fulfill({ json: { items: users, page: 0, size: 100, totalElements: 2, provider: 'local' } })
      }
      if (path === '/fixture-api/tasks/task-1/complete' || path === '/fixture-api/tasks/task-1/assignee') {
        this.commands.push({ path, method: request.method(), body: request.postDataJSON() })
        return route.fulfill({ status: 204 })
      }
      this.errors.push(`Unexpected API request: ${request.method()} ${path}`)
      return route.fulfill({ status: 500, json: { message: 'Unexpected fixture request' } })
    })
    await this.page.goto('/')
    await expect(this.page.getByRole('heading', { name: 'Case task permissions' })).toBeVisible()
    await expect(this.page.getByLabel('Completed changes')).toHaveText('0')
  }
  async checkHealthy() { expect(this.errors).toEqual([]) }
}

test('assigned user completes work with server capability', async ({ page }) => {
  const ui = new TaskActionsPage(page)
  await ui.open({ canComplete: true })
  await expect(page.getByRole('button', { name: 'Complete work', exact: true })).toBeEnabled()
  await page.getByRole('button', { name: 'Complete work', exact: true }).click()
  await expect(page.getByLabel('Completed changes')).toHaveText('1')
  expect(ui.commands).toEqual([{ path: '/fixture-api/tasks/task-1/complete', method: 'POST', body: { variables: { taskAction: 'COMPLETE', taskComment: '' } } }])
  await ui.checkHealthy()
})

test('other user cannot complete work or change assignee', async ({ page }) => {
  const ui = new TaskActionsPage(page)
  await ui.open({})
  await expect(page.getByRole('button', { name: 'Complete work', exact: true })).toHaveCount(0)
  await expect(page.getByRole('button', { name: 'Browse users' })).toHaveCount(0)
  await expect(page.getByRole('button', { name: 'Save assignee' })).toHaveCount(0)
  expect(ui.directoryReads).toBe(0)
  expect(ui.commands).toEqual([])
  await ui.checkHealthy()
})

test('legacy task keeps completion while missing reassignment capability stays read-only', async ({ page }) => {
  const ui = new TaskActionsPage(page)
  await ui.open({ canComplete: undefined, canReassign: undefined })
  await expect(page.getByRole('button', { name: 'Complete work', exact: true })).toBeEnabled()
  await expect(page.getByRole('button', { name: 'Browse users' })).toHaveCount(0)
  await expect(page.getByRole('button', { name: 'Save assignee' })).toHaveCount(0)
  expect(ui.directoryReads).toBe(0)
  await ui.checkHealthy()
})

test('supervisor browses and saves a different assignee', async ({ page }) => {
  const ui = new TaskActionsPage(page)
  await ui.open({ canReassign: true })
  await expect(page.getByRole('button', { name: 'Save assignee' })).toBeVisible()
  await page.getByRole('button', { name: 'Browse users' }).click()
  await page.getByRole('button', { name: 'Select Bob Lim' }).click()
  await page.getByRole('button', { name: 'Save assignee' }).click()
  await expect(page.getByRole('status').filter({ hasText: 'Assignee saved' })).toBeVisible()
  expect(ui.commands).toEqual([{ path: '/fixture-api/tasks/task-1/assignee', method: 'PUT', body: { assignee: 'local-bob' } }])
  await ui.checkHealthy()
})

test('case creator cannot approve without server approval capability', async ({ page }) => {
  const ui = new TaskActionsPage(page)
  await ui.open({ completionAction: 'APPROVAL', canApprove: false })
  await expect(page.getByRole('button', { name: 'Approve', exact: true })).toHaveCount(0)
  await expect(page.getByRole('button', { name: 'Reject', exact: true })).toHaveCount(0)
  expect(ui.commands).toEqual([])
  await ui.checkHealthy()
})

test('a reassign-only viewer can change an ordinary approver without acting on the approval', async ({ page }) => {
  const ui = new TaskActionsPage(page)
  await ui.open({ completionAction: 'APPROVAL', canReassign: true })
  await expect(page.getByRole('button', { name: 'Approve', exact: true })).toHaveCount(0)
  await expect(page.getByRole('button', { name: 'Reject', exact: true })).toHaveCount(0)
  await expect(page.getByRole('button', { name: 'Claim task' })).toHaveCount(0)
  await page.getByRole('combobox', { name: 'Approver - Prepare case' }).selectOption('local-bob')
  await page.getByRole('button', { name: 'Save assignee' }).click()
  await expect(page.getByRole('status').filter({ hasText: 'Assignee saved' })).toBeVisible()
  expect(ui.commands).toEqual([{ path: '/fixture-api/tasks/task-1/assignee', method: 'PUT', body: { assignee: 'local-bob' } }])
  await ui.checkHealthy()
})
