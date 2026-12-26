import { cleanup, fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { EmailTemplateEditorPage } from './EmailTemplateEditorPage'

describe('EmailTemplateEditorPage', () => {
  afterEach(() => {
    cleanup()
    vi.restoreAllMocks()
  })

  it('opens the exact published template version from a dependency review reference', async () => {
    const version = { key: 'workflow.reference', version: 2, channel: 'EMAIL', subject: 'Exact version two',
      textBody: 'Body', createdBy: 'test', createdAt: '2026-10-29T00:00:00Z' }
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (input) => {
      const path = String(input)
      if (path.endsWith('/access')) return response({ domain: 'EMAIL_TEMPLATE', actor: 'publisher', editor: true, publisher: true })
      return response(path.endsWith('/versions')
        ? [{ ...version, version: 3, subject: 'Latest version three' }, version]
        : [{ key: version.key, latestVersion: 3, updatedAt: version.createdAt }])
    })
    render(<EmailTemplateEditorPage initialTemplateKey={version.key} initialVersion={2} />)
    expect(await screen.findByRole('heading', { name: 'Version 2 configuration' })).toBeInTheDocument()
    expect(screen.getAllByText('Exact version two').length).toBeGreaterThan(0)
    expect(await screen.findByRole('button', { name: 'Edit' })).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Review drafts' })).toBeNull()
  })

  it('shows immutable historical configuration and a version-based audit trail', async () => {
    const versions = [
      { key: 'workflow.approval', version: 2, channel: 'EMAIL', description: 'Updated reminder', subject: 'Updated subject', textBody: 'Updated body', htmlBody: '<html><body>Updated</body></html>', createdBy: 'author.two', createdAt: '2026-09-25T02:00:00Z' },
      { key: 'workflow.approval', version: 1, channel: 'EMAIL', description: 'Initial reminder', subject: 'Original subject', textBody: 'Original body', htmlBody: '<html><body>Original</body></html>', createdBy: 'author.one', createdAt: '2026-09-24T01:00:00Z' },
    ]
    vi.spyOn(globalThis, 'fetch').mockImplementation(async input => {
      const path = String(input)
      if (path.endsWith('/access')) return response({ domain: 'EMAIL_TEMPLATE', actor: 'viewer', editor: false, publisher: false })
      return response(path.endsWith('/versions') ? versions : [
        { key: 'workflow.approval', latestVersion: 2, description: 'Updated reminder', updatedAt: '2026-09-25T02:00:00Z' },
      ])
    })

    render(<EmailTemplateEditorPage  />)
    fireEvent.click(await screen.findByRole('button', { name: 'Open' }))

    expect(await screen.findByRole('heading', { name: 'Version 2 configuration' })).toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: 'View configuration' }))
    expect(await screen.findByRole('heading', { name: 'Version 1 configuration' })).toBeInTheDocument()
    expect(screen.getAllByText('Original subject')).not.toHaveLength(0)
    expect(screen.getByTitle('Rendered email preview for version 1')).toHaveAttribute('srcdoc', expect.stringContaining('Original'))

    fireEvent.click(screen.getByRole('button', { name: 'View history' }))
    expect(await screen.findByRole('heading', { name: 'Configuration timeline' })).toBeInTheDocument()
    expect(screen.getByText('Version 2 created')).toBeInTheDocument()
    expect(screen.getByText('Version 1 created')).toBeInTheDocument()
    expect(screen.getByText('Actor: author.one')).toBeInTheDocument()
  })
})

const service = '/services/workflow-platform-notifications/api/v1'
const authoring = service + '/template-authoring'
const key = 'workflow.notice'
const owner = 'email-editor'
const publisher = 'email-publisher'
const timestamp = '2026-10-29T00:00:00Z'
const content = { key, description: null, subject: 'Saved subject', textBody: 'Saved body', htmlBody: '<html><body>Saved exact email</body></html>' }
const draft = {
  id: 'email-draft', resourceKey: key, owner, revision: 7, baseVersion: 0, state: 'DRAFT', note: '',
  updatedAt: timestamp, publishedVersion: null, latestPublishedVersion: 0, staleBase: false,
}
const response = (value: unknown, status = 200) => new Response(JSON.stringify(value), { status })
const page = (items: unknown[]) => ({ items, page: 0, size: 25, totalPages: 1, totalElements: items.length })

