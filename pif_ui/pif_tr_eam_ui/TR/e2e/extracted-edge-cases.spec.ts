import { test, expect } from '@playwright/test';
import { order, multiClientOrder } from './review.fixture';
import { mockReview } from './portal.mock';

for (const width of [390, 1440]) {
  test.describe(`${width}px review edge cases`, () => {
    test.use({ viewport: { width, height: 1000 } });
    let errors: string[];
    test.beforeEach(({ page }) => {
      errors = [];
      page.on('pageerror', error => errors.push(error.message));
      page.on('console', message => { if (message.type() === 'error') errors.push(message.text()); });
      page.on('requestfailed', request => errors.push(request.url()));
      page.on('response', response => { if (response.status() >= 400) errors.push(`${response.status()} ${response.url()}`); });
    });
    test.afterEach(async ({ page }) => {
      expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true);
      expect(errors).toEqual([]);
    });

    test('share count with no currency displays and saves without an inline error', async ({ page }) => {
      const state = await mockReview(page, { ...order, clients: [{ ...order.clients[0], currency: null, amount: 10000 }] });
      const panel = page.getByRole('group', { name: 'Extracted fields' });
      const notional = panel.getByLabel('Number of shares / notional');
      await expect(notional).toHaveValue('10000');
      await notional.fill('10,000');
      await expect(notional).toHaveAttribute('aria-invalid', 'false');
      await expect(panel.locator('.field-warning')).toHaveCount(0);
      await page.getByRole('button', { name: 'Save draft' }).click();
      await expect(page.getByText(/Revision 2/)).toBeVisible();
      expect(state.saved?.clients).toMatchObject([{ accountNumber: '0123456', currency: null, amount: '10000', terms: order.clients[0].terms, underlyings: [{ ticker: 'AAPL', name: 'Apple', spot: '200' }] }]);
      await expect(notional).toHaveValue('10000');
      await expect(panel.locator('.field-warning')).toHaveCount(0);
    });

    test('blocking ownership flag prevents preview and approval but permits draft editing', async ({ page }) => {
      const message = 'Synthetic client is not registered under SYN-TR';
      await mockReview(page, { ...order, canSubmit: false,
        clients: [{ ...order.clients[0], registered: false, trCode: 'OTHER-TR' }],
        flags: [{ code: 'CLIENT_NOT_REGISTERED_TO_TR', field: null, message, blocking: true }] });
      await expect(page.getByText(message)).toBeVisible();
      await expect(page.getByRole('button', { name: 'Preview emails' })).toBeDisabled();
      await expect(page.getByRole('button', { name: 'Approve and send' })).toBeDisabled();
      const panel = page.getByRole('group', { name: 'Extracted fields' });
      await expect(panel.locator('input:enabled')).toHaveCount(8);
      await panel.getByLabel('Strike level').fill('90%');
      await expect(page.getByRole('button', { name: 'Save draft' })).toBeEnabled();
      await expect(page.getByRole('button', { name: 'Preview emails' })).toBeDisabled();
      await expect(page.getByRole('button', { name: 'Approve and send' })).toBeDisabled();
    });

    test('legacy clients render order-level terms and retain independent edits in a full replacement PUT', async ({ page }) => {
      const state = await mockReview(page, { ...order, clients: [order.clients[0], {
        ...order.clients[0], accountNumber: '0765432', name: 'Second synthetic client', currency: null, amount: 10000,
      }] });
      const panel = page.getByRole('group', { name: 'Extracted fields' });
      await expect(panel.locator('.extracted-grid')).toHaveCount(2);
      for (const block of await panel.locator('.extracted-grid').all()) await expect(block.locator('input')).toHaveCount(8);
      const strikes = panel.getByLabel('Strike level');
      await strikes.nth(0).fill('90%');
      await expect(strikes.nth(1)).toHaveValue('95%');
      const notionals = panel.getByLabel('Number of shares / notional');
      await notionals.nth(0).fill('SGD 600,000');
      await expect(notionals.nth(1)).toHaveValue('10000');
      await notionals.nth(1).fill('12,000');
      await expect(notionals.nth(0)).toHaveValue('SGD 600,000');
      await page.getByRole('button', { name: 'Save draft' }).click();
      await expect(page.getByText(/Revision 2/)).toBeVisible();
      expect(state.saved).toMatchObject({ version: 1, clients: [
        { accountNumber: '0123456', currency: 'SGD', amount: '600000', terms: { ...order.clients[0].terms, strike: '90%' } },
        { accountNumber: '0765432', currency: null, amount: '12000', terms: order.clients[0].terms }] });
      expect(state.saved).not.toHaveProperty('fields');
      await expect(strikes.nth(0)).toHaveValue('90%');
      await expect(strikes.nth(1)).toHaveValue('95%');
      await expect(notionals.nth(0)).toHaveValue('SGD 600000');
      await expect(notionals.nth(1)).toHaveValue('12000');
    });

    test('zero clients shows one block and saves edits as a complete client', async ({ page }) => {
      const state = await mockReview(page, { ...order, clients: [], canSubmit: false,
        flags: [{ code: 'NO_CLIENT', field: null, message: 'No registered client was found in the email', blocking: true }] });
      const panel = page.getByRole('group', { name: 'Extracted fields' });
      await expect(panel.locator('input')).toHaveCount(8);
      await expect(panel.getByLabel('Client ID')).toHaveValue('');
      await panel.getByLabel('Strike level').fill('90%');
      await page.getByRole('button', { name: 'Save draft' }).click();
      await expect(page.getByText(/Revision 2/)).toBeVisible();
      expect(state.saved).toMatchObject({ version: 1, clients: [{ accountNumber: '', currency: null, amount: null, terms: { ...order.clients[0].terms, strike: '90%' } }] });
      expect(state.saved).not.toHaveProperty('fields');
      await expect(panel.getByLabel('Client ID')).toHaveValue('');
    });

    test('three clients show independent eight-field sets and save only the second strike change', async ({ page }) => {
      const clientFlag = { code: 'READ_FROM_FREE_TEXT', field: multiClientOrder.clients[1].accountNumber, message: 'Second synthetic client terms read from free text', blocking: false };
      const state = await mockReview(page, { ...multiClientOrder, flags: [...order.flags, clientFlag] });
      const panel = page.getByRole('group', { name: 'Extracted fields' });
      const blocks = panel.locator('.extracted-client');
      await expect(blocks).toHaveCount(3);
      await expect(blocks.nth(1).getByText(clientFlag.message)).toBeVisible();
      await expect(blocks.nth(0).getByText(clientFlag.message)).toHaveCount(0);
      await expect(blocks.nth(2).getByText(clientFlag.message)).toHaveCount(0);
      await expect(page.getByText(clientFlag.message)).toHaveCount(1);
      await expect(panel.getByText(order.flags[0].message)).toHaveCount(0);
      await expect(page.getByText(order.flags[0].message)).toBeVisible();
      for (let index = 0; index < 3; index++) {
        const client = multiClientOrder.clients[index];
        await expect(blocks.nth(index).getByRole('heading')).toHaveText(`Client ${index + 1} of 3 · ${client.name}`);
        const expected = [client.terms.product, client.underlyings[0].ticker, `${client.currency} ${client.amount}`,
          client.underlyings[0].spot, client.terms.strike, client.terms.tenor, client.terms.coupon, client.accountNumber];
        expect(await blocks.nth(index).locator('input').evaluateAll(inputs => inputs.map(input => input.value))).toEqual(expected);
      }
      await blocks.nth(1).getByLabel('Strike level').fill('88%');
      await expect(blocks.nth(0).getByLabel('Strike level')).toHaveValue('95%');
      await expect(blocks.nth(2).getByLabel('Strike level')).toHaveValue('80%');
      await page.getByRole('button', { name: 'Save draft' }).click();
      await expect(page.getByText(/Revision 2/)).toBeVisible();
      expect(state.saved).toEqual({ version: 1, clients: multiClientOrder.clients.map((client, index) => ({
        accountNumber: client.accountNumber, currency: client.currency, amount: String(client.amount),
        terms: { ...client.terms, strike: index === 1 ? '88%' : client.terms.strike },
        underlyings: client.underlyings.map(({ ticker, name, spot }) => ({ ticker, name, spot })),
      })) });
      await expect(blocks.nth(1).getByLabel('Strike level')).toHaveValue('88%');
    });

    test('invalid values disable save and highlight only the affected block', async ({ page }) => {
      await mockReview(page, multiClientOrder);
      const blocks = page.locator('.extracted-client');
      const second = blocks.nth(1);
      const save = page.getByRole('button', { name: 'Save draft' });
      for (const [label, original] of [['Structure type', 'Fixed coupon note'], ['Strike level', '85%'], ['Tenor', '12 months'], ['Coupon rate', '10%']]) {
        await second.getByLabel(label).fill('');
        await expect(save).toBeDisabled();
        await expect(second.getByLabel(label)).toHaveAttribute('aria-invalid', 'true');
        await expect(blocks.nth(0).locator('.missing-input')).toHaveCount(0);
        await expect(blocks.nth(2).locator('.missing-input')).toHaveCount(0);
        await second.getByLabel(label).fill(original);
      }
      await second.getByLabel('Strike level').fill('88%');
      await second.getByLabel('Number of shares / notional').fill('USD 1,00');
      await expect(save).toBeDisabled();
      await second.getByLabel('Number of shares / notional').fill('USD 250000');
      await second.getByLabel('Initial spot reference price').fill('400, 500');
      await expect(save).toBeDisabled();
      await expect(second.getByLabel('Initial spot reference price')).toHaveAttribute('aria-invalid', 'true');
      await expect(blocks.nth(0).locator('.missing-input')).toHaveCount(0);
      await expect(blocks.nth(2).locator('.missing-input')).toHaveCount(0);
      await second.getByLabel('Initial spot reference price').fill('400');
      await expect(save).toBeEnabled();
    });

    test('submitted orders have disabled extracted inputs and Save', async ({ page }) => {
      await mockReview(page, { ...order, status: 'SUBMITTED', canSubmit: false });
      const panel = page.getByRole('group', { name: 'Extracted fields' });
      await expect(panel.locator('input:disabled')).toHaveCount(8);
      await expect(panel.locator('input:enabled')).toHaveCount(0);
      await expect(page.getByRole('button', { name: 'Save draft' })).toBeDisabled();
    });
  });
}
