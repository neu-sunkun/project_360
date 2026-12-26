import { forwardRef, useRef, useState } from 'react'
import { useQuery } from '@tanstack/react-query'
import { notificationTemplateApi } from './api'
import { DirectoryUserName, DirectoryUserNames } from './DirectoryUserName'
import { defaultBlock, designFromVersion, generateEmailHtml, generatePlainText, previewHtml, previewPlainText, starterDesign, validateDesign, variablesIn } from './design'
import type { EmailBlock, EmailTemplateEditorProps, TemplateDesign, TemplateSummary, TemplateVersion } from './types'
import { structuredAuthoringApi, type EmailTemplateContent, type StructuredAccess, type StructuredApi } from '../../../flowable-shared-components/src/api/structuredAuthoring'
import { StructuredAuthoringPermissions, StructuredAuthoringWorkspace } from '../../../flowable-shared-components/src/components/StructuredAuthoringWorkspace'
import { StructuredAwaitingPublication, useStructuredAwaitingCount } from '../../../flowable-shared-components/src/components/StructuredAwaitingPublication'
import { awaitingPublicationStatus } from '../../../flowable-shared-components/src/components/awaitingPublicationStatus'
import './styles.css'

const gatewayBase = '/services/workflow-platform-notifications/api/v1'
const keyPattern = '[a-z0-9][a-z0-9._\\-]{1,99}'
const defaultFetch = (input: string, init?: RequestInit) => fetch(input, init)

export function EmailTemplateEditorPage({
  apiBaseUrl = gatewayBase, directoryApiBaseUrl = '/services/workflow-platform/api/v1', fetcher = defaultFetch,
  initialTemplateKey, initialVersion,
}: EmailTemplateEditorProps) {
  const authoring = structuredAuthoringApi<EmailTemplateContent>('EMAIL_TEMPLATE',
    () => ({ base: apiBaseUrl.replace(/\/$/, '') + '/template-authoring', fetcher }))
  return <DirectoryUserNames key={directoryApiBaseUrl} base={directoryApiBaseUrl} fetcher={fetcher}>
    <StructuredAuthoringPermissions api={authoring}>{access =>
      <TemplateEditor key={JSON.stringify([initialTemplateKey, initialVersion])}
        api={notificationTemplateApi(apiBaseUrl, fetcher)} authoring={authoring} access={access}
        initialTemplateKey={initialTemplateKey} initialVersion={initialVersion} />
    }</StructuredAuthoringPermissions>
  </DirectoryUserNames>
}

