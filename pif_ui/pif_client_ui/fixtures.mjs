export const tokens = Object.fromEntries(['pending', 'accepted', 'expired', 'closed', 'invalid'].map((state, index) => [state, String.fromCharCode(65 + index).repeat(43)]));
export const pending = { state: 'PENDING', clientName: 'Alex Tan', reference: 'PIF-2026-11-0001', accountMasked: '•••• 4881', noticeSentAt: '2026-11-17T01:14:00Z', expiresAt: '2026-12-01T15:59:00Z' };
export const accepted = { state: 'ACCEPTED', acceptedAt: '2026-11-17T02:30:00Z' };
export const fixtures = { [tokens.pending]: pending, [tokens.accepted]: accepted, [tokens.expired]: { state: 'EXPIRED' }, [tokens.closed]: { state: 'CLOSED' } };