it('shows the Entra owner name in My drafts using the authenticated directory fetcher', async () => {
  const entraOwner = 'entra-11111111-1111-1111-1111-111111111111-22222222-2222-2222-2222-222222222222'
  const directory = '/services/workflow-platform/api/v1/directory/users/' + entraOwner
  const fetcher = vi.fn(async (url: string) => {
    if (url === directory) return response({ id: entraOwner, name: 'Template Editor' })
    if (url === authoring + '/access') return response({ domain: 'EMAIL_TEMPLATE', actor: entraOwner, editor: true, publisher: false })
    if (url.includes('/mine?')) return response(page([{ ...draft, owner: entraOwner }]))
    if (url.startsWith(service + '/templates')) return response([])
    throw new Error('Unexpected request ' + url)
  })
  render(<EmailTemplateEditorPage fetcher={fetcher} />)
  fireEvent.click(await screen.findByRole('button', { name: 'My drafts' }))
  expect(await screen.findByText('Template Editor')).toBeInTheDocument()
  expect(screen.queryByText(entraOwner, { exact: false })).not.toBeInTheDocument()
  expect(screen.queryByTitle(entraOwner)).not.toBeInTheDocument()
  expect(fetcher.mock.calls.filter(([url]) => url === directory)).toHaveLength(1)
})
const snapshot = (draftFields = {}, contentFields = {}, snapshotFields = {}) => ({
  draft: { ...draft, ...draftFields }, content: { ...content, ...contentFields }, contentSha256: 'selected-revision-sha256',
  contributors: [owner], latestPublishedVersion: 0, staleBase: false, canPublish: false, ...snapshotFields,
})

beforeEach(() => {
  vi.stubGlobal('confirm', vi.fn(() => true))
  Object.defineProperty(HTMLDialogElement.prototype, 'showModal', { configurable: true, value(this: HTMLDialogElement) { this.open = true } })
  Object.defineProperty(HTMLDialogElement.prototype, 'close', { configurable: true, value(this: HTMLDialogElement) { this.open = false } })
})
afterEach(() => { cleanup(); vi.unstubAllGlobals() })

