import test from "node:test";
import assert from "node:assert/strict";
import { createServer } from "node:http";
import { readFileSync } from "node:fs";
import { createRequire } from "node:module";

test("Master Search / EAM browser workflow using synthetic data only", {
  skip: !process.env.PLAYWRIGHT_MODULE_PATH && "Set PLAYWRIGHT_MODULE_PATH to run the optional built-bundle browser test",
}, async t => {
  const { chromium } = createRequire(import.meta.url)(process.env.PLAYWRIGHT_MODULE_PATH);
  const manifest = JSON.parse(readFileSync(new URL("../dist/manifest.json", import.meta.url), "utf8"));
  const bundle = readFileSync(new URL(`../dist/${manifest.entry}`, import.meta.url));
  const fixture = `<!doctype html><html><head><style>body{margin:24px;font-family:Arial,sans-serif}</style></head><body><div id="root"></div><script type="module">
    import { mount, unmount } from '/bundle.js';
    window.calls=[];window.navigations=[];
    const keys=['clientName','idNumber','accountName','accountNumber','accountStatus','accountCategory'];
    const api={get:async(path,config)=>{
      window.calls.push({path,number:config?.params?.accountNumber});
      if(path==='/master-search/columns')return{data:keys.map(key=>({key,label:key}))};
      if(path==='/master-search/source-status')return{data:{enabled:true,connected:true,database:'fixture'}};
      if(path==='/master-search/favourites'||path==='/master-search/history')return{data:[]};
      if(path==='/master-search/eam'){
        const number=config.params.accountNumber;
        await new Promise(resolve=>setTimeout(resolve,number==='SLOW'?1500:350));
        if(number==='ERROR')throw{response:{status:503,data:{error:'PRIVATE SQL'}}};
        return{data:{matched:number==='000123'||number==='SLOW',items:number==='000123'||number==='SLOW'?[{
          account:{accountId:'101',accountNumber:number,accountName:number==='SLOW'?'Old account':'Fixture Account',dealerCode:'E001',accountGroupCode:'MARGIN',accountStatus:'CLOSED',accountOpenDate:'2020-01-01'},
          dealer:{code:'E001',name:'Fixture EAM',isActive:true,email:'dealer@example.test'}
        }]:[],message:'No EAM found for this Account Number'}};
      }
      throw Error('Unexpected API path');
    },post:async(path,body)=>({data:{items:[{__accountId:'101',accountNumber:'000123'}],columns:body.resultColumns,totalCount:1,historySaved:true}}),put:async()=>{},patch:async()=>{},delete:async()=>{}};
    mount(document.getElementById('root'),{apiClient:api,roles:['reviewer'],pathname:'/clients/master-search',navigate:path=>window.navigations.push(path)});
    window.closeMfe=()=>unmount(document.getElementById('root'));
  </script></body></html>`;
  const server = createServer((req, res) => {
    const js = req.url === "/bundle.js";
    res.writeHead(200, { "Content-Type": js ? "text/javascript" : "text/html" });
    res.end(js ? bundle : fixture);
  });
  await new Promise(resolve => server.listen(0, "127.0.0.1", resolve));
  const origin = `http://127.0.0.1:${server.address().port}`;
  let browser;
  try {
    browser = await chromium.launch({ headless: true, ...(process.env.MFE_TEST_BROWSER_PATH ? { executablePath: process.env.MFE_TEST_BROWSER_PATH } : {}) });
    const page = await browser.newPage({ viewport: { width: 1280, height: 900 } });
    page.setDefaultTimeout(5000);
    await page.route("**/*", route => new URL(route.request().url()).origin === origin ? route.continue() : route.abort());
    const errors = [];
    page.on("pageerror", error => errors.push(error.message));
    await page.goto(origin);
    await page.waitForTimeout(100);
    assert.deepEqual(errors, [], "Built module must load before exercising the workflow");
    const master = page.getByRole("tab", { name: "Master Search", exact: true });
    const eam = page.getByRole("tab", { name: "EAM Scanning", exact: true });
    const input = page.getByLabel("Account number", { exact: true });
    await t.test("existing search, inner tabs and results survive switching tools", async () => {
      await page.getByPlaceholder("Use * for many characters, ? for one").fill("000*");
      await page.getByRole("button", { name: "Run search", exact: true }).click();
      await page.locator("tr[role=link]").waitFor();
      await eam.click();
      assert.equal(await page.locator("tr[role=link]").isVisible(), false);
      await master.click();
      assert.equal(await page.getByPlaceholder("Use * for many characters, ? for one").inputValue(), "000*");
      assert.equal(await page.locator("tr[role=link]").isVisible(), true);
      await eam.click();
    });
    await t.test("automatic exact lookup preserves zeros and displays account and dealer", async () => {
      await input.fill("000123");
      await page.getByRole("button", { name: "Scanning…", exact: true }).waitFor();
      assert.equal(await page.getByRole("button", { name: "Scanning…", exact: true }).isDisabled(), true);
      await page.getByRole("heading", { name: "Fixture Account", exact: true }).waitFor();
      await page.getByText("Fixture EAM", { exact: true }).waitFor();
      if (process.env.EAM_SCREENSHOT_PATH) await page.screenshot({ path: process.env.EAM_SCREENSHOT_PATH, fullPage: true });
      assert.equal(await page.evaluate(() => window.calls.filter(call => call.path === '/master-search/eam').at(-1).number), "000123");
      await page.getByRole("button", { name: "View account details" }).click();
      assert.equal(await page.evaluate(() => window.navigations.at(-1)), "/clients/360/account-details/101");
    });
    await t.test("no-match message, retry and safe errors", async () => {
      await input.fill("NO-MATCH");
      await page.getByText("No EAM found for this Account Number", { exact: true }).waitFor();
      await input.fill("ERROR");
      await page.getByRole("alert").waitFor();
      assert.ok(!(await page.getByRole("alert").innerText()).includes("PRIVATE SQL"));
      await page.getByRole("button", { name: "Retry", exact: true }).click();
      await page.getByRole("button", { name: "Scanning…", exact: true }).waitFor();
    });
    await t.test("late responses cannot overwrite a new account or Reset", async () => {
      await input.fill("SLOW");
      await page.waitForFunction(() => window.calls.some(call => call.number === 'SLOW'));
      await input.fill("000123");
      await page.getByRole("heading", { name: "Fixture Account", exact: true }).waitFor();
      await page.waitForTimeout(800);
      assert.equal(await page.getByRole("heading", { name: "Old account", exact: true }).count(), 0);
      await page.getByRole("button", { name: "Reset", exact: true }).click();
      assert.equal(await input.inputValue(), "");
      await page.getByText("Ready to scan", { exact: true }).waitFor();
    });
    await t.test("keyboard tabs, narrow layout and style cleanup", async () => {
      await input.fill("000123");
      await page.getByRole("heading", { name: "Fixture Account", exact: true }).waitFor();
      await page.setViewportSize({ width: 390, height: 844 });
      assert.ok(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth));
      assert.equal(await page.locator(".eam-details-grid").evaluate(el => getComputedStyle(el).gridTemplateColumns.split(" ").length), 1);
      await eam.focus(); await page.keyboard.press("ArrowLeft");
      assert.equal(await master.getAttribute("aria-selected"), "true");
      await page.evaluate(() => window.closeMfe());
      assert.equal(await page.locator("#root style").count(), 0);
      assert.deepEqual(errors, []);
    });
  } finally { await browser?.close(); await new Promise(resolve => server.close(resolve)); }
});
