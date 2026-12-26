export interface VariableMapping {
  source: string
  target: string
}

export function parseMappings(value: unknown): VariableMapping[] {
  if (typeof value !== 'string' || value.length === 0) return []
  try {
    const parsed = JSON.parse(value) as unknown
    if (!Array.isArray(parsed)) return []
    return parsed.filter(
      (item): item is VariableMapping =>
        typeof item === 'object' &&
        item !== null &&
        typeof (item as VariableMapping).source === 'string' &&
        typeof (item as VariableMapping).target === 'string',
    )
  } catch {
    return []
  }
}

export function serializeMappings(mappings: VariableMapping[]): string {
  return JSON.stringify(mappings.map(({ source, target }) => ({ source: source.trim(), target: target.trim() })))
}