it('opens an owned personal draft, keeps unfinished edits on conflict, then submits the saved revision', async () => {
  let saved = snapshot()
  let failOnce = true
  const fetcher = vi.fn(async (url: string, init?: RequestInit) => {
    if (url === service + '/templates') return response([])
    if (url === service + '/templates?includeDrafts=true') return response([])
    if (url === authoring + '/access') return response({ domain: 'EMAIL_TEMPLATE', actor: owner, editor: true, publisher: false })
    if (url === authoring + '/mine?page=0&size=25') return response(page([saved.draft]))
    if (url === authoring + '/drafts/email-draft' && !init?.method) return response(saved)
    if (url === authoring + '/drafts/email-draft' && init?.method === 'PUT') {
      const body = JSON.parse(String(init.body))
      expect(body.revision).toBe(7)
      expect(body.content.htmlBody).toBe(content.htmlBody)
      expect(new Headers(init.headers).has('x-actor')).toBe(false)
      if (failOnce) { failOnce = false; return response({ message: 'The draft changed. Reopen to review.' }, 409) }
      saved = snapshot({ revision: 8 }, body.content)
      return response(saved)
    }
    if (url === authoring + '/drafts/email-draft/submit') {
      expect(JSON.parse(String(init?.body))).toEqual({ revision: 8, note: 'Prepare revised subject' })
      saved = snapshot({ revision: 9, state: 'SUBMITTED', note: 'Prepare revised subject' }, saved.content)
      return response(saved)
    }
    throw new Error('Unexpected request ' + url)
  })
  render(<EmailTemplateEditorPage fetcher={fetcher} />)
  fireEvent.click(await screen.findByRole('button', { name: 'My drafts' }))
  fireEvent.click(await screen.findByRole('button', { name: 'Open workflow.notice R7' }))
  const subject = await screen.findByLabelText('Email subject')
  expect(subject).toHaveValue('Saved subject')
  fireEvent.change(subject, { target: { value: 'My updated subject' } })
  fireEvent.click(screen.getByRole('button', { name: 'Save draft' }))
  expect(await screen.findByRole('alert')).toHaveTextContent('The draft changed.')
  expect(subject).toHaveValue('My updated subject')
  fireEvent.click(screen.getByRole('button', { name: 'Save draft' }))
  expect(await screen.findByText('Personal draft saved. Published configuration is unchanged.')).toBeInTheDocument()
  fireEvent.click(screen.getByRole('button', { name: 'Submit for publication' }))
  const dialog = screen.getByRole('dialog', { name: 'Submit saved revision?' })
  fireEvent.change(within(dialog).getByLabelText('Change reason'), { target: { value: 'Prepare revised subject' } })
  fireEvent.click(within(dialog).getByRole('button', { name: 'Confirm submit' }))
  expect(await screen.findByText('This submitted revision is read-only and ready for review.')).toBeInTheDocument()
  expect(subject).toHaveAttribute('readonly')
  expect(screen.queryByRole('button', { name: 'Publish selected revision' })).not.toBeInTheDocument()
  expect(fetcher.mock.calls.every(([url]) => url.startsWith(service))).toBe(true)
  expect(fetcher.mock.calls.some(([url]) => url.endsWith('/publish'))).toBe(false)
})

it('views retained legacy draft content read-only without creating or editing a personal draft', async () => {
  const fetcher = vi.fn(async (url: string, init?: RequestInit) => {
    expect(init?.method ?? 'GET').toBe('GET')
    if (url === authoring + '/access') return response({ domain: 'EMAIL_TEMPLATE', actor: owner, editor: true, publisher: false })
    if (url === service + '/templates/' + key + '/draft') return response({ ...content, description: 'Retained legacy description',
      createdBy: owner, createdAt: timestamp, updatedBy: owner, updatedAt: timestamp, lockVersion: 8, baseVersion: 0 })
    if (url.startsWith(service + '/templates')) return response([{ key, latestVersion: 0, updatedAt: timestamp, hasDraft: true }])
    throw new Error('Unexpected request ' + url)
  })
  render(<EmailTemplateEditorPage fetcher={fetcher} />)
  fireEvent.click(await screen.findByRole('button', { name: 'View legacy draft' }))
  expect(await screen.findByLabelText('Email subject')).toHaveValue('Saved subject')
  expect(screen.getByLabelText('Email subject')).toHaveAttribute('readonly')
  expect(screen.getByLabelText('Description')).toHaveValue('Retained legacy description')
  expect(screen.getByLabelText('Description')).toHaveAttribute('readonly')
  expect(screen.getByLabelText('Plain-text fallback')).toHaveAttribute('readonly')
  expect(screen.getByTitle('Rendered email preview')).toHaveAttribute('srcdoc', expect.stringContaining('Saved exact email'))
  expect(screen.getByTitle('Rendered email preview')).toHaveAttribute('sandbox', '')
  for (const name of ['Edit', 'Save draft', 'Submit for publication', 'Open personal draft', 'Create personal draft'])
    expect(screen.queryByRole('button', { name })).not.toBeInTheDocument()
  expect(fetcher.mock.calls.some(([, init]) => init?.method && init.method !== 'GET')).toBe(false)
  fireEvent.click(screen.getByRole('button', { name: 'Back to catalogue' }))
  expect(await screen.findByRole('button', { name: 'View legacy draft' })).toBeInTheDocument()
})

