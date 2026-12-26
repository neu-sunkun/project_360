import { describe, expect, it, vi } from 'vitest'
import { followChangeEvents } from './live'

describe('module change transport', () => {
  it('recognizes fragmented SSE invalidations and stops on abort', async () => {
    const lifetime = new AbortController()
    const encoder = new TextEncoder()
    const changed = vi.fn(() => lifetime.abort())
    const body = new ReadableStream<Uint8Array>({ start(controller) {
      controller.enqueue(encoder.encode(': heartbeat\n\nevent: cha'))
      controller.enqueue(encoder.encode('nge\r'))
      controller.enqueue(encoder.encode('\ndata: {"eventId":"fixture"}\r\n\r'))
      controller.enqueue(encoder.encode('\n'))
      controller.close()
    } })
    const fetcher = vi.fn(async () => new Response(body, { headers: { 'content-type': 'text/event-stream' } }))
    await followChangeEvents(fetcher, '/fixture', lifetime.signal, changed)
    expect(changed).toHaveBeenCalledTimes(1)
    expect(fetcher).toHaveBeenCalledTimes(1)
  })
  it('does not retry an unauthorized stream', async () => {
    const fetcher = vi.fn(async () => new Response(null, { status: 403 }))
    const changed = vi.fn()
    await followChangeEvents(fetcher, '/fixture', new AbortController().signal, changed)
    expect(fetcher).toHaveBeenCalledTimes(1)
    expect(changed).not.toHaveBeenCalled()
  })
})
