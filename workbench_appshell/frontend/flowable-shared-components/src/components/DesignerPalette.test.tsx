import { render, screen } from '@testing-library/react'
import { describe, expect, it } from 'vitest'
import { DesignerPalette } from './DesignerPalette'

describe('platform BPMN palette', () => {
  it('exposes Phase 1 elements and keeps Phase 2 queue activity out', () => {
    render(<DesignerPalette modeler={null} />)
    expect(screen.getByRole('button', { name: /reusable flow/i })).toBeInTheDocument()
    expect(screen.getByRole('button', { name: /internal activity/i })).toBeInTheDocument()
    expect(screen.getByRole('button', { name: /business rule/i })).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: /send task/i })).not.toBeInTheDocument()
    expect(screen.queryByRole('button', { name: /queue activity/i })).not.toBeInTheDocument()
  })
})
