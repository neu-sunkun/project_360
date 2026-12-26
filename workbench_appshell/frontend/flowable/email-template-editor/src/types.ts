export type BlockAlignment = 'left' | 'center' | 'right'

export interface HeadingBlock {
  id: string
  type: 'heading'
  text: string
  level: 1 | 2
  align: BlockAlignment
}

export interface TextBlock {
  id: string
  type: 'text'
  text: string
  align: BlockAlignment
}

export interface ButtonBlock {
  id: string
  type: 'button'
  label: string
  url: string
  align: BlockAlignment
}

export interface DividerBlock {
  id: string
  type: 'divider'
}

export interface SpacerBlock {
  id: string
  type: 'spacer'
  height: number
}

export type EmailBlock = HeadingBlock | TextBlock | ButtonBlock | DividerBlock | SpacerBlock

export interface TemplateDesign {
  schemaVersion: 1
  canvas: {
    backgroundColor: string
    contentBackgroundColor: string
    accentColor: string
    textColor: string
    fontFamily: 'Arial' | 'Georgia' | 'Verdana'
  }
  blocks: EmailBlock[]
}

export interface TemplateSummary {
  key: string
  latestVersion: number
  description?: string | null
  updatedAt: string
  hasDraft?: boolean
}

export interface TemplateDraft extends Omit<TemplateVersion, 'version' | 'channel'> {
  baseVersion?: number | null
  lockVersion: number
  updatedBy: string
  updatedAt: string
}

export interface SaveTemplateDraftRequest extends CreateTemplateVersionRequest {
  lockVersion: number
  baseVersion?: number | null
}

export interface TemplateVersion {
  key: string
  version: number
  channel: 'EMAIL'
  description?: string | null
  subject: string
  textBody: string
  htmlBody?: string | null
  createdBy: string
  createdAt: string
}

export interface CreateTemplateVersionRequest {
  description?: string
  subject: string
  textBody: string
  htmlBody: string
}

export interface EmailTemplateEditorProps {
  initialTemplateKey?: string
  initialVersion?: number
  apiBaseUrl?: string
  directoryApiBaseUrl?: string
  fetcher?: (input: string, init?: RequestInit) => Promise<Response>
}
