import { cleanup, render, screen, within } from '@testing-library/react'
import { afterEach, describe, expect, it } from 'vitest'
import { CaseDataTable } from './CaseDataTable'

afterEach(cleanup)

describe('CaseDataTable', () => {
  it('renders case JSON as readable field and value tables', () => {
    render(<CaseDataTable data={{
      customer_name: 'Jane Client', amount: 5000, urgent: true, referenceId: null,
      contact: { email_address: 'jane@example.test', preferred: false },
      tags: ['Contract', 'Priority'], approvals: [{ approver_name: 'Manager One', level: 1 }],
    }} />)

    const table = screen.getByRole('table', { name: 'Case data' })
    expect(within(table).getByText('Customer Name')).toBeInTheDocument()
    expect(within(table).getByText('Jane Client')).toBeInTheDocument()
    expect(within(table).getByText('5,000')).toBeInTheDocument()
    expect(within(table).getByText('Urgent')).toBeInTheDocument()
    expect(within(table).getByText('Yes')).toBeInTheDocument()
    expect(within(table).getByText('Reference ID')).toBeInTheDocument()
    expect(within(table).getByText('Not provided')).toBeInTheDocument()
    expect(screen.getByRole('table', { name: 'Contact details' })).toHaveTextContent('Email Addressjane@example.testPreferredNo')
    expect(screen.getByRole('table', { name: 'Approvals item 1' })).toHaveTextContent('Approver NameManager OneLevel1')
    expect(within(table).getByText('Contract')).toBeInTheDocument()
    expect(within(table).getByText('Priority')).toBeInTheDocument()
  })

  it('shows a clear message when the case has no additional data', () => {
    render(<CaseDataTable data={{}} />)

    expect(screen.getByText('No case data was provided.')).toBeInTheDocument()
    expect(screen.queryByRole('table')).not.toBeInTheDocument()
  })
})