function TemplateEditor({ api, authoring, access, initialTemplateKey, initialVersion }: {
  api: ReturnType<typeof notificationTemplateApi>
  authoring: StructuredApi<EmailTemplateContent>
  access?: StructuredAccess
  initialTemplateKey?: string
  initialVersion?: number
}) {
  const [view, setView] = useState<'list' | 'detail' | 'authoring' | 'legacy' | 'awaiting'>(initialTemplateKey && initialVersion ? 'detail' : 'list')
  const [templateSearch, setTemplateSearch] = useState('')
  const [templateStatus, setTemplateStatus] = useState('')
  const [key, setKey] = useState(initialTemplateKey ?? '')
  const [selectedVersion, setSelectedVersion] = useState<number | undefined>(initialVersion)
  const [previewWidth, setPreviewWidth] = useState<'desktop' | 'mobile'>('desktop')
  const [auditOpen, setAuditOpen] = useState(false)
  const [authoringKey, setAuthoringKey] = useState('')
  const [isNew, setIsNew] = useState(false)
  const [openOnMount, setOpenOnMount] = useState(false)
  const [reviewDraftId, setReviewDraftId] = useState<string>()
  const awaiting = useStructuredAwaitingCount(authoring, view === 'list')
  const auditRef = useRef<HTMLElement>(null)
  const allowLegacy = Boolean(access?.editor)
  const templates = useQuery({ queryKey: ['email-template-catalogue', authoring.cacheKey(), allowLegacy],
    enabled: view === 'list', queryFn: ({ signal }) => api.list(allowLegacy, signal) })
  const versions = useQuery({ queryKey: ['email-template-versions', authoring.cacheKey(), key],
    enabled: view === 'detail' && key.length > 0, queryFn: ({ signal }) => api.versions(key, signal) })
  const legacyDraft = useQuery({ queryKey: ['email-template-legacy-draft', authoring.cacheKey(), key],
    enabled: view === 'legacy' && allowLegacy && key.length > 0, queryFn: ({ signal }) => api.legacyDraft(key, signal) })
  const orderedVersions = [...(versions.data ?? [])].sort((a, b) => b.version - a.version)
  const selectedSnapshot = selectedVersion === undefined ? orderedVersions[0] : orderedVersions.find(item => item.version === selectedVersion)

  function showList() {
    setView('list')
    setSelectedVersion(undefined)
    setAuditOpen(false)
  }

  function showAuthoring(resourceKey = '', createNew = false, editPublished = false, draftId?: string) {
    setAuthoringKey(resourceKey)
    setIsNew(createNew)
    setOpenOnMount(editPublished)
    setReviewDraftId(draftId)
    setView('authoring')
  }

  function loadTemplate(templateKey: string, version?: number) {
    setKey(templateKey)
    setSelectedVersion(version)
    setAuditOpen(false)
    setView('detail')
  }

  function showAudit() {
    setAuditOpen(true)
    window.requestAnimationFrame(() => {
      auditRef.current?.focus()
      auditRef.current?.scrollIntoView?.({ behavior: 'smooth', block: 'start' })
    })
  }

  if (view === 'awaiting') return <main className="nte-root nte-detail-page">
    <StructuredAwaitingPublication api={authoring} resourceLabel="Template key"
      renderUserName={id => <DirectoryUserName id={id} />}
      onReview={draft => showAuthoring(draft.resourceKey, false, false, draft.id)} onBack={showList} />
  </main>

  if (view === 'authoring') return <main className="nte-root nte-detail-page">
    <StructuredAuthoringWorkspace api={authoring} title="Email template" resourceLabel="Template key"
      resourcePattern={keyPattern} normalizeKey={value => value.toLowerCase()}
      initialResourceKey={authoringKey} startWithNew={isNew} openOnMount={openOnMount} initialReviewDraftId={reviewDraftId}
      renderUserName={id => <DirectoryUserName id={id} />}
      newContent={newTemplate} editor={props => <TemplateDraftEditor {...props} />}
      backLabel={reviewDraftId ? 'Back to awaiting publication' : undefined}
      onClose={reviewDraftId ? () => setView('awaiting') : showList} />
  </main>

  if (view === 'list') return <TemplateList templates={templates.data ?? []} loading={templates.isFetching} busy={false}
    error={templates.error?.message ?? ''} search={templateSearch} status={templateStatus} access={access}
    onSearch={(name, status) => { setTemplateSearch(name); setTemplateStatus(status) }}
    onRefresh={() => { void templates.refetch() }} onCreate={() => showAuthoring('', true)}
    awaiting={awaiting} onAwaiting={() => setView('awaiting')}
    onMyDrafts={() => showAuthoring()} onLegacyDraft={resourceKey => { setKey(resourceKey); setView('legacy') }} onOpen={loadTemplate} />

  if (view === 'legacy') return <main className="nte-root nte-detail-page">
    <header className="nte-heading nte-sticky-heading nte-detail-heading">
      <div><div className="nte-eyebrow">{key}</div><h1>Legacy email draft</h1><p>This retained draft is read-only. Edit the latest published template to make changes.</p></div>
      <button type="button" className="nte-secondary-button link-button" onClick={showList}>Back to catalogue</button>
    </header>
    {legacyDraft.isPending && <p role="status">Loading legacy draft…</p>}
    {legacyDraft.error && <div className="nte-notice nte-error" role="alert">{legacyDraft.error.message}
      <button type="button" className="nte-secondary-button link-button" onClick={() => { void legacyDraft.refetch() }}>Retry loading legacy draft</button>
    </div>}
    {legacyDraft.data && <TemplateDraftEditor key={key} content={{ key: legacyDraft.data.key,
      description: legacyDraft.data.description ?? null, subject: legacyDraft.data.subject,
      textBody: legacyDraft.data.textBody, htmlBody: legacyDraft.data.htmlBody ?? null }} readOnly onChange={() => {}} />}
  </main>

  const loaded = selectedSnapshot ? designFromVersion(selectedSnapshot) : undefined
  const versionError = versions.error?.message || (versions.isSuccess && !selectedSnapshot
    ? 'The requested published email template version was not found.' : '')
  return <main className="nte-root nte-detail-page">
    <header className="nte-heading nte-sticky-heading nte-detail-heading">
      <div><button type="button" className="nte-back-link" onClick={showList}>← Email template configuration</button><div className="nte-eyebrow">{key}</div><h1>Email template</h1></div>
      <div className="nte-heading-actions">
        {selectedSnapshot && <button type="button" className="nte-secondary-button link-button" onClick={showAudit}>View history</button>}
        {access?.editor && selectedSnapshot && <button type="button" className="nte-primary-button primary-button" onClick={() => showAuthoring(key, false, true)}>Edit</button>}
      </div>
    </header>
    {versions.isPending && <p role="status">Loading published versions…</p>}
    {versionError && <p className="nte-notice nte-error" role="alert">{versionError}</p>}
    {loaded?.migrated && <p className="nte-notice nte-warning" role="status">This version predates the visual editor. The listed blocks are a reconstruction. The preview shows the saved email.</p>}
    {selectedSnapshot && loaded && <div className="nte-detail-content" tabIndex={0}>
      <TemplateSummaryCard snapshot={selectedSnapshot} latestVersion={orderedVersions[0]?.version} />
      <VersionTable versions={orderedVersions} selectedVersion={selectedSnapshot.version} onSelect={setSelectedVersion} />
      <VersionConfiguration version={selectedSnapshot} design={loaded.design}
        renderedPreview={selectedSnapshot.htmlBody ? previewHtml(selectedSnapshot.htmlBody, {}) : previewPlainText(selectedSnapshot.textBody, {})}
        previewWidth={previewWidth} onPreviewWidth={setPreviewWidth} />
      {auditOpen && <VersionAudit ref={auditRef} versions={orderedVersions} onClose={() => setAuditOpen(false)} />}
    </div>}
  </main>
}