it.each([false, true])('reviews an exact submitted revision, with publication blocked for contributors (%s)', async contributed => {
  const submitted = snapshot({ state: 'SUBMITTED' }, {}, { contributors: contributed ? [owner, publisher] : [owner], canPublish: true })
  const fetcher = vi.fn(async (url: string, init?: RequestInit) => {
    if (url === service + '/templates') return response([])
    if (url === authoring + '/access') return response({ domain: 'EMAIL_TEMPLATE', actor: publisher, editor: false, publisher: true })
    if (url === authoring + '/candidates?page=0&size=25') return response({ items: [submitted.draft], page: 0, size: 25, totalPages: 1, totalElements: 1 })
    if (url === authoring + '/drafts/email-draft') return response(submitted)
    if (url === authoring + '/drafts/email-draft/publish') {
      expect(JSON.parse(String(init?.body))).toEqual({ revision: 7, contentSha256: 'selected-revision-sha256', baseVersion: 0, note: 'Reviewed content' })
      return response(snapshot({ revision: 8, state: 'PUBLISHED', publishedVersion: 1 }))
    }
    throw new Error('Unexpected request ' + url)
  })
  render(<EmailTemplateEditorPage fetcher={fetcher} />)
  fireEvent.click(await screen.findByRole('button', { name: 'Awaiting Publication (1)' }))
  expect(await screen.findByRole('heading', { name: 'Awaiting publication' })).toBeInTheDocument()
  const list = await screen.findByRole('table', { name: 'Drafts waiting for publication' })
  expect(within(list).queryByRole('button', { name: /^Publish/ })).toBeNull()
  fireEvent.click(within(list).getByRole('button', { name: 'Review workflow.notice' }))
  expect(await screen.findByRole('table', { name: 'Drafts for publication' })).toBeInTheDocument()
  expect(screen.queryByRole('navigation', { name: 'submitted drafts pagination' })).not.toBeInTheDocument()
  expect(await screen.findByLabelText('Email subject')).toHaveAttribute('readonly')
  expect(screen.getByTitle('Rendered email preview')).toHaveAttribute('srcdoc', expect.stringContaining('Saved exact email'))
  expect(screen.getByTitle('Rendered email preview')).toHaveAttribute('sandbox', '')
  expect(screen.queryByRole('button', { name: 'Save draft' })).not.toBeInTheDocument()
  if (contributed) {
    expect(screen.queryByRole('button', { name: 'Publish selected revision' })).not.toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: 'Back to awaiting publication' }))
    expect(await screen.findByRole('heading', { name: 'Awaiting publication' })).toBeInTheDocument()
    expect(await screen.findByRole('button', { name: 'Review workflow.notice' })).toBeInTheDocument()
  } else {
    fireEvent.click(screen.getByRole('button', { name: 'Publish selected revision' }))
    const dialog = screen.getByRole('dialog', { name: 'Publish selected revision?' })
    fireEvent.change(within(dialog).getByLabelText('Change reason'), { target: { value: 'Reviewed content' } })
    fireEvent.click(within(dialog).getByRole('button', { name: 'Confirm publish' }))
    expect(await screen.findByText('Published V1.')).toBeInTheDocument()
    expect(screen.getByText('Read-only · Published as V1')).toBeInTheDocument()
  }
  expect(fetcher.mock.calls.some(([url]) => url.includes('includeDrafts') || url.includes('/mine?'))).toBe(false)
})

