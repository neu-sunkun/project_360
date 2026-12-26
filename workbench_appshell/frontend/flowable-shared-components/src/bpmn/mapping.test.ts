import { describe, expect, it } from 'vitest'
import { parseMappings, serializeMappings } from './mapping'

describe('variable mappings', () => {
  it('round-trips explicit source and target mappings', () => {
    const serialized = serializeMappings([{ source: ' requestId ', target: ' childRequestId ' }])
    expect(parseMappings(serialized)).toEqual([{ source: 'requestId', target: 'childRequestId' }])
  })

  it('does not accept malformed mapping metadata', () => {
    expect(parseMappings('not json')).toEqual([])
    expect(parseMappings('{"source":"x"}')).toEqual([])
  })
})
