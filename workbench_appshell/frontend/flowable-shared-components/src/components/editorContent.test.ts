import { waitFor } from '@testing-library/react'
import { expect, it, vi } from 'vitest'
import { observeEditorContent } from './editorContent'

it('ignores an older export that completes after a newer edit and stops on destruction', async () => {
  const exports: Array<(xml: string) => void> = []
  const save = vi.fn(() => new Promise<string>(resolve => exports.push(resolve)))
  const report = vi.fn()
  const observer = observeEditorContent(save, report, vi.fn())
  observer.changed()
  await waitFor(() => expect(exports).toHaveLength(1))
  observer.changed()
  await waitFor(() => expect(exports).toHaveLength(2))
  exports[1]('<latest />')
  await waitFor(() => expect(report).toHaveBeenLastCalledWith('<latest />'))
  exports[0]('<stale />')
  await Promise.resolve()
  expect(report).not.toHaveBeenCalledWith('<stale />')
  observer.changed();observer.destroy();report.mockClear()
  observer.changed()
  await new Promise(resolve => setTimeout(resolve, 5))
  expect(save).toHaveBeenCalledTimes(2)
  expect(report).not.toHaveBeenCalled()
})
