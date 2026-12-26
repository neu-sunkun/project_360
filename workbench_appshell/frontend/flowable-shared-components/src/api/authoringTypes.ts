import type { DependencyUpdate } from './types'
export type AuthoringKind = 'WORKFLOW' | 'DECISION'
export interface AuthoringAccess { id: string; editor: boolean; publisher: boolean; kind?: AuthoringKind }
export interface PersonalDraft {
  id: string; kind: AuthoringKind; definitionId: string; owner: string; baseVersion: number
  content: string; revision: number; state: 'DRAFT' | 'SUBMITTED' | 'PUBLISHED' | 'DISCARDED'
  note: string; publishedVersion: number | null; createdAt: string; updatedAt: string
}
export interface PersonalSnapshot {
  draft: PersonalDraft | null; reviewRevision: number; updates: DependencyUpdate[]; staleBase: boolean
  contentSha256: string; authors: string[]
  latestPublishedVersion?: number
}
export interface DraftCandidate {
  id: string; owner: string; revision: number; baseVersion: number; state: string; note: string
  updatedAt: string; staleBase: boolean; needsReview: boolean
}
export interface DraftRevision { revision: number; contentSha256: string; state: string; action: string; actor: string; occurredAt: string; note: string }
export interface AuthoringPage<T> { items: T[]; page: number; size: number; totalElements: number }
export interface XmlExport { filename: string; content: string; contentSha256: string }
export interface PersonalSummary { definitionId: string; draftId: string; revision: number; state: string; baseVersion: number; needsReview: boolean; staleBase?: boolean }