function newTemplate(key: string): EmailTemplateContent {
  const design = starterDesign()
  return { key, description: null, subject: 'Action required for {{caseNumber}}', textBody: generatePlainText(design), htmlBody: generateEmailHtml(design) }
}

function TemplateDraftEditor({ content, onChange, readOnly }: {
  content: EmailTemplateContent
  onChange(content: EmailTemplateContent): void
  readOnly: boolean
}) {
  const [samples, setSamples] = useState<Record<string, string>>({})
  const [previewWidth, setPreviewWidth] = useState<'desktop' | 'mobile'>('desktop')
  const [source, setSource] = useState(() => ({ html: content.htmlBody, ...designFromVersion(content) }))
  if (source.html !== content.htmlBody) setSource({ html: content.htmlBody, ...designFromVersion(content) })
  const design = source.design
  const variables = variablesIn(content.subject, content.textBody, design)
  const previewSamples = { ...Object.fromEntries(variables.map(variable => [variable, sampleValue(variable)])), ...samples }

  function setDesign(update: React.SetStateAction<TemplateDesign>) {
    const next = typeof update === 'function' ? update(design) : update
    const html = generateEmailHtml(next)
    setSource({ html, design: next, migrated: false })
    onChange({ ...content, htmlBody: html })
  }

  function moveBlock(index: number, direction: -1 | 1) {
    const target = index + direction
    if (target < 0 || target >= design.blocks.length) return
    const blocks = [...design.blocks]
    ;[blocks[index], blocks[target]] = [blocks[target], blocks[index]]
    setDesign({ ...design, blocks })
  }

  function updateBlock(id: string, values: Record<string, unknown>) {
    setDesign({ ...design, blocks: design.blocks.map(block => block.id === id ? { ...block, ...values } as EmailBlock : block) })
  }

  return <div className="nte-editor-workspace">
    <div className="nte-editor">
      <section className="nte-card nte-metadata-card">
        <h3>{readOnly ? 'Saved template' : 'Draft template'}</h3>
        <div className="nte-form-grid">
          <label>Template key<input value={content.key} readOnly /></label>
          <label>Description<input maxLength={500} value={content.description ?? ''} readOnly={readOnly} onChange={event => onChange({ ...content, description: event.target.value })} /></label>
        </div>
        <label>Email subject<input maxLength={1000} value={content.subject} readOnly={readOnly}
          onChange={event => onChange({ ...content, subject: event.target.value.replace(/[\r\n]+/g, ' ') })} /></label>
      </section>
      {!readOnly && <>
        {source.migrated && <p className="nte-notice nte-warning">The visual canvas is reconstructed. Changing its blocks replaces the saved HTML.</p>}
        <EditorCanvas design={design} setDesign={setDesign} onMove={moveBlock}
          onRemove={id => setDesign({ ...design, blocks: design.blocks.filter(block => block.id !== id) })}
          onUpdate={updateBlock} onAdd={type => setDesign({ ...design, blocks: [...design.blocks, defaultBlock(type)] })} />
        {validateDesign(design).map(issue => <p key={issue} className="nte-help">{issue}</p>)}
      </>}
      <section className="nte-card">
        <label>Plain-text fallback<textarea rows={8} maxLength={100000} value={content.textBody} readOnly={readOnly}
          onChange={event => onChange({ ...content, textBody: event.target.value })} /></label>
        {!readOnly && <button type="button" className="nte-text-button"
          onClick={() => onChange({ ...content, textBody: generatePlainText(design) })}>Regenerate from blocks</button>}
      </section>
    </div>
    <PreviewPanel subject={content.subject} samples={previewSamples} variables={variables}
      renderedPreview={content.htmlBody ? previewHtml(content.htmlBody, previewSamples)
        : readOnly ? previewPlainText(content.textBody, previewSamples) : previewHtml(generateEmailHtml(design), previewSamples)}
      previewWidth={previewWidth} onPreviewWidth={setPreviewWidth} onSamples={setSamples} />
  </div>
}
function TemplateList({ templates, loading, busy, error, search, status, access, awaiting, onAwaiting, onSearch, onRefresh, onCreate, onMyDrafts, onLegacyDraft, onOpen }: Readonly<{
  templates: TemplateSummary[]; loading: boolean; busy: boolean; error: string; search: string; status: string
  access?: StructuredAccess
  awaiting: ReturnType<typeof useStructuredAwaitingCount>
  onAwaiting(): void
  onSearch(value: string, status: string): void; onRefresh(): void; onCreate(): void; onOpen(key: string, preferredVersion?: number): void
  onMyDrafts(): void; onLegacyDraft(key: string): void
}>) {
  const [name, setName] = useState(search)
  const [selectedStatus, setSelectedStatus] = useState(status)
  const statusOf = (template: TemplateSummary) => awaiting.keys?.has(template.key)
    ? awaitingPublicationStatus : template.hasDraft ? 'Draft' : 'Published'
  const statuses = [...new Set(templates.map(statusOf))].sort()
  const visibleTemplates = templates.filter((template) => template.key.toLowerCase().includes(search.trim().toLowerCase())
    && (!status || statusOf(template) === status))

  return <main className="nte-root nte-configuration-page">
    <header className="nte-heading nte-sticky-heading">
      <div><div className="nte-eyebrow">Administration</div><h1>Email template configuration</h1><p>View published templates and manage personal drafts.</p></div>
      <div className="nte-heading-actions">
        <button type="button" className="nte-secondary-button link-button" onClick={onRefresh} disabled={loading || busy}>Refresh</button>
        {access?.editor && <>
          <button type="button" className="nte-primary-button primary-button" onClick={onCreate}>Create template</button>
          <button type="button" className="nte-secondary-button link-button" onClick={onMyDrafts}>My drafts</button>
        </>}
        {awaiting.canPublish && <button type="button" className="nte-primary-button primary-button" onClick={onAwaiting}>
          Awaiting Publication{awaiting.total !== undefined && ` (${awaiting.total})`}
        </button>}
      </div>
    </header>
    {error && <div className="nte-notice nte-error" role="alert">{error}</div>}
    <form className="nte-catalog-search" aria-label="Search email templates" onSubmit={(event) => { event.preventDefault(); onSearch(name, selectedStatus) }}>
      <label>Template Name<input type="search" value={name} onChange={(event) => setName(event.target.value)} /></label>
      <label>Status<select value={selectedStatus} onChange={(event) => setSelectedStatus(event.target.value)}>
        <option value="">All statuses</option>
        {statuses.map((value) => <option key={value} value={value}>{value}</option>)}
      </select></label>
      <div className="nte-catalog-search-actions">
        <button type="button" className="nte-primary-button nte-catalog-clear reject-button" onClick={() => { setName(''); setSelectedStatus(''); onSearch('', '') }}>Clear</button>
        <button type="submit" className="nte-primary-button primary-button">Search</button>
      </div>
    </form>
    <div className="nte-data-list nte-template-table" role="table" aria-label="Email template configurations" tabIndex={0}>
      <div className="nte-table-row nte-table-head" role="row"><span role="columnheader">Template</span><span role="columnheader">Description</span><span role="columnheader">Status</span><span role="columnheader">Published version</span><span role="columnheader">Last updated</span><span role="columnheader">Action</span></div>
      {visibleTemplates.map(template => <div className="nte-table-row" role="row" key={template.key}>
        <span role="cell" data-label="Template"><strong>{template.key}</strong><small>Email</small></span>
        <span role="cell" data-label="Description">{template.description || 'No description provided.'}</span>
        <span role="cell" data-label="Status">{statusOf(template)}</span>
        <span role="cell" data-label="Published version"><strong>{template.latestVersion > 0 ? `V${template.latestVersion}` : 'Not published'}</strong></span>
        <span role="cell" data-label="Last updated"><time dateTime={template.updatedAt}>{formatDateTime(template.updatedAt)}</time></span>
        <span role="cell" data-label="Action" className="nte-row-actions">
          {template.latestVersion > 0 && <button type="button" className="nte-primary-button primary-button nte-compact-button" onClick={() => onOpen(template.key)} disabled={busy}>Open</button>}
          {access?.editor && template.hasDraft && <button type="button" className="nte-secondary-button nte-compact-button" onClick={() => onLegacyDraft(template.key)}>View legacy draft</button>}
        </span>
      </div>)}
      {loading && templates.length === 0 && <div className="nte-loading">Loading email templates…</div>}
      {!loading && !error && templates.length === 0 && <div className="nte-empty">No email templates configured. Create a template to publish version 1.</div>}
      {!loading && !error && templates.length > 0 && visibleTemplates.length === 0 && <div className="nte-empty" role="status">No email templates match your search.</div>}
    </div>
  </main>
}

