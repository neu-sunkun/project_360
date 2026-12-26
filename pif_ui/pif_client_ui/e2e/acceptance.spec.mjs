import { test, expect } from '@playwright/test';
import { tokens, pending, accepted } from '../fixtures.mjs';

async function config(page) {
  await page.route('**/config.json', route => route.fulfill({ json: { apiBaseUrl: '' } }));
}
async function open(page, token = tokens.pending) {
  await page.goto(`/#t=${token}`);
  await expect(page).toHaveURL(/\/$/);
}
async function layout(page) {
  await expect(page.locator('footer')).toBeVisible();
  expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true);
  expect(await page.locator('body *').evaluateAll(elements => elements.filter(element => element.textContent.trim() && getComputedStyle(element).display !== 'none' && parseFloat(getComputedStyle(element).fontSize) < 16).map(element => element.tagName))).toEqual([]);
}
test('pending → keyboard confirm → accept → accepted', async ({ page }) => {
  await config(page);
  let acceptCalls = 0;
  let release;
  const accepting = new Promise(resolve => { release = resolve; });
  await page.route('**/api/public/pif/acceptance/*', async route => {
    const request = route.request();
    expect(request.method()).toBe('POST');
    expect(request.postDataJSON()).toEqual({ token: tokens.pending });
    expect(request.headers()['content-type']).toBe('application/json');
    expect(request.headers().cookie).toBeUndefined();
    if (request.url().endsWith('/accept')) {
      acceptCalls++;
      await accepting;
      await route.fulfill({ json: accepted });
    } else await route.fulfill({ json: pending });
  });
  await open(page);
  await expect(page.locator('header')).toContainText('Alex Tan');
  await expect(page.getByText(/17 November 2026.*09:14 SGT/)).toBeVisible();
  const button = page.getByRole('button', { name: 'Accept order' });
  await expect(button).toBeEnabled();
  expect(acceptCalls).toBe(0);
  await layout(page);
  if (page.viewportSize().width === 1280) {
    expect(await page.evaluate(() => document.documentElement.scrollHeight <= innerHeight)).toBe(true);
  }
  await page.keyboard.press('Tab');
  await expect(button).toBeFocused();
  await expect(button).toHaveCSS('outline-style', 'solid');
  await expect(button).toHaveCSS('outline-width', '4px');
  await page.keyboard.press('Enter');
  const yes = page.getByRole('button', { name: 'Yes, accept order' });
  await expect(yes).toBeFocused();
  await expect(yes).toHaveCSS('outline-width', '4px');
  await expect(page.getByRole('heading', { name: `Accept order ${pending.reference}?` })).toBeVisible();
  expect(acceptCalls).toBe(0);
  await layout(page);
  await page.keyboard.press('Enter');
  await expect(page.getByRole('button', { name: 'Accepting…' })).toBeDisabled();
  await expect(page.getByRole('button', { name: 'Go back' })).toBeDisabled();
  release();
  await expect(page.getByRole('heading', { name: 'Order accepted' })).toBeVisible();
  await expect(page.getByText(/17 November 2026.*10:30 SGT/)).toBeVisible();
  expect(acceptCalls).toBe(1);
  await layout(page);
});
for (const [state, heading] of [['ACCEPTED', 'Order accepted'], ['EXPIRED', 'This link has expired'], ['CLOSED', 'This order is no longer available']]) {
  test(`route mocked ${state}`, async ({ page }) => {
    await config(page);
    await page.route('**/api/public/pif/acceptance/view', route => route.fulfill({ json: state === 'ACCEPTED' ? accepted : { state } }));
    await open(page);
    await expect(page.getByRole('heading', { name: heading, exact: true })).toBeVisible();
    await expect(page.getByRole('button', { name: 'Accept order', exact: true })).toHaveCount(0);
    await expect(page.locator('header')).not.toContainText('Alex Tan');
    await layout(page);
  });
}
test('invalid token is removed with no API or config call', async ({ page }) => {
  const calls = [];
  page.on('request', req => { if (req.url().includes('/api/') || req.url().endsWith('/config.json')) calls.push(req.url()); });
  await open(page, 'bad-token');
  await expect(page.getByRole('heading', { name: 'Invalid link' })).toBeVisible();
  expect(calls).toEqual([]);
  await layout(page);
});
for (const status of [429, 500]) {
  test(`${status} → retry latest status`, async ({ page }) => {
    await config(page);
    let count = 0;
    await page.route('**/api/public/pif/acceptance/view', route => ++count === 1
      ? route.fulfill({ status, json: { code: status === 429 ? 'RATE_LIMITED' : 'INTERNAL_ERROR', message: 'Try later' } })
      : route.fulfill({ json: accepted }));
    await open(page);
    await expect(page.getByRole('alert')).toBeVisible();
    await layout(page);
    await page.getByRole('button', { name: 'Retry' }).click();
    await expect(page.getByRole('heading', { name: 'Order accepted' })).toBeVisible();
    expect(count).toBe(2);
  });
}
for (const [status, heading] of [[404, 'Invalid link'], [410, 'This link has expired'], [409, 'This order is no longer available']]) {
  test(`HTTP ${status} maps to terminal state`, async ({ page }) => {
    await config(page);
    await page.route('**/api/public/pif/acceptance/view', route => route.fulfill({ status, json: { code: 'LINK_ERROR', message: 'Unavailable' } }));
    await open(page);
    await expect(page.getByRole('heading', { name: heading, exact: true })).toBeVisible();
  });
}
test('accept network failure retries view without resubmitting', async ({ page }) => {
  await config(page);
  let views = 0;
  let accepts = 0;
  await page.route('**/api/public/pif/acceptance/*', route => {
    if (route.request().url().endsWith('/accept')) { accepts++; return route.abort(); }
    return route.fulfill({ json: ++views === 1 ? pending : accepted });
  });
  await open(page);
  await page.getByRole('button', { name: 'Accept order', exact: true }).click();
  await page.getByRole('button', { name: 'Yes, accept order' }).click();
  await expect(page.getByRole('alert')).toBeVisible();
  await page.getByRole('button', { name: 'Retry' }).click();
  await expect(page.getByRole('heading', { name: 'Order accepted' })).toBeVisible();
  expect(accepts).toBe(1);
  expect(views).toBe(2);
});
test('loading and malformed response', async ({ page }) => {
  await config(page);
  let release;
  const wait = new Promise(resolve => { release = resolve; });
  await page.route('**/api/public/pif/acceptance/view', async route => { await wait; await route.fulfill({ json: { state: 'ACCEPTED', acceptedAt: 'bad-date' } }); });
  await open(page);
  await expect(page.getByRole('heading', { name: 'Loading your order notice' })).toBeVisible();
  await layout(page);
  release();
  await expect(page.getByRole('heading', { name: 'Service temporarily unavailable' })).toBeVisible();
});
for (const [state, heading] of [['pending', 'Confirm receipt of your order notice'], ['accepted', 'Order accepted'], ['expired', 'This link has expired'], ['closed', 'This order is no longer available'], ['invalid', 'Invalid link']]) {
  test(`MOCK_API browser screen: ${state}`, async ({ page }) => {
    const errors = [];
    page.on('pageerror', error => errors.push(error.message));
    page.on('console', message => { if (message.type() === 'error') errors.push(message.text()); });
    page.on('requestfailed', request => errors.push(request.failure()?.errorText));
    const unexpectedResponses = [];
    page.on('response', response => { if (response.status() >= 400 && !(state === 'invalid' && response.status() === 404)) unexpectedResponses.push(response.status()); });
    await open(page, tokens[state]);
    await expect(page.getByRole('heading', { name: heading, exact: true })).toBeVisible();
    await layout(page);
    // A rejected invalid link deliberately produces a 404 console message in Chromium.
    expect(errors.filter(error => state !== 'invalid' || !error.includes('404'))).toEqual([]);
    expect(unexpectedResponses).toEqual([]);
  });
}


