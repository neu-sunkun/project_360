// Uses an existing Playwright installation; never signs into Microsoft or records auth URLs.
const assert = require('node:assert/strict');
const { chromium } = require(process.env.PIF_PLAYWRIGHT_MODULE || 'playwright-core');

async function run() {
  const browser = await chromium.launch({ headless: true });
  try {
    for (const [portal, port] of [['tr', 5193], ['eam', 5192]]) {
      const origin = process.env[`PIF_E2E_ORIGIN_${portal.toUpperCase()}`] || `http://localhost:${port}`;
      const marker = `ENTRA_PIF_${portal.toUpperCase()}_RECENT`;
      for (const state of ['new', 'expired', 'idle']) {
        const context = await browser.newContext({ viewport: { width: 1440, height: 900 } });
        try {
          if (state !== 'new') await context.addCookies([{
            name: marker, value: String(Date.now() + (state === 'expired' ? -3600000 : 3600000)),
            url: origin, httpOnly: true, sameSite: 'Lax',
          }]);
          // Only the external destination is stubbed. Portal APIs and redirects remain real.
          await context.route('https://login.microsoftonline.com/**', route => route.fulfill({
            contentType: 'text/html', body: '<!doctype html><title>Microsoft stub</title><p>Authorization destination reached.</p>',
          }));
          const page = await context.newPage();
          let consoleErrors = 0, pageErrors = 0, failedRequests = 0, badResponses = 0;
          page.on('console', message => {
            if (message.type() === 'error' && !/Failed to load resource:.*401/.test(message.text())) consoleErrors++;
          });
          page.on('pageerror', () => pageErrors++);
          page.on('requestfailed', () => failedRequests++);
          page.on('response', response => {
            if (response.status() >= 400 && !(response.status() === 401 && new URL(response.url()).pathname.endsWith('/session'))) badResponses++;
          });
          const sessionResponse = page.waitForResponse(r => new URL(r.url()).pathname === `/api/portal/${portal}/session`);
          await page.goto(`${origin}/?journey=login`);
          const session = await sessionResponse;
          assert.equal(session.status(), 401);
          assert.equal((await session.json()).code, { new: 'SIGN_IN_REQUIRED', expired: 'SESSION_EXPIRED', idle: 'SIGN_IN_AGAIN' }[state]);
          await page.getByRole('heading', { name: `${portal.toUpperCase()} Login`, exact: true }).waitFor();
          const returnTo = '/?journey=login';
          const signIn = page.getByRole('link', { name: state === 'idle' ? 'Sign in again' : 'Sign in with Microsoft', exact: true });
          assert.equal(new URL(await signIn.getAttribute('href'), origin).searchParams.get('returnTo'), returnTo);
          assert.equal(await page.getByRole('button', { name: 'Sign in with other account', exact: true }).count(), state === 'idle' ? 1 : 0);
          if (state === 'expired') await page.getByText('Your session has ended. Please sign in with your password.', { exact: true }).waitFor();
          if (state === 'idle') await page.getByText('Your session timed out.', { exact: true }).waitFor();
          async function reachMicrosoft(action, prompt) {
            await action();
            await page.waitForURL(url => url.hostname === 'login.microsoftonline.com', { timeout: 10000 })
              .catch(() => { throw new Error(`${portal}/${state}: Microsoft redirect was blocked or missing`); });
            const destination = new URL(page.url());
            assert.ok(destination.pathname.endsWith('/authorize'));
            assert.deepEqual(destination.searchParams.getAll('prompt'), prompt ? [prompt] : []);
          }
          await reachMicrosoft(() => signIn.click(), state === 'expired' ? 'login' : null);
          if (state === 'idle') {
            await page.goto(`${origin}/?journey=login`);
            const form = page.locator('form');
            assert.equal(await form.getAttribute('method'), 'post');
            assert.equal(await form.getAttribute('action'), `/api/portal/${portal}/auth/switch`);
            assert.equal(await form.locator('input[name="returnTo"]').inputValue(), returnTo);
            const switchedResponse = page.waitForResponse(r => new URL(r.url()).pathname === `/api/portal/${portal}/auth/switch`);
            await reachMicrosoft(() => page.getByRole('button', { name: 'Sign in with other account', exact: true }).click(), 'select_account');
            const switched = await switchedResponse;
            assert.equal(switched.status(), 302);
            assert.equal(switched.request().method(), 'POST');
            assert.equal((await switched.request().allHeaders()).origin, origin);
            assert.equal(new URLSearchParams(switched.request().postData()).get('returnTo'), returnTo);
            assert.equal((await context.cookies(origin)).some(cookie => cookie.name === marker), false);
            await page.goto(origin);
            await page.getByRole('link', { name: 'Sign in with Microsoft', exact: true }).waitFor();
          }
          assert.equal(consoleErrors, 0, `${portal}/${state}: unexpected browser console error`);
          assert.equal(pageErrors, 0, `${portal}/${state}: uncaught browser error`);
          assert.equal(failedRequests, 0, `${portal}/${state}: failed network request`);
          assert.equal(badResponses, 0, `${portal}/${state}: unexpected HTTP error`);
          console.log(`PASS ${portal}/${state}: login card, redirect prompt, browser console and network${state === 'idle' ? ', native switch POST and marker cleared' : ''}`);
        } finally { await context.close(); }
      }
    }
  } finally { await browser.close(); }
}
run().catch(error => {
  // Assertion messages describe behavior only; do not dump browser URLs, headers or cookies.
  console.error(error instanceof assert.AssertionError ? error.message.replace(/https?:\/\/\S+/g, '[URL]') : 'FAIL: browser journey did not complete; inspect the flow without recording auth URLs.');
  process.exitCode = 1;
});