function TemplateSummaryCard({ snapshot, latestVersion }: Readonly<{ snapshot: TemplateVersion; latestVersion?: number }>) {
  return <section className="nte-card nte-summary-card" aria-labelledby="template-summary-title"><div><div className="nte-eyebrow">Current configuration</div><h2 id="template-summary-title">Template definition</h2><p>{snapshot.description || 'No description provided.'}</p></div><dl><dt>Latest version</dt><dd><strong>V{latestVersion}</strong><small>Immutable published configuration</small></dd><dt>Viewing</dt><dd><strong>V{snapshot.version}</strong><small>{snapshot.version === latestVersion ? 'Latest version' : 'Historical version'}</small></dd><dt>Created</dt><dd><strong>{formatDateTime(snapshot.createdAt)}</strong><small>by <DirectoryUserName id={snapshot.createdBy} /></small></dd></dl></section>
}

function VersionTable({ versions, selectedVersion, onSelect }: Readonly<{ versions: TemplateVersion[]; selectedVersion: number | null; onSelect(version: number): void }>) {
  return <section className="nte-configuration-section" aria-labelledby="template-version-history-title"><div className="nte-section-heading"><div><h2 id="template-version-history-title">Template versions</h2><p>Previous versions are read-only. Select any row to inspect the exact saved configuration.</p></div></div><div className="nte-data-list nte-version-table" role="table" aria-label="Email template version history" tabIndex={0}><div className="nte-table-row nte-table-head" role="row"><span role="columnheader">Version</span><span role="columnheader">Description</span><span role="columnheader">Created</span><span role="columnheader">Created by</span><span role="columnheader">Action</span></div>{versions.map((version) => <div className={`nte-table-row${version.version === selectedVersion ? ' selected' : ''}`} role="row" key={version.version}><span role="cell" data-label="Version"><strong>v{version.version}</strong>{version.version === versions[0]?.version && <small>Latest</small>}</span><span role="cell" data-label="Description">{version.description || 'No description provided.'}</span><span role="cell" data-label="Created"><time dateTime={version.createdAt}>{formatDateTime(version.createdAt)}</time></span><span role="cell" data-label="Created by"><DirectoryUserName id={version.createdBy} /></span><span role="cell" data-label="Action" className="nte-row-actions"><button type="button" className="nte-secondary-button nte-compact-button" aria-pressed={version.version === selectedVersion} onClick={() => onSelect(version.version)}>{version.version === selectedVersion ? 'Viewing' : 'View configuration'}</button></span></div>)}</div></section>
}

