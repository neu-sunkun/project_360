import { expect, it } from 'vitest'
import { authoringContentKey } from './authoringContent'

it('ignores serialization formatting, namespace prefixes and exporter metadata', () => {
  const original = '<b:definitions xmlns:b="urn:bpmn" exporter="old"><b:task id="one" name="Approve" /></b:definitions>'
  const formatted = '<?xml version="1.0"?><definitions xmlns="urn:bpmn" exporter="new" exporterVersion="2">\n <task name="Approve" id="one"></task>\n</definitions>'
  expect(authoringContentKey(original, 'WORKFLOW')).toBe(authoringContentKey(formatted, 'WORKFLOW'))
  expect(authoringContentKey(original, 'WORKFLOW')).not.toBe(authoringContentKey(original.replace('Approve', 'Review'), 'WORKFLOW'))
})

it('preserves mappings, coordinates, dependency versions and literal text as changes', () => {
  for (const [before, after] of [['x="100"', 'x="101"'], ['version="1"', 'version="2"'], ['value="a"', 'value="b"']]) {
    expect(authoringContentKey(`<definitions><property ${before}/></definitions>`, 'WORKFLOW'))
      .not.toBe(authoringContentKey(`<definitions><property ${after}/></definitions>`, 'WORKFLOW'))
  }
  expect(authoringContentKey('<definitions><text> </text></definitions>', 'DECISION'))
    .not.toBe(authoringContentKey('<definitions><text></text></definitions>', 'DECISION'))
})
