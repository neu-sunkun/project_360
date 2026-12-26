export const order = {
  id: '11111111-1111-4111-8111-111111111111', reference: 'PIF-2026-11-0001',
  status: 'AWAITING_VERIFICATION', version: 1, trCode: 'SYN-TR', trName: 'Synthetic reviewer',
  caseId: null, caseNumber: null, processInstanceId: null, caseError: null, trEmail: 'reviewer@example.test',
  feeRemarks: null, submittedVersion: null, submittedBy: null, submittedAt: null,
  templateVersions: {}, returnNote: null, sentAt: null, history: [],
  email: { from: 'instructions@example.test', subject: 'Synthetic instruction', receivedAt: '2026-11-04T00:00:00Z', body: 'Please review the extracted values.' },
  fields: [
    { key: 'product', label: 'Product', value: 'Equity note', mandatory: true, internal: false },
    { key: 'strike', label: 'Strike', value: '95%', mandatory: true, internal: false },
    { key: 'tenor', label: 'Tenor', value: '6 months', mandatory: true, internal: false },
    { key: 'coupon', label: 'Coupon', value: '8%', mandatory: true, internal: false },
    { key: 'issuer', label: 'Issuer', value: 'Hidden issuer', mandatory: false, internal: false },
    { key: 'size', label: 'Quoted size', value: null, mandatory: false, internal: false },
    { key: 'side', label: 'Side', value: 'Hidden value', mandatory: false, internal: true },
  ].map(field => ({ ...field, source: field.value == null ? null : field.key === 'product' ? 'FREE_TEXT' : 'PASTED_QUOTE' })),
  underlyings: [{ ticker: 'AAPL', name: 'Apple', spot: '200', source: 'PASTED_QUOTE' }],
  clients: [{ accountNumber: '0123456', name: 'Synthetic client', registered: true, trCode: 'SYN-TR', email: 'client@example.test', ownership: null as string | null, currency: 'SGD' as string | null, amount: 500000,
    terms: { product: 'Equity note', strike: '95%', tenor: '6 months', coupon: '8%' },
    underlyings: [{ ticker: 'AAPL', name: 'Apple', spot: '200', source: 'PASTED_QUOTE' }] }],
  flags: [{ code: 'READ_FROM_FREE_TEXT', field: 'product' as string | null, message: 'Product was read from free text: check it', blocking: false }], canSubmit: true,
};

export const session = { name: 'Synthetic reviewer', portal: 'tr', authorized: true, csrf: 'synthetic-csrf',
  scope: 'SYN-TR', binding: 'synthetic-binding', workflowCommandsEnabled: true };

export function withValidation(detail: typeof order) {
  return { ...detail, canSubmit: detail.status === 'AWAITING_VERIFICATION' && !detail.flags.some(flag => flag.blocking) };
}

export const multiClientOrder = { ...order, clients: [order.clients[0],
  { ...order.clients[0], accountNumber: '0234567', name: 'Second synthetic client', currency: 'USD', amount: 250000,
    terms: { product: 'Fixed coupon note', strike: '85%', tenor: '12 months', coupon: '10%' },
    underlyings: [{ ticker: 'MSFT', name: 'Microsoft', spot: '400', source: 'PASTED_QUOTE' }] },
  { ...order.clients[0], accountNumber: '0345678', name: 'Third synthetic client', currency: 'EUR', amount: 75000,
    terms: { product: 'Reverse convertible', strike: '80%', tenor: '3 months', coupon: '6%' },
    underlyings: [{ ticker: 'NVDA', name: 'Nvidia', spot: '150', source: 'PASTED_QUOTE' }] },
] };
