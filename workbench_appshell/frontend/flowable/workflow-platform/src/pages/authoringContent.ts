import { ensureBpmnDiagram } from '../../../../flowable-shared-components/src/bpmn/ensureBpmnDiagram'
import type { AuthoringKind } from '../../../../flowable-shared-components/src/api/authoringTypes'

/** Compare XML content without treating formatting, attribute order or exporter metadata as edits. */
export function authoringContentKey(xml: string, kind: AuthoringKind): string {
  const prepared = kind === 'WORKFLOW' ? ensureBpmnDiagram(xml).xml : xml
  const document = new DOMParser().parseFromString(prepared, 'application/xml')
  if (document.getElementsByTagName('parsererror').length) return xml
  function elementKey(element: Element): unknown {
    const attributes = Array.from(element.attributes)
      .filter(attribute => attribute.namespaceURI !== 'http://www.w3.org/2000/xmlns/' &&
        !(element === document.documentElement && ['exporter', 'exporterVersion'].includes(attribute.localName)))
      .map(attribute => [attribute.namespaceURI ?? '', attribute.localName, attribute.value])
      .sort((a, b) => JSON.stringify(a).localeCompare(JSON.stringify(b)))
    const children = Array.from(element.childNodes).flatMap(node => {
      if (node.nodeType === Node.ELEMENT_NODE) return [elementKey(node as Element)]
      if ((node.nodeType === Node.TEXT_NODE || node.nodeType === Node.CDATA_SECTION_NODE) &&
          (node.textContent?.trim() || !element.children.length)) return [node.textContent ?? '']
      return []
    })
    return [element.namespaceURI ?? '', element.localName, attributes, children]
  }
  return JSON.stringify(elementKey(document.documentElement))
}
