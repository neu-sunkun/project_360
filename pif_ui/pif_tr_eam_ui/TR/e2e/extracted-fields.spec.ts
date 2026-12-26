import { test, expect } from '@playwright/test';
import { order } from './review.fixture';
import { mockReview } from './portal.mock';

for (const width of [390, 599, 601, 1099, 1101, 1440]) {
  test(`opens an order, edits notional and strike, and saves at ${width}px`, async ({ page }) => {
    await page.setViewportSize({ width, height: 1000 });
    const errors: string[] = [];
    page.on('pageerror', error => errors.push(error.message));
    page.on('console', message => { if (message.type() === 'error') errors.push(message.text()); });
    page.on('requestfailed', request => errors.push(request.url()));
    page.on('response', response => { if (response.status() >= 400) errors.push(`${response.status()} ${response.url()}`); });
    const state = await mockReview(page);
    const panel = page.getByRole('group', { name: 'Extracted fields' });
    await expect(panel.locator('input')).toHaveCount(8);
    await expect(panel.locator('label')).toHaveText([
      'Structure type *', 'Underlying asset(s)', 'Number of shares / notional', 'Initial spot reference price',
      'Strike level *', 'Tenor *', 'Coupon rate *', 'Client ID',
    ]);
    await expect(page.getByText('Filled in after an extraction, one set per client.')).toBeVisible();
    await expect(page.getByText(order.flags[0].message)).toBeVisible();
    await expect(page.getByRole('heading', { name: 'Instruction as received' })).toBeVisible();
    await expect(panel.getByLabel('Client ID')).toHaveValue('0123456');
    expect(await panel.locator('.extracted-grid').evaluate(element => getComputedStyle(element).gridTemplateColumns.split(' ').length))
      .toBe(width <= 600 ? 1 : width <= 1100 ? 2 : 4);
    await panel.getByLabel('Strike level').fill('90%');
    await expect(page.getByRole('button', { name: 'Save draft' })).toBeEnabled();
    await panel.getByLabel('Strike level').fill('95%');
    await expect(page.getByRole('button', { name: 'Save draft' })).toBeDisabled();
    expect(state.saved).toBeUndefined();
    await page.getByRole('button', { name: 'Preview emails' }).click();
    await expect(page.getByRole('region', { name: 'Email previews' })).toBeVisible();
    await panel.getByLabel('Number of shares / notional').fill('SGD 1,00');
    await expect(page.getByRole('button', { name: 'Save draft' })).toBeDisabled();
    await expect(panel.getByText(/Enter a number/)).toBeVisible();
    await expect(page.getByRole('region', { name: 'Email previews' })).toHaveCount(0);
    await panel.getByLabel('Number of shares / notional').fill('SGD 750,000.25');
    await panel.getByLabel('Strike level').fill('90%');
    await expect(page.getByRole('button', { name: 'Preview emails' })).toBeDisabled();
    await page.getByRole('button', { name: 'Save draft' }).click();
    await expect(page.getByText(/Revision 2/)).toBeVisible();
    await expect(page.getByRole('status')).toHaveText('Draft saved.');
    expect(state.saved).toEqual({ version: 1, clients: [{ accountNumber: '0123456', currency: 'SGD', amount: '750000.25',
      terms: { product: 'Equity note', strike: '90%', tenor: '6 months', coupon: '8%' },
      underlyings: [{ ticker: 'AAPL', name: 'Apple', spot: '200' }] }] });
    await expect(panel.getByRole('heading')).toHaveCount(0);
    await expect(panel.getByLabel('Strike level')).toHaveValue('90%');
    await expect(page.getByRole('button', { name: 'Save draft' })).toBeDisabled();
    await expect(page.getByRole('button', { name: 'Preview emails' })).toBeEnabled();
    expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true);
    await panel.getByLabel('Strike level').fill('89%');
    await expect(page.getByRole('status')).toBeEmpty();
    expect(errors).toEqual([]);
  });
}
