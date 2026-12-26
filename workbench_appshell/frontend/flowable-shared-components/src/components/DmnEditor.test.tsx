import { createRef } from 'react'
import { act, render, waitFor } from '@testing-library/react'
import { describe, expect, it, vi } from 'vitest'
import { DmnEditor, type DmnEditorHandle } from './DmnEditor'

const modeler = vi.hoisted(() => ({
  importXML: vi.fn().mockResolvedValue({}),
  saveXML: vi.fn().mockResolvedValue({ xml: '<definitions />' }),
  destroy: vi.fn(),
}))

vi.mock('dmn-js/lib/Modeler', () => ({
  default: class {
    importXML = modeler.importXML
    saveXML = modeler.saveXML
    destroy = modeler.destroy
  },
}))

describe('DMN editor adapter', () => {
  it('imports the blank decision and exports the edited XML', async () => {
    const ref = createRef<DmnEditorHandle>()
    const onError = vi.fn()
    const view = render(<DmnEditor ref={ref} xml={'<definitions id="blank" />'} onError={onError} />)

    await waitFor(() => expect(modeler.importXML).toHaveBeenCalledWith('<definitions id="blank" />'))
    let xml = ''
    await act(async () => { xml = await ref.current!.saveXml() })

    expect(xml).toBe('<definitions />')
    expect(modeler.saveXML).toHaveBeenCalledWith({ format: true })
    expect(onError).not.toHaveBeenCalled()
    view.unmount()
    expect(modeler.destroy).toHaveBeenCalled()
  })
})
