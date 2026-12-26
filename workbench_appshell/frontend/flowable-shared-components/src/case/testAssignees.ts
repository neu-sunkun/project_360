// Historical identity labels only. New selectable users come from the backend directory.
export const testAssignees = [
  { id: 'alice@example.test', name: 'Alice Tan' },
  { id: 'bob@example.test', name: 'Bob Lim' },
  { id: 'charlie@example.test', name: 'Charlie Wong' },
  { id: 'dana@example.test', name: 'Dana Lee' },
  { id: 'evelyn@example.test', name: 'Evelyn Goh' },
  { id: 'frank@example.test', name: 'Frank Chen' },
] as const

export function assigneeDisplayName(id: string) {
  if (id === 'system') return 'System'
  return testAssignees.find((user) => user.id === id || 'local-' + user.id.split('@')[0] === id)?.name
    || (/^[a-f0-9-]{32,36}$/i.test(id) ? 'A user' : id)
}