test('accepted view may omit its optional timestamp', async ({ page }) => {
  await config(page);
  await page.route('**/api/public/pif/acceptance/view', route => route.fulfill({ json: { state: 'ACCEPTED' } }));
  await open(page);
  await expect(page.getByRole('heading', { name: 'Order accepted' })).toBeVisible();
  await expect(page.locator('time')).toHaveCount(0);
});


test('Go back cancels without submission and returns focus', async ({ page }) => {
  await config(page);
  let acceptCalls = 0;
  await page.route('**/api/public/pif/acceptance/*', route => {
    if (route.request().url().endsWith('/accept')) acceptCalls++;
    return route.fulfill({ json: pending });
  });
  await open(page);
  const button = page.getByRole('button', { name: 'Accept order', exact: true });
  await button.click();
  await expect(page.getByRole('button', { name: 'Yes, accept order' })).toBeFocused();
  await page.getByRole('button', { name: 'Go back' }).click();
  await expect(button).toBeFocused();
  await expect(page.locator('.confirm-panel')).toHaveCount(0);
  expect(acceptCalls).toBe(0);
});

test('responsive columns and exact SGT date format', async ({ page }) => {
  await config(page);
  await page.route('**/api/public/pif/acceptance/view', route => route.fulfill({ json: pending }));
  await open(page);
  await expect(page.getByText('17 November 2026, 09:14 SGT', { exact: true })).toBeVisible();
  await expect(page.getByText('This link can be used once and is valid until')).toContainText('1 December 2026.');
  await expect(page.locator('dt')).toHaveText(['Reference', 'Account', 'Notice sent']);
  await expect(page.locator('.pending-card')).toHaveCSS('display', page.viewportSize().width <= 960 ? 'block' : 'grid');
  await layout(page);
});
