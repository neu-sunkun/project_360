import { describe, expect, it } from 'vitest';
import { initialExtractedFields, parseNotional, serializeExtractedFields, serializeUnderlyings } from '../../TR/src/extractedFields';
import { order, multiClientOrder } from '../../TR/e2e/review.fixture';

describe('extracted field edits', () => {
  it('omits an unchanged client list and sends independent terms on change', () => {
    const draft = initialExtractedFields(order);
    expect(serializeExtractedFields(order, draft)).toEqual({ version: 1 });
    draft.clients[0].strike = '90%';
    expect(serializeExtractedFields(order, draft)).toEqual({ version: 1, clients: [{
      accountNumber: '0123456', currency: 'SGD', amount: '500000',
      terms: { ...order.clients[0].terms, strike: '90%' },
      underlyings: [{ ticker: 'AAPL', name: 'Apple', spot: '200' }],
    }] });
  });
  it('preserves each other client when replacing the list', () => {
    const draft = initialExtractedFields(multiClientOrder);
    draft.clients[1].strike = '88%';
    draft.clients[1].spots = '410';
    const saved = serializeExtractedFields(multiClientOrder, draft).clients!;
    expect(saved.map(client => client.terms.strike)).toEqual(['95%', '88%', '80%']);
    expect(saved.map(client => client.underlyings[0].spot)).toEqual(['200', '410', '150']);
    expect(saved.map(client => client.underlyings[0].name)).toEqual(['Apple', 'Microsoft', 'Nvidia']);
  });
  it('keeps an unchanged empty list and creates a complete client when edited', () => {
    const empty = { ...order, clients: [] };
    const draft = initialExtractedFields(empty);
    expect(draft.clients[0]).toMatchObject({ accountNumber: '', notional: '' });
    expect(serializeExtractedFields(empty, draft)).toEqual({ version: 1 });
    draft.clients[0].accountNumber = '0123456';
    draft.clients[0].notional = '100';
    expect(serializeExtractedFields(empty, draft).clients![0]).toMatchObject({ accountNumber: '0123456', currency: null, amount: '100' });
  });
  it('does not replace client null terms or empty underlyings with order-level values', () => {
    const detail = { ...order, clients: [{ ...order.clients[0],
      terms: { product: null, strike: null, tenor: null, coupon: null }, underlyings: [] }] };
    expect(initialExtractedFields(detail).clients[0]).toMatchObject({ product: '', strike: '', tenor: '', coupon: '', assets: '', spots: '' });
  });
  it.each([
    ['SGD 500,000', { currency: 'SGD', amount: '500000' }],
    ['usd 1,234.50', { currency: 'USD', amount: '1234.50' }],
    ['2500', { currency: null, amount: '2500' }],
    ['0', { currency: null, amount: '0' }],
    ['', { currency: null, amount: null }],
    ['SGD 9007199254740993.12', { currency: 'SGD', amount: '9007199254740993.12' }],
  ])('parses %s without losing decimal precision', (input, expected) => {
    expect(parseNotional(input)).toEqual(expected);
  });
  it.each(['SGD', 'SGD 1,00', '-1', '12 shares', 'SGD 1e4', 'S$ 100', '1,000,', 'Infinity'])('rejects %s', input => {
    expect(() => parseNotional(input)).toThrow();
  });
  it('pairs tickers and spots by index and preserves existing names', () => {
    expect(serializeUnderlyings(' AAPL, MSFT ', '123.50, 400', [{ ticker: 'AAPL', name: 'Apple', spot: '100' }]))
      .toEqual([{ ticker: 'AAPL', name: 'Apple', spot: '123.50' }, { ticker: 'MSFT', name: null, spot: '400' }]);
    expect(serializeUnderlyings('AAPL, MSFT', '123,')).toEqual([
      { ticker: 'AAPL', name: null, spot: '123' }, { ticker: 'MSFT', name: null, spot: null },
    ]);
    expect(serializeUnderlyings('', '')).toEqual([]);
    expect(() => serializeUnderlyings('AAPL', '1,2')).toThrow();
    expect(() => serializeUnderlyings('AAPL,,MSFT', '1,2,3')).toThrow();
  });
});
