export type ReviewOrder = {
  reference: string;
  client: string;
  product: string;
  received: string;
  receivedAt: string;
  check: string;
  status: 'warning' | 'success' | 'error';
};

export const orders: ReviewOrder[] = [
  { reference: 'PIF-20261022-0417', client: '[CLIENT A] · 7024881', product: 'Fixed coupon note', received: '22 Oct, 09:08', receivedAt: '2026-10-22T09:08:00+08:00', check: '1 field missing', status: 'warning' },
  { reference: 'PIF-20261022-0416', client: '[CLIENT B] · 7032037', product: 'Equity linked note', received: '22 Oct, 08:51', receivedAt: '2026-10-22T08:51:00+08:00', check: 'All fields read', status: 'success' },
  { reference: 'PIF-20261021-0409', client: 'Not matched', product: 'Dual currency investment', received: '21 Oct, 17:22', receivedAt: '2026-10-21T17:22:00+08:00', check: 'Client not under your code', status: 'error' },
];
