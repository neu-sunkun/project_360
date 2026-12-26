const channel = 'workbench-ui-app-v1'
let nextId = 0
const pending = new Map<number, { resolve: (response: Response) => void; reject: (error: Error) => void; timer: ReturnType<typeof setTimeout> }>()

window.addEventListener('message', (event) => {
  if (event.origin !== window.location.origin || event.source !== window.parent || event.data?.channel !== channel || event.data?.type !== 'RESPONSE') return
  const request = pending.get(event.data.id)
  if (!request) return
  pending.delete(event.data.id)
  clearTimeout(request.timer)
  request.resolve(new Response(event.data.body == null ? null : JSON.stringify(event.data.body), {
    status: event.data.status,
    headers: { 'Content-Type': 'application/json' },
  }))
})

export const workbenchFetch: typeof fetch = (input, init) => new Promise((resolve, reject) => {
  if (window.parent === window) {
    reject(new Error('Open Email Templates from Workbench to use its authenticated API connection.'))
    return
  }
  const id = ++nextId
  const timer = setTimeout(() => {
    pending.delete(id)
    reject(new Error('Workbench API connection timed out.'))
  }, 30_000)
  pending.set(id, { resolve, reject, timer })
  window.parent.postMessage({
    channel, type: 'REQUEST', id, url: String(input), method: init?.method ?? 'GET',
    headers: init?.headers, body: init?.body,
  }, window.location.origin)
})
