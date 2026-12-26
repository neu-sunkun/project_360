import { render, waitFor } from '@testing-library/react'
import { describe, expect, it, vi } from 'vitest'
import { DmnReadOnlyViewer } from './DmnReadOnlyViewer'

const viewer = vi.hoisted(() => ({
  importXML: vi.fn().mockResolvedValue({}),
  destroy: vi.fn(),
}))

vi.mock('dmn-js/lib/Viewer', () => ({
  default: class {
    importXML = viewer.importXML
    destroy = viewer.destroy
  },
}))

describe('published DMN viewer', () => {
  it('imports published XML read-only and destroys the viewer on unmount', async () => {
    const onError = vi.fn()
    const view = render(<DmnReadOnlyViewer xml={'<definitions id="published" />'} onError={onError} />)

    await waitFor(() => expect(viewer.importXML).toHaveBeenCalledWith('<definitions id="published" />'))
    expect(onError).not.toHaveBeenCalled()
    expect(view.getByLabelText('Published DMN decision table')).toBeInTheDocument()

    view.unmount()
    expect(viewer.destroy).toHaveBeenCalled()
  })
})
