// Run against the released portals with an existing Playwright installation.
const assert = require('node:assert/strict');
const { chromium } = require(process.env.PIF_PLAYWRIGHT_MODULE || 'playwright-core');
const path = require('node:path');
const http = require('node:http');
const fs = require('node:fs');

const sizes = [320, 390, 399, 401, 599, 601, 768, 999, 1001, 1024, 1440]
  .map(width => ({ width, height: 900, label: String(width) }));
sizes.push({ width: 844, height: 390, label: '844x390' });
// A 720 CSS-pixel viewport at scale 2 exercises desktop-width reflow at 200%.
sizes.push({ width: 720, height: 450, scale: 2, label: '1440-at-200-percent' });
const states = process.env.PIF_RESPONSIVE_NEW_ONLY ? ['new'] : ['new', 'expired', 'idle'];
const failures = new Set();

async function run() {
  const browser = await chromium.launch({ headless: true });
  try {
    for (const [portal, port] of [['tr', 5193], ['eam', 5192]]) {
      const fixture = !!process.env.PIF_RESPONSIVE_DIST_FIXTURE;
      let stateCode;
      const base = path.resolve(portal.toUpperCase(), 'dist');
      const server = fixture && http.createServer((req, res) => {
        const pathname = new URL(req.url, 'http://localhost').pathname;
        if (pathname === `/api/portal/${portal}/session`) {
          res.writeHead(401, { 'content-type': 'application/json' });
          res.end(JSON.stringify({ code: stateCode, message: 'Sign in required' }));
          return;
        }
        const file = path.resolve(base, '.' + (pathname === '/' ? '/index.html' : pathname));
        if (!file.startsWith(base + path.sep) || !fs.existsSync(file)) { res.writeHead(404).end(); return; }
        res.writeHead(200, { 'content-type': file.endsWith('.js') ? 'text/javascript' : file.endsWith('.css') ? 'text/css' : 'text/html',
          'content-security-policy': "default-src 'self'; script-src 'self'; style-src 'self'; connect-src 'self'; form-action 'self'" });
        fs.createReadStream(file).pipe(res);
      });
      if (server) await new Promise(resolve => server.listen(0, '127.0.0.1', resolve));
      const origin = server ? `http://127.0.0.1:${server.address().port}` : `http://localhost:${port}`;
      try {
      for (const state of states) {
        stateCode = { new: 'SIGN_IN_REQUIRED', expired: 'SESSION_EXPIRED', idle: 'SIGN_IN_AGAIN' }[state];
        for (const size of sizes) {
          const context = await browser.newContext({
            viewport: { width: size.width, height: size.height }, deviceScaleFactor: size.scale || 1,
          });
          try {
            if (state !== 'new') await context.addCookies([{
              name: `ENTRA_PIF_${portal.toUpperCase()}_RECENT`,
              value: String(Date.now() + (state === 'expired' ? -3600000 : 3600000)),
              url: origin, httpOnly: true, sameSite: 'Lax',
            }]);
            const page = await context.newPage();
            const session = page.waitForResponse(r => new URL(r.url()).pathname === `/api/portal/${portal}/session`);
            await page.goto(origin);
            assert.equal((await (await session).json()).code, stateCode);
            await page.getByRole('heading', { name: `${portal.toUpperCase()} Login`, exact: true }).waitFor();
            const link = page.getByRole('link', { name: state === 'idle' ? 'Sign in again' : 'Sign in with Microsoft', exact: true });
            await link.waitFor();
            const controlNames = state === 'idle' ? ['link', 'button'] : ['link'];
            const metrics = await page.evaluate(() => {
              const card = document.querySelector('.login-card');
              const bounds = card.getBoundingClientRect();
              const controls = [...card.querySelectorAll('a,button')].map(control => {
                const box = control.getBoundingClientRect();
                return { width: box.width, height: box.height, left: box.left, right: box.right,
                  top: box.top, bottom: box.bottom };
              });
              return { viewport: document.documentElement.clientWidth, pageWidth: document.documentElement.scrollWidth,
                card: { left: bounds.left, right: bounds.right }, controls };
            });
            if (metrics.pageWidth > metrics.viewport + 1 || metrics.card.left < 0 || metrics.card.right > metrics.viewport + 1)
              failures.add(`${portal}/${state}/${size.label}: horizontal overflow`);
            metrics.controls.forEach((control, i) => {
              if (control.left < 0 || control.right > metrics.viewport + 1 || control.width <= 0 || control.height <= 0)
                failures.add(`${portal}/${state}/${size.label}: ${controlNames[i]} clipped`);
              if (control.width < 44 || control.height < 44)
                failures.add(`${portal}/${state}: ${controlNames[i]} touch target below 44px`);
              if (i && control.top < metrics.controls[i - 1].bottom)
                failures.add(`${portal}/${state}/${size.label}: actions overlap`);
            });
            await page.keyboard.press('Tab');
            assert.equal(await link.evaluate(el => el === document.activeElement), true, `${portal}/${state}: sign-in keyboard focus`);
            if (state === 'idle') {
              const button = page.getByRole('button', { name: 'Sign in with other account', exact: true });
              await page.keyboard.press('Tab');
              assert.equal(await button.evaluate(el => el === document.activeElement), true, `${portal}/${state}: switch keyboard focus`);
              if (['320', '844x390', '1440', '1440-at-200-percent'].includes(size.label))
                await page.screenshot({ path: path.join('.local', 'login-session-release-20261112', `responsive-${portal}-${size.label}.png`), fullPage: true });
            }
          } finally { await context.close(); }
        }
        console.log(`Checked ${portal}/${state}: ${sizes.length} viewport and reflow configurations`);
      }
      } finally { if (server) await new Promise(resolve => server.close(resolve)); }
    }
  } finally { await browser.close(); }
  if (failures.size) throw new Error([...failures].join('\n'));
  console.log('PASS: no horizontal overflow, clipped or overlapping actions; keyboard focus and 44px targets verified');
}
run().catch(error => { console.error(error.message); process.exitCode = 1; });
