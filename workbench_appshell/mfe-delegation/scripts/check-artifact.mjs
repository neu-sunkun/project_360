import assert from 'node:assert/strict'
import { readFile } from 'node:fs/promises'
import { createHash } from 'node:crypto'
import { pathToFileURL } from 'node:url'
import { JSDOM } from 'jsdom'
const output = new URL('../dist/', import.meta.url)
const manifest = JSON.parse(await readFile(new URL('manifest.json', output), 'utf8'))
assert.equal(manifest.moduleKey, 'delegation'); assert.equal(manifest.basePath, '/my/availability'); assert.equal(manifest.contractVersion, 1)
for (const asset of [{ file: manifest.entry, integrity: manifest.integrity }, ...manifest.styles]) {
  const bytes = await readFile(new URL(asset.file, output))
  assert.equal('sha384-' + createHash('sha384').update(bytes).digest('base64'), asset.integrity)
}
const dom = new JSDOM('<div id="module"></div>', { url: 'https://example.invalid/my/availability', pretendToBeVisual: true })
for (const name of ['window', 'document', 'navigator', 'HTMLElement', 'Element', 'Node', 'MutationObserver', 'HTMLInputElement']) Object.defineProperty(globalThis, name, { value: dom.window[name], configurable: true })
const requests = []
const apiClient = { async request(config) {
  requests.push(config)
  assert.ok(config.url.startsWith('/services/workflow-platform/api/v1/delegation/'))
  if (config.url.includes('/metadata')) return { data: { profile: { id: 'fixture-user', name: 'Fixture User', country: 'Singapore', department: 'Fixture department' }, eligible: true, groups: [], supervisor: false } }
  if (config.url.includes('/department-periods')) return { data: { items: [{ id: 'fixture-colleague-period', ownerId: 'fixture-colleague', ownerName: 'Fixture Colleague', fromDate: '2099-10-21', toDate: '2099-10-22', status: 'SCHEDULED', revision: 1, cancelled: false, covers: [] }], totalElements: 1, page: 0, size: 25 } }
  return { data: config.url.includes('/attention') ? [] : { items: [], totalElements: 0, page: 0, size: 25 } }
} }
const remote = await import(new URL(manifest.entry, output).href)
assert.equal(remote.contractVersion, 1)
const container = document.getElementById('module')
remote.mount(container, { apiClient, roles: [], pathname: '/my/availability', navigate() {}, styleText: 'h1{color:navy}' })
for (let attempt = 0; attempt < 100 && !container.shadowRoot?.querySelector('h1'); attempt++) await new Promise(resolve => setTimeout(resolve, 10))
assert.equal(container.shadowRoot.querySelector('h1').textContent, 'Availability & Delegation')
remote.unmount(container); remote.unmount(container)
assert.equal(container.shadowRoot.childNodes.length, 0)
remote.mount(container, { apiClient, roles: [], pathname: '/my/availability/supervisor', navigate() {}, styleText: '' })
for (let attempt = 0; attempt < 100 && !container.shadowRoot?.querySelector('tbody'); attempt++) await new Promise(resolve => setTimeout(resolve, 10))
assert.match(container.shadowRoot.querySelector('tbody').textContent, /Fixture Colleague/)
const buttons = [...container.shadowRoot.querySelectorAll('button')].map(button => button.textContent)
assert.ok(buttons.includes('Department availability'))
assert.ok(!buttons.some(label => ['Edit', 'Cancel', 'Covering others', 'Add New unavailable period'].includes(label)))
assert.ok(requests.some(request => request.url.includes('/department-periods')))
remote.unmount(container)
assert.equal(container.shadowRoot.childNodes.length, 0)
assert.ok(requests.length > 0 && requests.every(request => request.signal.aborted))
dom.window.close()
console.log('Built artifact: manifest integrity, non-supervisor read-only department mount, API scope and unmount cleanup passed')