const VersionAudit = forwardRef<HTMLElement, { versions: TemplateVersion[]; onClose(): void }>(function VersionAudit({ versions, onClose }, ref) {
  return <section ref={ref} className="nte-configuration-section nte-audit-section" aria-labelledby="template-audit-title" tabIndex={-1}><div className="nte-section-heading"><div><h2 id="template-audit-title">Configuration timeline</h2><p>Derived from the authoritative immutable version records. Newest changes are shown first.</p></div><button type="button" className="nte-text-button" onClick={onClose}>Hide history</button></div><ol className="nte-audit-timeline">{versions.map((version) => <li className="nte-card" key={version.version}><span className="nte-audit-marker" aria-hidden="true" /><div className="nte-audit-event-heading"><strong>Version {version.version} created</strong><time dateTime={version.createdAt}>{formatDateTime(version.createdAt)}</time></div><p>{version.description || 'No description was recorded for this version.'}</p><small>Actor: <DirectoryUserName id={version.createdBy} /></small></li>)}</ol></section>
})

function VersionConfiguration({ version, design, renderedPreview, previewWidth, onPreviewWidth }: Readonly<{ version: TemplateVersion; design: TemplateDesign; renderedPreview: string; previewWidth: 'desktop' | 'mobile'; onPreviewWidth(value: 'desktop' | 'mobile'): void }>) {
  return <section className="nte-configuration-section" aria-labelledby="saved-configuration-title"><div className="nte-section-heading"><div><h2 id="saved-configuration-title">Version {version.version} configuration</h2><p>The complete saved configuration for this immutable version.</p></div><PreviewWidth value={previewWidth} onChange={onPreviewWidth} label="Historical preview width" /></div><div className="nte-version-configuration"><div className="nte-card nte-readonly-configuration"><dl className="nte-definition-list"><dt>Template key</dt><dd>{version.key}</dd><dt>Channel</dt><dd>{version.channel}</dd><dt>Subject</dt><dd>{version.subject}</dd><dt>Description</dt><dd>{version.description || 'No description provided.'}</dd><dt>Created by</dt><dd><DirectoryUserName id={version.createdBy} /></dd><dt>Created at</dt><dd>{formatDateTime(version.createdAt)}</dd></dl><div className="nte-readonly-subsection"><h3>Canvas</h3><dl className="nte-definition-list nte-canvas-values"><dt>Accent</dt><dd><ColorSwatch value={design.canvas.accentColor} /></dd><dt>Page</dt><dd><ColorSwatch value={design.canvas.backgroundColor} /></dd><dt>Content</dt><dd><ColorSwatch value={design.canvas.contentBackgroundColor} /></dd><dt>Text</dt><dd><ColorSwatch value={design.canvas.textColor} /></dd><dt>Font</dt><dd>{design.canvas.fontFamily}</dd></dl></div><div className="nte-readonly-subsection"><h3>Content blocks</h3><ol className="nte-readonly-blocks">{design.blocks.map((block) => <li key={block.id}><strong>{blockLabel(block)}</strong><span>{describeBlock(block)}</span></li>)}</ol></div><div className="nte-readonly-subsection"><h3>Plain-text fallback</h3><pre>{version.textBody}</pre></div></div><div className="nte-card nte-historical-preview"><div className="nte-subject-preview"><span>Subject</span><strong>{version.subject}</strong></div><div className={`nte-preview-frame ${previewWidth}`}><iframe title={`Rendered email preview for version ${version.version}`} sandbox="" referrerPolicy="no-referrer" srcDoc={renderedPreview} /></div></div></div></section>
}

