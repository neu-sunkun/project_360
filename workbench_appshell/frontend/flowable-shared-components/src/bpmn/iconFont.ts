import fontUrl from 'bpmn-js/dist/assets/bpmn-font/font/bpmn.woff2?url'

let loaded: Promise<void> | undefined
// Font faces declared solely inside a Shadow DOM stylesheet are not reliably
// available to its pseudo-elements. Register the bundled font on the document.
export function ensureBpmnIconFont(): Promise<void> {
  if (typeof FontFace === 'undefined' || !document.fonts) return Promise.resolve()
  return loaded ??= new FontFace('bpmn', `url("${fontUrl}")`, { weight: 'normal', style: 'normal' }).load()
    .then((font) => { document.fonts.add(font) })
    .catch((error) => { loaded = undefined; throw error })
}
