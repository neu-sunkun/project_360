import assert from 'node:assert/strict';
import test from 'node:test';
import { orders } from '../src/orders.ts';
import { readRoute, reviewLink } from '../src/navigation.ts';
import { canPreviewApproval, initialFields } from '../src/review-model.ts';

test('review links preserve the selected order reference when opened directly', () => {
  for (const order of orders) {
    assert.deepEqual(readRoute(reviewLink(order.reference)), { kind: 'review', reference: order.reference });
  }
});

test('list and breadcrumb URLs resolve to the list; malformed routes do not', () => {
  for (const hash of ['', '#', '#/']) assert.deepEqual(readRoute(hash), { kind: 'list' });
  for (const hash of ['#/review/', '#/review/unknown', '#/review/PIF-20261022-0417/extra']) {
    assert.deepEqual(readRoute(hash), { kind: 'not-found' });
  }
});

test('unknown references do not resolve to an existing order', () => {
  const route = readRoute('#/review/PIF-20261022-9999');
  assert.equal(route.kind, 'review');
  assert.equal(orders.find((order) => order.reference === route.reference), undefined);
});

test('missing and whitespace-only knock-in barriers block preview approval', () => {
  const order = orders[0];
  const fields = initialFields(order);
  assert.equal(canPreviewApproval(order, fields), false);
  assert.equal(canPreviewApproval(order, { ...fields, barrier: '   ' }), false);
  assert.equal(canPreviewApproval(order, { ...fields, barrier: '70% of spot' }), true);
});

test('clearing any extracted field blocks preview approval', () => {
  const order = orders[1];
  const fields = initialFields(order);
  assert.equal(canPreviewApproval(order, fields), true);
  for (const key of Object.keys(fields)) {
    assert.equal(canPreviewApproval(order, { ...fields, [key]: '' }), false, key);
  }
});

test('unmatched clients remain blocked even after every field is completed', () => {
  const order = orders[2];
  assert.equal(canPreviewApproval(order, { ...initialFields(order), barrier: '70% of spot' }), false);
});