function EditorCanvas({ design, setDesign, onMove, onRemove, onUpdate, onAdd }: Readonly<{ design: TemplateDesign; setDesign: React.Dispatch<React.SetStateAction<TemplateDesign>>; onMove(index: number, direction: -1 | 1): void; onRemove(id: string): void; onUpdate(id: string, values: Record<string, unknown>): void; onAdd(type: EmailBlock['type']): void }>) {
  return <section className="nte-card"><div className="nte-section-heading"><div><span className="nte-eyebrow">Canvas</span><h2>Content blocks</h2></div><span className="nte-help">Use <code>{'{{variableName}}'}</code> for runtime values.</span></div><div className="nte-theme-grid"><ColorField label="Accent" value={design.canvas.accentColor} onChange={(value) => setDesign((current) => ({ ...current, canvas: { ...current.canvas, accentColor: value } }))} /><ColorField label="Page" value={design.canvas.backgroundColor} onChange={(value) => setDesign((current) => ({ ...current, canvas: { ...current.canvas, backgroundColor: value } }))} /><ColorField label="Content" value={design.canvas.contentBackgroundColor} onChange={(value) => setDesign((current) => ({ ...current, canvas: { ...current.canvas, contentBackgroundColor: value } }))} /><ColorField label="Text" value={design.canvas.textColor} onChange={(value) => setDesign((current) => ({ ...current, canvas: { ...current.canvas, textColor: value } }))} /><label>Font<select value={design.canvas.fontFamily} onChange={(event) => setDesign((current) => ({ ...current, canvas: { ...current.canvas, fontFamily: event.target.value as TemplateDesign['canvas']['fontFamily'] } }))}><option>Arial</option><option>Georgia</option><option>Verdana</option></select></label></div><div className="nte-block-list">{design.blocks.map((block, index) => <article className="nte-block" key={block.id}><div className="nte-block-toolbar"><strong>{blockLabel(block)}</strong><div><button type="button" aria-label={`Move ${blockLabel(block)} up`} onClick={() => onMove(index, -1)} disabled={index === 0}>↑</button><button type="button" aria-label={`Move ${blockLabel(block)} down`} onClick={() => onMove(index, 1)} disabled={index === design.blocks.length - 1}>↓</button><button type="button" aria-label={`Remove ${blockLabel(block)}`} onClick={() => onRemove(block.id)}>Remove</button></div></div><BlockFields block={block} onChange={(values) => onUpdate(block.id, values)} /></article>)}</div><div className="nte-add-blocks" aria-label="Add content block"><span>Add block</span>{(['heading', 'text', 'button', 'divider', 'spacer'] as const).map((type) => <button type="button" key={type} onClick={() => onAdd(type)}>+ {type[0].toUpperCase() + type.slice(1)}</button>)}</div></section>
}

