import type { ReviewOrder } from './orders';

export function initialFields(order: ReviewOrder) {
  return {
    product: order.product,
    issuer: '[ISSUER]',
    underlying: '[UNDERLYING BASKET]',
    notional: '[AMOUNT]',
    strike: '[STRIKE]% of spot',
    coupon: '[COUPON]% per annum',
    tenor: '[TENOR]',
    barrier: order.status === 'success' ? '[BARRIER]' : '',
  };
}

export type ReviewFields = ReturnType<typeof initialFields>;

// These are presentation guards for sample data, not approval authorization.
export function canPreviewApproval(order: ReviewOrder, fields: ReviewFields) {
  return order.status !== 'error' && Object.values(fields).every((value) => value.trim().length > 0);
}
