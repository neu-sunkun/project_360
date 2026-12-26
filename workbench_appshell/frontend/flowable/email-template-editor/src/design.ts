import type { EmailBlock, TemplateDesign, TemplateVersion } from './types'

const MUSTACHE_VARIABLE = /{{\s*([A-Za-z0-9_.-]+)\s*}}/g

export function blockId(prefix: string) {
  const suffix = globalThis.crypto?.randomUUID?.() ?? Math.random().toString(36).slice(2)
  return `${prefix}-${suffix}`
}

export function starterDesign(): TemplateDesign {
  return {
    schemaVersion: 1,
    canvas: {
      backgroundColor: '#f3f5f8',
      contentBackgroundColor: '#ffffff',
      accentColor: '#b4232f',
      textColor: '#172033',
      fontFamily: 'Arial',
    },
    blocks: [
      { id: blockId('heading'), type: 'heading', text: 'Action required', level: 1, align: 'left' },
      { id: blockId('text'), type: 'text', text: 'Hello {{recipient.name}},\n\nCase {{caseNumber}} requires your attention.', align: 'left' },
      { id: blockId('button'), type: 'button', label: 'Open case', url: '{{actionUrl}}', align: 'left' },
    ],
  }
}

export function designFromVersion<T extends Pick<TemplateVersion, 'subject' | 'textBody' | 'htmlBody'>>(version: T): { design: TemplateDesign; migrated: boolean } {
  const embeddedDesign = version.htmlBody ? designFromHtml(version.htmlBody) : null
  if (embeddedDesign) {
    return { design: embeddedDesign, migrated: false }
  }
  const design = starterDesign()
  design.blocks = [
    { id: blockId('heading'), type: 'heading', text: version.subject, level: 1, align: 'left' },
    { id: blockId('text'), type: 'text', text: version.textBody, align: 'left' },
  ]
  return { design, migrated: true }
}

export function isTemplateDesign(value: unknown): value is TemplateDesign {
  if (!value || typeof value !== 'object') return false
  const candidate = value as Partial<TemplateDesign>
  return candidate.schemaVersion === 1 && Boolean(candidate.canvas) && Array.isArray(candidate.blocks)
}

export function defaultBlock(type: EmailBlock['type']): EmailBlock {
  switch (type) {
    case 'heading': return { id: blockId(type), type, text: 'Section heading', level: 2, align: 'left' }
    case 'text': return { id: blockId(type), type, text: 'Add your message here.', align: 'left' }
    case 'button': return { id: blockId(type), type, label: 'Call to action', url: '{{actionUrl}}', align: 'left' }
    case 'divider': return { id: blockId(type), type }
    case 'spacer': return { id: blockId(type), type, height: 24 }
  }
}

export function generatePlainText(design: TemplateDesign): string {
  return design.blocks.map((block) => {
    if (block.type === 'heading' || block.type === 'text') return block.text
    if (block.type === 'button') return `${block.label}: ${block.url}`
    if (block.type === 'divider') return '---'
    return ''
  }).filter(Boolean).join('\n\n')
}

export function generateEmailHtml(design: TemplateDesign): string {
  const { canvas } = design
  const font = `${canvas.fontFamily}, Arial, sans-serif`
  const blocks = design.blocks.map((block) => renderBlock(block, canvas.accentColor, canvas.textColor, font)).join('')
  return `<!doctype html><html><body style="margin:0;padding:0;background:${safeColor(canvas.backgroundColor, '#f3f5f8')};"><table role="presentation" width="100%" cellspacing="0" cellpadding="0" border="0" style="width:100%;background:${safeColor(canvas.backgroundColor, '#f3f5f8')};"><tr><td align="center" style="padding:32px 16px;"><table role="presentation" width="600" cellspacing="0" cellpadding="0" border="0" style="width:100%;max-width:600px;background:${safeColor(canvas.contentBackgroundColor, '#ffffff')};border-radius:8px;overflow:hidden;"><tr><td style="padding:36px;font-family:${font};color:${safeColor(canvas.textColor, '#172033')};">${blocks}</td></tr></table></td></tr></table></body></html>${designComment(design)}`
}

function designComment(design: TemplateDesign) {
  const encoded = encodeURIComponent(JSON.stringify(design)).replaceAll('-', '%2D')
  return `<!--workflow-template-design:v1:${encoded}-->`
}

