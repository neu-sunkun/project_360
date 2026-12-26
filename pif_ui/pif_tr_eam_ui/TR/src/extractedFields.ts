import type { Detail } from '@pif/portal/api';

export const extractedFields = [
  ['product', 'Structure type'], ['assets', 'Underlying asset(s)'],
  ['notional', 'Number of shares / notional'], ['spots', 'Initial spot reference price'],
  ['strike', 'Strike level'], ['tenor', 'Tenor'], ['coupon', 'Coupon rate'], ['accountNumber', 'Client ID'],
] as const;

export function parseNotional(input: string): { currency: string | null; amount: string | null } {
  if (!input.trim()) return { currency: null, amount: null };
  const match = /^(?:([a-z]{3})\s*)?((?:\d{1,3}(?:,\d{3})+|\d+)(?:\.\d+)?)$/i.exec(input.trim());
  if (!match) throw new Error('Enter a number, optionally preceded by a three-letter currency (for example SGD 500,000).');
  return { currency: match[1]?.toUpperCase() ?? null, amount: match[2].replaceAll(',', '') };
}

export function serializeUnderlyings(assets: string, spots: string, previous: NonNullable<Detail['underlyings']> = []) {
  const tickers = assets.trim() ? assets.split(',').map(value => value.trim()) : [];
  const prices = spots.trim() ? spots.split(',').map(value => value.trim()) : [];
  if (tickers.some(ticker => !ticker) || prices.length > tickers.length) {
    throw new Error('Enter comma-separated tickers and their spot prices in the same order.');
  }
  return tickers.map((ticker, index) => ({ ticker,
    name: previous.find(item => item.ticker.toUpperCase() === ticker.toUpperCase())?.name ?? null,
    spot: prices[index] || null }));
}

export function initialExtractedFields(order: Detail) {
  const fallbackTerms = Object.fromEntries(['product', 'strike', 'tenor', 'coupon'].map(key => [key, order.fields.find(field => field.key === key)?.value ?? '']));
  return { clients: (order.clients.length ? order.clients : [{ accountNumber: '', currency: null, amount: null }]).map(client => {
    const existing = 'terms' in client ? client.terms : undefined;
    const underlyings = ('underlyings' in client ? client.underlyings : undefined) ?? order.underlyings ?? [];
    return { accountNumber: client.accountNumber,
      notional: [client.currency, client.amount].filter(value => value != null && value !== '').join(' '),
      product: existing ? existing.product ?? '' : fallbackTerms.product,
      strike: existing ? existing.strike ?? '' : fallbackTerms.strike,
      tenor: existing ? existing.tenor ?? '' : fallbackTerms.tenor,
      coupon: existing ? existing.coupon ?? '' : fallbackTerms.coupon,
      assets: underlyings.map(item => item.ticker).join(', '),
      spots: underlyings.map(item => item.spot ?? '').join(', '),
    };
  }) };
}

export function serializeExtractedFields(order: Detail, draft: ReturnType<typeof initialExtractedFields>) {
  const initial = initialExtractedFields(order);
  return { version: order.version,
    ...(JSON.stringify(draft.clients) !== JSON.stringify(initial.clients) ? {
      clients: draft.clients.map((client, index) => ({ accountNumber: client.accountNumber,
        ...parseNotional(client.notional),
        terms: { product: client.product, strike: client.strike, tenor: client.tenor, coupon: client.coupon },
        underlyings: serializeUnderlyings(client.assets, client.spots, order.clients[index]?.underlyings ?? order.underlyings),
      })),
    } : {}),
  };
}
