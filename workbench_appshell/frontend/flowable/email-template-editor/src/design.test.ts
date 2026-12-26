import { describe, expect, it } from 'vitest'
import { designFromVersion, generateEmailHtml, generatePlainText, previewHtml, starterDesign, variablesIn } from './design'

describe('email template design', () => {
  it('generates email-safe table markup and a plain-text fallback', () => {
    const design = starterDesign()
    const html = generateEmailHtml(design)

    expect(html).toContain('role="presentation"')
    expect(html).toContain('{{caseNumber}}')
    expect(html).not.toContain('<script')
    expect(generatePlainText(design)).toContain('Case {{caseNumber}} requires your attention.')
  })

  it('discovers variables and substitutes preview-only sample data', () => {
    const design = starterDesign()
    expect(variablesIn('Case {{caseNumber}}', generatePlainText(design), design))
      .toEqual(['actionUrl', 'caseNumber', 'recipient.name'])
    expect(previewHtml('<p>{{recipient.name}}</p>', { 'recipient.name': 'Alex & Co' }))
      .toContain('<p>Alex &amp; Co</p>')
    expect(previewHtml('<img src="https://example.invalid/pixel">', {}))
      .toMatch(/Content-Security-Policy.*default-src 'none'.*img-src data:.*<img/)
  })

  it('does not generate executable links from unsupported URL schemes', () => {
    const design = starterDesign()
    const button = design.blocks.find((block) => block.type === 'button')
    if (!button || button.type !== 'button') throw new Error('starter button missing')
    button.url = 'javascript:{{actionUrl}}'

    expect(generateEmailHtml(design)).toContain('href="#"')
  })

  it('round-trips the visual source through generated HTML without API changes', () => {
    const design = starterDesign()
    const loaded = designFromVersion({
      key: 'workflow.test', version: 1, channel: 'EMAIL', subject: 'Test', textBody: 'Test',
      htmlBody: generateEmailHtml(design), createdBy: 'test', createdAt: '2026-09-25T00:00:00Z',
    })

    expect(loaded.migrated).toBe(false)
    expect(loaded.design).toEqual(design)
  })
})