function designFromHtml(html: string): TemplateDesign | null {
  const match = html.match(/<!--workflow-template-design:v1:([\s\S]*?)-->/)
  if (!match) return null
  try {
    const parsed: unknown = JSON.parse(decodeURIComponent(match[1]))
    return isTemplateDesign(parsed) ? structuredClone(parsed) : null
  } catch {
    return null
  }
}

function renderBlock(block: EmailBlock, accentColor: string, textColor: string, font: string): string {
  if (block.type === 'heading') {
    const size = block.level === 1 ? 28 : 21
    return `<h${block.level} style="margin:0 0 20px;font-family:${font};font-size:${size}px;line-height:1.25;color:${safeColor(textColor, '#172033')};text-align:${block.align};">${escapeHtml(block.text).replaceAll('\n', '<br>')}</h${block.level}>`
  }
  if (block.type === 'text') {
    return `<p style="margin:0 0 20px;font-family:${font};font-size:16px;line-height:1.6;color:${safeColor(textColor, '#172033')};text-align:${block.align};white-space:pre-line;">${escapeHtml(block.text).replaceAll('\n', '<br>')}</p>`
  }
  if (block.type === 'button') {
    return `<table role="presentation" cellspacing="0" cellpadding="0" border="0" align="${block.align}" style="margin:4px ${block.align === 'center' ? 'auto' : block.align === 'right' ? '0 0 auto' : 'auto 0 0'} 24px;"><tr><td bgcolor="${safeColor(accentColor, '#b4232f')}" style="border-radius:6px;"><a href="${escapeAttribute(safeUrl(block.url))}" style="display:inline-block;padding:13px 20px;font-family:${font};font-size:15px;font-weight:700;color:#ffffff;text-decoration:none;">${escapeHtml(block.label)}</a></td></tr></table>`
  }
  if (block.type === 'divider') {
    return '<table role="presentation" width="100%" cellspacing="0" cellpadding="0" border="0" style="margin:8px 0 24px;"><tr><td style="height:1px;background:#d9dee8;font-size:0;line-height:0;">&nbsp;</td></tr></table>'
  }
  return `<div style="height:${Math.max(8, Math.min(80, block.height))}px;line-height:${Math.max(8, Math.min(80, block.height))}px;">&nbsp;</div>`
}

export function variablesIn(subject: string, textBody: string, design: TemplateDesign): string[] {
  const source = `${subject}\n${textBody}\n${JSON.stringify(design.blocks)}`
  const variables = new Set<string>()
  for (const match of source.matchAll(MUSTACHE_VARIABLE)) variables.add(match[1])
  return [...variables].sort()
}

export function previewHtml(html: string, samples: Record<string, string>): string {
  // The sandbox also disables scripts, forms and top-level navigation. Place this
  // policy before template markup so previews cannot load remote tracking assets.
  const policy = '<meta http-equiv="Content-Security-Policy" content="default-src \'none\'; style-src \'unsafe-inline\'; img-src data:; base-uri \'none\'; form-action \'none\'">'
  return '<!doctype html>' + policy + html.replace(/^\s*<!doctype html>/i, '')
    .replace(MUSTACHE_VARIABLE, (_token, variable: string) => escapeHtml(samples[variable] ?? `{{${variable}}}`))
}

export function previewPlainText(text: string, samples: Record<string, string>): string {
  return previewHtml('<pre style="white-space:pre-wrap;overflow-wrap:anywhere">' + escapeHtml(text) + '</pre>', samples)
}

export function validateDesign(design: TemplateDesign): string[] {
  const issues: string[] = []
  if (design.blocks.length === 0) issues.push('Add at least one content block.')
  for (const block of design.blocks) {
    if ((block.type === 'heading' || block.type === 'text') && !block.text.trim()) issues.push('Heading and text blocks cannot be empty.')
    if (block.type === 'button' && (!block.label.trim() || !block.url.trim())) issues.push('Button label and URL are required.')
  }
  return [...new Set(issues)]
}

function safeColor(value: string, fallback: string) {
  return /^#[0-9a-f]{6}$/i.test(value) ? value : fallback
}

function safeUrl(value: string) {
  if (/^{{\s*[A-Za-z0-9_.-]+\s*}}$/.test(value)) return value
  return /^(https?:|mailto:)/i.test(value) ? value : '#'
}

function escapeHtml(value: string) {
  return value.replaceAll('&', '&amp;').replaceAll('<', '&lt;').replaceAll('>', '&gt;').replaceAll('"', '&quot;').replaceAll("'", '&#39;')
}

function escapeAttribute(value: string) {
  return escapeHtml(value).replaceAll('`', '&#96;')
}
