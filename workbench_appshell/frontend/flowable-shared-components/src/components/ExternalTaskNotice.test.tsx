import { render, screen } from '@testing-library/react'
import { describe, expect, it } from 'vitest'
import { ExternalTaskNotice } from './ExternalTaskNotice'

describe('ExternalTaskNotice', () => {
  it('renders text only', () => {
    const { container } = render(<ExternalTaskNotice externalApplication="<b>PIF</b>" />)
    expect(screen.getByText('Handled in <b>PIF</b>')).toBeInTheDocument()
    expect(container.querySelector('b')).toBeNull()
  })
})