function PreviewPanel({ subject, samples, variables, renderedPreview, previewWidth, onPreviewWidth, onSamples }: Readonly<{ subject: string; samples: Record<string, string>; variables: string[]; renderedPreview: string; previewWidth: 'desktop' | 'mobile'; onPreviewWidth(value: 'desktop' | 'mobile'): void; onSamples(value: React.SetStateAction<Record<string, string>>): void }>) {
  return <aside className="nte-preview-panel" aria-label="Email preview"><div className="nte-panel-heading"><div><span className="nte-eyebrow">Preview</span><h2>Inbox rendering</h2></div><PreviewWidth value={previewWidth} onChange={onPreviewWidth} label="Preview width" /></div><div className="nte-subject-preview"><span>Subject</span><strong>{substituteSubject(subject, samples) || 'No subject yet'}</strong></div><div className={`nte-preview-frame ${previewWidth}`}><iframe title="Rendered email preview" sandbox="" referrerPolicy="no-referrer" srcDoc={renderedPreview} /></div><section className="nte-sample-data"><h3>Preview values</h3>{variables.length === 0 && <p className="nte-muted">Add Mustache variables to preview runtime values.</p>}{variables.map((variable) => <label key={variable}><span>{variable}</span><input value={samples[variable] ?? ''} onChange={(event) => onSamples((current) => ({ ...current, [variable]: event.target.value }))} /></label>)}</section></aside>
}