it.each([false, true])('uses submitted resource keys across all candidate pages for the displayed status (publisher=%s)', async canPublish => {
  const submitted = snapshot({ state: 'SUBMITTED' }).draft
  const fetcher = vi.fn(async (url: string) => {
    if (url === service + '/templates') return response([
      { key: submitted.resourceKey, latestVersion: 1, updatedAt: submitted.updatedAt },
      { key: 'workflow.other', latestVersion: 1, updatedAt: submitted.updatedAt },
    ])
    if (url === authoring + '/access') return response({ domain: 'EMAIL_TEMPLATE', actor: publisher, editor: false, publisher: canPublish })
    if (url.includes('/candidates?')) return response({
      items: url.includes('page=1') ? [submitted] : [], totalPages: 2, totalElements: 26,
    })
    throw new Error('Unexpected request ' + url)
  })
  render(<EmailTemplateEditorPage fetcher={fetcher} />)
  const row = within((await screen.findByText(submitted.resourceKey)).closest('[role="row"]') as HTMLElement)
  if (canPublish) {
    expect(await screen.findByRole('button', { name: 'Awaiting Publication (26)' })).toHaveClass('nte-primary-button', 'primary-button')
    expect(await row.findByText('Awaiting publication')).not.toHaveClass('badge')
    expect(screen.getByRole('button', { name: 'Refresh' })).toHaveClass('nte-secondary-button')
    fireEvent.change(screen.getByLabelText('Status'), { target: { value: 'Awaiting publication' } })
    fireEvent.click(screen.getByRole('button', { name: 'Search' }))
    expect(screen.queryByText('workflow.other')).toBeNull()
    expect(fetcher.mock.calls.some(([url]) => url.endsWith('/candidates?page=1&size=25'))).toBe(true)
  } else {
    expect(row.getByText('Published')).toBeInTheDocument()
    expect(screen.queryByRole('option', { name: 'Awaiting publication' })).toBeNull()
    expect(fetcher.mock.calls.some(([url]) => url.includes('/candidates?'))).toBe(false)
  }
})

it('restarts an outdated submitted draft only after explicit confirmation', async () => {
  const old = snapshot({ state: 'SUBMITTED', staleBase: true, latestPublishedVersion: 2 }, {}, { staleBase: true, latestPublishedVersion: 2 })
  const fetcher = vi.fn(async (url: string, init?: RequestInit) => {
    if (url.startsWith(service + '/templates')) return response([])
    if (url === authoring + '/access') return response({ domain: 'EMAIL_TEMPLATE', actor: owner, editor: true, publisher: false })
    if (url === authoring + '/mine?page=0&size=25') return response(page([old.draft]))
    if (url === authoring + '/drafts/email-draft') return response(old)
    if (url === authoring + '/drafts/email-draft/restart-latest') {
      expect(JSON.parse(String(init?.body))).toEqual({ revision: 7, publishedVersion: 2 })
      return response(snapshot({ revision: 8, baseVersion: 2, latestPublishedVersion: 2 }, { subject: 'Latest published subject' }, { latestPublishedVersion: 2 }))
    }
    throw new Error('Unexpected request ' + url)
  })
  render(<EmailTemplateEditorPage fetcher={fetcher} />)
  fireEvent.click(await screen.findByRole('button', { name: 'My drafts' }))
  fireEvent.click(await screen.findByRole('button', { name: 'Review workflow.notice R7' }))
  expect(await screen.findByLabelText('Email subject')).toHaveValue('Saved subject')
  fireEvent.click(screen.getByRole('button', { name: 'Start from latest published version' }))
  const dialog = screen.getByRole('dialog', { name: 'Start from latest published version?' })
  expect(fetcher.mock.calls.some(([url]) => url.endsWith('/restart-latest'))).toBe(false)
  fireEvent.click(within(dialog).getByRole('button', { name: 'Confirm restart' }))
  await waitFor(() => expect(screen.getByLabelText('Email subject')).toHaveValue('Latest published subject'))
})

