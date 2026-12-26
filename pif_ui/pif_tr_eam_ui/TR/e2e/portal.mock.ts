import { expect, type Page } from '@playwright/test';
import { order, session, withValidation } from './review.fixture';

type Edit = { version: number; fields?: Record<string, string>;
  clients?: { accountNumber: string; currency: string | null; amount: string | null; terms: typeof order.clients[0]['terms']; underlyings: { ticker: string; name: string | null; spot: string | null }[] }[] };

export async function mockReview(page: Page, initial = order) {
  const state: { detail: typeof order; saved?: Edit } = { detail: withValidation(structuredClone(initial)) };
  await page.route('**/api/portal/tr/**', async route => {
    const path = new URL(route.request().url()).pathname;
    let body: unknown;
    if (path.endsWith('/session')) body = session;
    else if (path.endsWith('/fields')) {
      const edit: Edit = route.request().postDataJSON();
      state.saved = edit;
      expect(route.request().method()).toBe('PUT');
      expect(edit.version).toBe(state.detail.version);
      state.detail = withValidation({ ...state.detail, version: state.detail.version + 1,
        fields: state.detail.fields.map(field => Object.hasOwn(edit.fields ?? {}, field.key)
          ? { ...field, value: edit.fields![field.key], source: 'EDITED' } : field),
        clients: edit.clients ? edit.clients.map(client => ({
          ...state.detail.clients.find(previous => previous.accountNumber === client.accountNumber)!,
          ...client, amount: client.amount == null ? null : Number(client.amount),
          underlyings: client.underlyings.map(item => ({ ...item, source: 'EDITED' })),
        })) : state.detail.clients,
        flags: state.detail.flags.filter(flag => flag.code !== 'READ_FROM_FREE_TEXT' || !Object.hasOwn(edit.fields ?? {}, flag.field!)),
      });
      body = state.detail;
    } else if (path.endsWith('/preview')) body = { emails: [], problems: [], templateVersions: {} };
    else if (path.endsWith(order.id)) body = state.detail;
    else body = { items: [{ ...state.detail, product: 'Equity note', clientNames: state.detail.clients.map(client => client.name),
      receivedAt: order.email.receivedAt, blockingChecks: state.detail.flags.filter(flag => flag.blocking).length }], totalElements: 1 };
    await route.fulfill({ json: body });
  });
  await page.goto('/');
  await page.getByRole('link', { name: 'Review', exact: true }).click();
  await expect(page.getByRole('group', { name: 'Extracted fields' })).toBeVisible();
  return state;
}