function PreviewWidth({ value, onChange, label }: Readonly<{ value: 'desktop' | 'mobile'; onChange(value: 'desktop' | 'mobile'): void; label: string }>) {
  return <div className="nte-segmented" aria-label={label}><button type="button" className={value === 'desktop' ? 'selected' : ''} onClick={() => onChange('desktop')}>Desktop</button><button type="button" className={value === 'mobile' ? 'selected' : ''} onClick={() => onChange('mobile')}>Mobile</button></div>
}

function ColorField({ label, value, onChange }: { label: string; value: string; onChange(value: string): void }) { return <label>{label}<span className="nte-color-field"><input type="color" value={value} onChange={(event) => onChange(event.target.value)} /><code>{value}</code></span></label> }
function ColorSwatch({ value }: Readonly<{ value: string }>) { return <span className="nte-color-swatch"><span style={{ backgroundColor: value }} aria-hidden="true" /><code>{value}</code></span> }

function BlockFields({ block, onChange }: { block: EmailBlock; onChange(values: Record<string, unknown>): void }) {
  if (block.type === 'heading') return <div className="nte-block-fields"><label>Heading<textarea rows={2} value={block.text} onChange={(event) => onChange({ text: event.target.value })} /></label><label>Level<select value={block.level} onChange={(event) => onChange({ level: Number(event.target.value) })}><option value={1}>Heading 1</option><option value={2}>Heading 2</option></select></label><AlignmentField value={block.align} onChange={(align) => onChange({ align })} /></div>
  if (block.type === 'text') return <div className="nte-block-fields"><label>Text<textarea rows={4} value={block.text} onChange={(event) => onChange({ text: event.target.value })} /></label><AlignmentField value={block.align} onChange={(align) => onChange({ align })} /></div>
  if (block.type === 'button') return <div className="nte-block-fields nte-three-columns"><label>Button label<input value={block.label} onChange={(event) => onChange({ label: event.target.value })} /></label><label>Destination URL<input value={block.url} onChange={(event) => onChange({ url: event.target.value })} placeholder="https://… or {{actionUrl}}" /></label><AlignmentField value={block.align} onChange={(align) => onChange({ align })} /></div>
  if (block.type === 'spacer') return <label>Height in pixels<input type="number" min={8} max={80} value={block.height} onChange={(event) => onChange({ height: Number(event.target.value) })} /></label>
  return <p className="nte-muted">A subtle divider separates sections in the email.</p>
}

function AlignmentField({ value, onChange }: { value: 'left' | 'center' | 'right'; onChange(value: 'left' | 'center' | 'right'): void }) { return <label>Alignment<select value={value} onChange={(event) => onChange(event.target.value as 'left' | 'center' | 'right')}><option value="left">Left</option><option value="center">Center</option><option value="right">Right</option></select></label> }
function describeBlock(block: EmailBlock) { if (block.type === 'heading') return `Heading ${block.level} · ${block.align} · ${block.text}`; if (block.type === 'text') return `${block.align} · ${block.text}`; if (block.type === 'button') return `${block.align} · ${block.label} → ${block.url}`; if (block.type === 'spacer') return `${block.height}px high`; return 'Section divider' }
function blockLabel(block: EmailBlock) { return block.type[0].toUpperCase() + block.type.slice(1) }
function formatDateTime(value: string) { const date = new Date(value); return Number.isNaN(date.getTime()) ? value : date.toLocaleString(undefined, { dateStyle: 'medium', timeStyle: 'short' }) }
function sampleValue(variable: string) { if (variable === 'recipient.name') return 'Alex Tan'; if (variable.toLowerCase().includes('case')) return 'EM-202609-0000005'; if (variable.toLowerCase().includes('url')) return 'https://example.com/cases/EM-202609-0000005'; return `Sample ${variable}` }
function substituteSubject(value: string, samples: Record<string, string>) { return value.replace(/{{\s*([A-Za-z0-9_.-]+)\s*}}/g, (_token, variable: string) => samples[variable] ?? `{{${variable}}}`) }

export default EmailTemplateEditorPage