it.each(['email-editor', 'another-editor'])('opens %s personal draft immediately on Edit and keeps publication immutable', async actor => {
  const published = { ...content, subject: 'Immutable published subject', version: 2, channel: 'EMAIL', createdBy: owner, createdAt: timestamp }
  const fetcher = vi.fn(async (url: string, init?: RequestInit) => {
    if (url === authoring + '/access') return response({ domain: 'EMAIL_TEMPLATE', actor, editor: true, publisher: false })
    if (url === service + '/templates/' + key + '/versions') return response([published, { ...published, version: 1, subject: 'Historical subject' }])
    if (url.startsWith(service + '/templates')) return response([{ key, latestVersion: 2, updatedAt: timestamp }])
    if (url.includes('/mine?')) return response(page([]))
    if (url === authoring + '/drafts' && init?.method === 'POST') {
      expect(JSON.parse(String(init.body))).toEqual({ resourceKey: key })
      return response(snapshot({ owner: actor, baseVersion: 2, latestPublishedVersion: 2 },
        { subject: actor + ' personal subject' }, { latestPublishedVersion: 2, contributors: [actor] }))
    }
    throw new Error('Unexpected request ' + url)
  })
  render(<EmailTemplateEditorPage fetcher={fetcher} initialTemplateKey={key} initialVersion={1} />)
  expect(await screen.findByRole('heading', { name: 'Version 1 configuration' })).toBeInTheDocument()
  expect(fetcher.mock.calls.some(([, init]) => init?.method === 'POST')).toBe(false)
  fireEvent.click(await screen.findByRole('button', { name: 'Edit' }))
  expect(await screen.findByLabelText('Email subject')).toHaveValue(actor + ' personal subject')
  expect(screen.getByText('Your personal draft · Draft · Based on V2')).toBeInTheDocument()
  expect(screen.queryByRole('button', { name: 'Open personal draft' })).not.toBeInTheDocument()
  fireEvent.change(screen.getByLabelText('Email subject'), { target: { value: 'Unsaved change' } })
  fireEvent.click(screen.getByRole('button', { name: 'Back to catalogue' }))
  fireEvent.click(await screen.findByRole('button', { name: 'Open' }))
  expect(await screen.findByRole('heading', { name: 'Version 2 configuration' })).toBeInTheDocument()
  expect(screen.getAllByText('Immutable published subject').length).toBeGreaterThan(0)
  expect(fetcher.mock.calls.filter(([, init]) => init?.method === 'POST')).toHaveLength(1)
})

it.each(['Create template', 'My drafts', 'Awaiting Publication (0)'])('does not create a draft just by opening %s', async action => {
  const fetcher = vi.fn(async (url: string, _init?: RequestInit) => {
    if (url === authoring + '/access') return response({ domain: 'EMAIL_TEMPLATE', actor: owner, editor: true, publisher: true })
    if (url.includes('/mine?') || url.includes('/candidates?')) return response(page([]))
    if (url.startsWith(service + '/templates')) return response([])
    throw new Error('Unexpected request ' + url)
  })
  render(<EmailTemplateEditorPage fetcher={fetcher} />)
  fireEvent.click(await screen.findByRole('button', { name: action }))
  expect(await screen.findByText(action.startsWith('Awaiting') ? 'No drafts are waiting for publication.' : 'No submitted drafts.')).toBeInTheDocument()
  expect(screen.queryByRole('button', { name: 'Open personal draft' })).not.toBeInTheDocument()
  if (action === 'Create template') expect(screen.getByRole('button', { name: 'Create personal draft' })).toBeInTheDocument()
  else expect(screen.queryByRole('button', { name: 'Create personal draft' })).not.toBeInTheDocument()
  expect(fetcher.mock.calls.some(([, init]) => init?.method === 'POST')).toBe(false)
})

it.each([false, true])('gates the publication button and leaves it usable without a count (publisher=%s)', async publisher => {
  const fetcher = vi.fn(async (url: string) => {
    if (url === authoring + '/access') return response({ domain: 'EMAIL_TEMPLATE', actor: owner, editor: true, publisher })
    if (url.includes('/candidates?')) return new Response('{}', { status: 503 })
    if (url.startsWith(service + '/templates')) return response([])
    throw new Error('Unexpected request ' + url)
  })
  render(<EmailTemplateEditorPage fetcher={fetcher} />)
  await screen.findByRole('button', { name: 'My drafts' })
  if (publisher) {
    fireEvent.click(await screen.findByRole('button', { name: 'Awaiting Publication' }))
    expect(await screen.findByRole('heading', { name: 'Awaiting publication' })).toBeInTheDocument()
    expect(await screen.findByRole('button', { name: 'Retry' })).toBeInTheDocument()
  } else {
    expect(screen.queryByRole('button', { name: /Awaiting Publication/ })).toBeNull()
    expect(fetcher.mock.calls.some(([url]) => url.includes('/candidates?'))).toBe(false)
  }
})
