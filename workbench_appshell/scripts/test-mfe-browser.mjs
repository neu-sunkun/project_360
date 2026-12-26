// Optional browser smoke test, not live Entra/Redshift E2E.
// Requires the listed built dist/ directories and external Playwright + browser.
// Example (PowerShell):
// $env:PLAYWRIGHT_MODULE_PATH = '<installed playwright package directory>'
// $env:MFE_TEST_BROWSER_PATH = '<chromium or Edge executable>'
// node scripts/test-mfe-browser.mjs
// Without those overrides, uses installed playwright and its Chromium browser.
import assert from "node:assert/strict";
import { createServer } from "node:http";
import { readFileSync } from "node:fs";
import { createRequire } from "node:module";
import { join } from "node:path";
import { fileURLToPath } from "node:url";

const require = createRequire(import.meta.url);
const { chromium } = require(process.env.PLAYWRIGHT_MODULE_PATH || "playwright");
const root = fileURLToPath(new URL("../", import.meta.url));
const packages = ["mfe-client360", "mfe-inhousesystems", "mfe-mastersearch", "mfe-reporting", "mfe-admin"];
const files = new Map();
for (const name of packages) {
  const manifest = JSON.parse(readFileSync(join(root, name, "dist/manifest.json"), "utf8"));
  files.set(`/${name}/manifest.json`, [JSON.stringify(manifest), "application/json"]);
  files.set(`/${name}/${manifest.entry}`, [readFileSync(join(root, name, "dist", manifest.entry)), "text/javascript"]);
}
files.set("/loader.js", [readFileSync(join(root, "frontend/src/modules/remoteLoader.js")), "text/javascript"]);
files.set("/theme.css", [readFileSync(join(root, "frontend/src/theme.css")), "text/css"]);
files.set("/bad/manifest.json", [JSON.stringify({ ...JSON.parse(files.get("/mfe-client360/manifest.json")[0]), contractVersion: 999 }), "application/json"]);
const fixture = `<!doctype html><html><head><link rel="stylesheet" href="/theme.css"></head><body>
<nav id="shell-sentinel">Shell navigation stays available</nav>
<table><tbody><tr id="outside-row" role="link"><td>Outside module</td></tr></tbody></table>
<div id="remote"></div><script type="module">
import { createRemoteLoader } from '/loader.js';
const loader = createRemoteLoader();
let current;
window.navigations = [];
window.requests = [];
window.unexpected = [];
window.breakProfile = false;
window.failDirectory = false;
const account = { accountId:'101', clientId:'201', clientName:'Fixture Client', fullName:'Fixture Client',
  accountName:'Fixture Account', accountNumber:'000101', accountStatus:'ACTIVE', accountCategory:'INDIVIDUAL',
  accountGroupCode:'IEQTY', idNumber:'TEST-ID', accountOpenDate:'2020-01-01' };
const jointAccount = { ...account, accountId:'301', accountNumber:'000301', accountName:'Joint fixture',
  accountCategory:'JOINT', linkedClients:[
    {clientId:'201',fullName:'Fixture Client',applicantNumber:1},
    {clientId:'202',fullName:'Second Applicant',applicantNumber:2}
  ] };
const keys = ['clientName','idNumber','accountName','accountNumber','accountStatus','accountCategory','accountId'];
function response(method, url, payload) {
  if (url === '/entra/groups') {
    if (window.failDirectory) throw Object.assign(new Error('private synthetic upstream details'), {response:{status:503,data:{code:'GRAPH_PERMISSION_DENIED'}}});
    return {source:'microsoft-graph',tenantId:'11111111-1111-4111-8111-111111111111',total:61,
      fetchedAt:'2026-10-13T00:00:00Z',cacheExpiresAt:'2026-10-13T00:05:00Z',cached:false,
      items:Array.from({length:61},(_,index)=>({id:'00000000-0000-4000-8000-'+String(index).padStart(12,'0'),
        displayName:index===0?'Administration Team':'Workbench Group '+index,
        securityEnabled:index%2===0,mailEnabled:index%3===0,groupTypes:index%3===0?['Unified']:[]}))};
  }
  if (url === '/client-information/source-status') return {enabled:true,connected:true,database:'fixture'};
  if (url.startsWith('/entra/groups/') && url.endsWith('/users')) {
    const groupId=url.split('/')[3];
    if(window.failDirectory) throw Object.assign(new Error('private synthetic upstream details'), {response:{status:503,data:{code:'GRAPH_PERMISSION_DENIED'}}});
    const deeper=groupId.endsWith('000000000088'), empty=groupId.endsWith('000000000099');
    const groups=empty?[]:[{id:'00000000-0000-4000-8000-'+(deeper?'000000000099':'000000000088'),displayName:deeper?'Deeper fixture':'Nested fixture'}];
    const items=empty?[]:Array.from({length:61},(_,index)=>({id:'10000000-0000-4000-8000-'+String(index).padStart(12,'0'),displayName:index===60?null:'Fixture User '+index,mail:index===60?null:'user'+index+'@example.test',userPrincipalName:index===60?null:'user'+index+'@example.test'}));
    return {source:'microsoft-graph',membership:'direct',tenantId:'11111111-1111-4111-8111-111111111111',group:{id:groupId,displayName:empty?'Deeper fixture':deeper?'Nested fixture':'Parent fixture'},items,total:items.length,groups,groupCount:groups.length,limitedProfileCount:empty?0:1,fetchedAt:'2026-10-13T00:00:00Z',cacheExpiresAt:'2026-10-13T00:05:00Z',cached:false};
  }
  if (url === '/client-information/account-categories') return ['INDIVIDUAL'];
  if (url === '/client-information/clients') return {items:[account]};
  if (url === '/client-information/clients/202') return {clientId:'202',fullName:'Second Applicant',
    accounts:[jointAccount],residenceCountry:'SG'};
  if (url.startsWith('/client-information/clients/')) return {clientId:'201', fullName:'Fixture Client',
    accounts:window.breakProfile ? {} : [account], residenceCountry:'SG'};
  if (url === '/client-information/accounts/301') return jointAccount;
  if (url.startsWith('/client-information/accounts/')) return account;
  if (url === '/master-search/columns') return keys.map(key=>({key,label:key,type:'string'}));
  if (url === '/master-search/favourites' || url === '/master-search/history') return [];
  if (url === '/master-search' && method === 'post') return {items:[{...account,__accountId:'101'}],
    columns:payload.resultColumns,totalCount:1,historySaved:true};
  if (url === '/inhouse-systems/pdpa/account-groups') return ['IEQTY'];
  if (url === '/inhouse-systems/pdpa/accounts' || /^\\/inhouse-systems\\/pdpa\\/clients\\/[^/]+\\/consents$/.test(url))
    return {items:[],hasPrevious:false,hasNext:false};
  if (url === '/reporting/reports') return {reports:[{key:'fixture',label:'Fixture report'}]};
  if (url === '/reporting/reports/fixture') return {columns:[{key:'clientName',label:'Client',type:'string',filterable:true,sortable:true}],
    defaultSort:{field:'clientName',dir:'asc'},description:'Fixture reporting data'};
  if (url === '/reporting/reports/fixture/data') return {rows:[{clientName:'Fixture Client'}],total:1};
  window.unexpected.push(method + ' ' + url);
  throw new Error('Unexpected synthetic API request');
}
const apiClient = Object.fromEntries(['get','post','put','patch','delete'].map(method=>[method, async (url,payload)=>{
  window.requests.push(method + ' ' + url);
  return {data:response(method,url,payload)};
}]));
window.openMfe = async (name, pathname, roles = ['sup']) => {
  const container = document.getElementById('remote');
  current?.unmount(container);
  const manifestUrl = new URL('/'+name+'/manifest.json',location.origin).href;
  const metadata = await fetch(manifestUrl).then(r=>r.json());
  current = await loader.load(manifestUrl,{moduleKey:metadata.moduleKey,basePath:metadata.basePath});
  current.mount(container,{apiClient,roles,pathname:pathname || metadata.basePath,
    navigate:target=>window.navigations.push(target)});
};
window.closeMfe = () => current?.unmount(document.getElementById('remote'));
window.rejectBadManifest = () => loader.load(new URL('/bad/manifest.json',location.origin).href);
window.fixtureReady = true;
</script></body></html>`;
files.set("/", [fixture, "text/html"]);
const server = createServer((request, response) => {
  const file = files.get(new URL(request.url, "http://localhost").pathname);
  if (!file) { response.writeHead(404); response.end(); return; }
  response.writeHead(200, { "Content-Type": file[1], "Cache-Control": "no-store" });
  response.end(file[0]);
});
await new Promise(resolve => server.listen(0, "127.0.0.1", resolve));
const origin = `http://127.0.0.1:${server.address().port}`;
let browser;
let checks = 0;
const failures = [];
async function check(name, action) {
  await action();
  checks++;
  console.log("PASS " + name);
}
try {
  browser = await chromium.launch({ headless: true, ...(process.env.MFE_TEST_BROWSER_PATH ? { executablePath: process.env.MFE_TEST_BROWSER_PATH } : {}) });
  const context = await browser.newContext();
  // Prevent accidental access to any live service from this test.
  await context.route("**/*", route => new URL(route.request().url()).origin === origin ? route.continue() : route.abort());
  const page = await context.newPage();
  page.on("pageerror", error => failures.push(error.message));
  page.setDefaultTimeout(10_000);
  await page.goto(origin);
  await page.waitForFunction(() => window.fixtureReady);
  const remote = page.locator("#remote");
  const open = (name, pathname, roles) => page.evaluate(({name,pathname,roles})=>window.openMfe(name,pathname,roles),{name,pathname,roles});

  await check("Client 360 list, Reset and cross-module navigation", async () => {
    await open("mfe-client360");
    await remote.getByText("Search client accounts across all account types and statuses.", { exact: true }).waitFor();
    await remote.getByRole("button", { name: "TEST-ID", exact: true }).click();
    assert.equal(await page.evaluate(()=>window.navigations.at(-1)), "/clients/360/client/201");
    await remote.getByRole("button", { name: "000101", exact: true }).click();
    assert.equal(await page.evaluate(()=>window.navigations.at(-1)), "/clients/360/account-details/101");
    assert.equal(await remote.getByRole("button", { name: /^(Fixture Client|Fixture Account)$/ }).count(), 0);
    await remote.getByLabel("Search clients or accounts").fill("000101");
    await remote.getByRole("button", { name: "Reset client search" }).click();
    assert.equal(await remote.getByLabel("Search clients or accounts").inputValue(), "");
  });
  await check("Client profile/compliance and account-details routes", async () => {
    await open("mfe-client360", "/clients/360/account/101");
    await remote.getByRole("tab", { name: "Compliance", exact: true }).click();
    await remote.getByRole("button", { name: "Create", exact: true }).waitFor();
    await open("mfe-client360", "/clients/360/account-details/101");
    await remote.getByRole("button", { name: "Open profile", exact: true }).click();
    assert.equal(await page.evaluate(()=>window.navigations.at(-1)), "/clients/360/client/201");
  });
  await check("Joint applicants can open their profiles and return to the joint account", async () => {
    await open("mfe-client360", "/clients/360/account-details/301");
    await remote.getByRole("button", { name: "Open profile for main applicant", exact: true }).click();
    assert.equal(await page.evaluate(()=>window.navigations.at(-1)), "/clients/360/client/201");
    await remote.getByRole("button", { name: "Open profile for applicant 2", exact: true }).click();
    assert.equal(await page.evaluate(()=>window.navigations.at(-1)), "/clients/360/client/202");
    await open("mfe-client360", "/clients/360/client/202");
    await remote.getByRole("heading", { name: "Second Applicant", exact: true }).waitFor();
    await remote.getByRole("tab", { name: "Accounts", exact: true }).click();
    await remote.getByRole("button", { name: "Joint fixture", exact: true }).click();
    assert.equal(await page.evaluate(()=>window.navigations.at(-1)), "/clients/360/account-details/301");
  });
  await check("Regulatory Services chooser has independent, responsive workspace cards", async () => {
    await open("mfe-inhousesystems");
    const chooser = remote.getByRole("group", { name: "Regulatory service workspaces" });
    assert.equal(await chooser.getByRole("button").count(), 6);
    assert.equal(await remote.locator(".ihs-system-number, .ihs-system-open, .ihs-intro-mark").count(), 0);
    await page.setViewportSize({ width: 1280, height: 900 });
    assert.equal(await chooser.evaluate(element => getComputedStyle(element).gridTemplateColumns.split(" ").length), 3);
    await page.setViewportSize({ width: 800, height: 900 });
    assert.equal(await chooser.evaluate(element => getComputedStyle(element).gridTemplateColumns.split(" ").length), 2);
    await page.setViewportSize({ width: 390, height: 844 });
    assert.equal(await chooser.evaluate(element => getComputedStyle(element).gridTemplateColumns.split(" ").length), 1);
    assert.ok(await page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth));
    await page.setViewportSize({ width: 1280, height: 900 });
    for (const system of ["CDB", "FATCA", "W8BEN", "RWS", "SIP"]) {
      await chooser.getByRole("button", { name: `Open ${system} workspace`, exact: true }).click();
      assert.equal(await page.evaluate(() => window.navigations.at(-1)), `/clients/inhouse-systems/${system.toLowerCase()}`);
      await remote.getByRole("heading", { name: `${system} workspace`, exact: true }).waitFor();
      await remote.getByRole("button", { name: "All regulatory services", exact: true }).click();
      assert.equal(await page.evaluate(() => window.navigations.at(-1)), "/clients/inhouse-systems");
      await chooser.waitFor();
    }
    await chooser.getByRole("button", { name: "Open PDPA workspace", exact: true }).focus();
    await page.keyboard.press("Enter");
    await remote.getByRole("tab", { name: "Accounts List", exact: true }).waitFor();
    assert.equal(await page.evaluate(() => window.navigations.at(-1)), "/clients/inhouse-systems/pdpa");
    await remote.getByRole("button", { name: "All regulatory services", exact: true }).click();
    await chooser.waitFor();
  });
  await check("PDPA list and read-only maintenance tabs remain available", async () => {
    await open("mfe-inhousesystems");
    await remote.getByRole("button", { name: "Open PDPA workspace", exact: true }).click();
    await remote.getByRole("tab", { name: "Accounts List", exact: true }).waitFor();
    for (const name of ["Create PDPA DNC Consent", "Edit PDPA DNC Consent", "Delete PDPA DNC Consent", "Reports", "Accounts List"]) {
      await remote.getByRole("tab", { name, exact: true }).click();
    }
    assert.equal(await remote.getByRole("alert").count(), 0);
  });
  await check("Master Search result links use hidden account ID", async () => {
    await open("mfe-mastersearch");
    await remote.getByPlaceholder("Use * for many characters, ? for one").fill("000*");
    await remote.getByRole("button", { name: "Run search", exact: true }).click();
    await remote.locator("tr[role=link]").waitFor();
    await remote.locator("tr[role=link]").click();
    assert.equal(await page.evaluate(()=>window.navigations.at(-1)), "/clients/360/account/101");
  });
  await check("Master Search hover is scoped and styles disappear on unmount", async () => {
    const outside = page.locator("#outside-row");
    const before = await outside.evaluate(element=>getComputedStyle(element).backgroundColor);
    await outside.hover();
    assert.equal(await outside.evaluate(element=>getComputedStyle(element).backgroundColor), before);
    const row = remote.locator("tr[role=link]");
    await row.hover();
    assert.equal(await row.evaluate(element=>getComputedStyle(element).backgroundColor), "rgb(223, 242, 237)");
    await page.evaluate(()=>window.closeMfe());
    assert.equal(await page.locator("style").count(), 0);
  });
  await check("Reporting catalogue/data mounts independently", async () => {
    await open("mfe-reporting");
    await remote.getByRole("cell", { name: "Fixture Client", exact: true }).waitFor();
  });
  await check("Incompatible manifest leaves mounted module/shell intact", async () => {
    const message = await page.evaluate(async()=>{
      try { await window.rejectBadManifest(); return null; } catch (error) { return error.message; }
    });
    assert.match(message, /Unsupported module contract/);
    assert.equal(await remote.getByRole("cell", { name: "Fixture Client", exact: true }).count(), 1);
    assert.equal(await page.locator("#shell-sentinel").count(), 1);
  });
  await check("React render failure stays local and retry recovers", async () => {
    await page.evaluate(()=>{ window.breakProfile = true; });
    await open("mfe-client360", "/clients/360/account/101");
    await remote.getByText("This module could not be displayed", { exact: true }).waitFor();
    await page.evaluate(()=>{ window.breakProfile = false; });
    await remote.getByRole("button", { name: "Reload module", exact: true }).click();
    await remote.getByRole("tab", { name: "Accounts", exact: true }).waitFor();
    await open("mfe-reporting");
    await remote.getByRole("cell", { name: "Fixture Client", exact: true }).waitFor();
  });
  await check("Administration loads complete directory, searches names/IDs and paginates", async () => {
    await open("mfe-admin");
    await remote.getByRole("status").filter({hasText:"Entra directory connected"}).waitFor();
    assert.equal(await remote.locator("tbody tr").count(), 50);
    await remote.getByRole("button", {name:"Next",exact:true}).click();
    assert.equal(await remote.locator("tbody tr").count(), 11);
    await remote.getByLabel("Search groups").fill("Workbench Group 60");
    assert.equal(await remote.locator("tbody tr").count(), 1);
    await remote.getByRole("cell", {name:"Workbench Group 60",exact:true}).waitFor();
    await remote.getByLabel("Search groups").fill("000000000001");
    await remote.getByRole("cell", {name:"Workbench Group 1",exact:true}).waitFor();
    await remote.getByRole("button", {name:"Reset filters",exact:true}).click();
    await remote.getByLabel("Group type", {exact:true}).selectOption("microsoft365");
    assert.equal(await remote.locator("tbody tr").count(), 21);
    await remote.getByRole("button", {name:"Reset filters",exact:true}).click();
    await remote.getByLabel("Rows per page").selectOption("25");
    assert.equal(await remote.locator("tbody tr").count(), 25);
  });
  await check("Administration errors are safe, retry recovers, and unmount removes styles", async () => {
    await page.evaluate(()=>{window.failDirectory=true;});
    await remote.getByRole("button", {name:"Refresh groups",exact:true}).click();
    await remote.getByRole("alert").getByText(/admin consent/).waitFor();
    assert.equal(await remote.locator("tbody tr").count(), 0);
    assert.equal((await remote.innerText()).includes("private synthetic upstream"), false);
    await page.evaluate(()=>{window.failDirectory=false;});
    await remote.getByRole("button", {name:"Retry",exact:true}).click();
    await remote.getByRole("status").filter({hasText:"Entra directory connected"}).waitFor();
    await page.setViewportSize({width:390,height:844});
    assert.ok(await page.evaluate(()=>document.documentElement.scrollWidth<=window.innerWidth));
    await page.setViewportSize({width:1280,height:900});
    await page.evaluate(()=>window.closeMfe());
    assert.equal(await page.locator(".mfe-admin style").count(), 0);
    assert.equal(await page.locator("#shell-sentinel").count(), 1);
  });
  await check("Administration non-supervisors do not call the Graph directory", async () => {
    const before=await page.evaluate(()=>window.requests.filter(request=>request.endsWith(' /entra/groups')).length);
    await open("mfe-admin", "/admin/access", ["user"]);
    await remote.getByText("This page is available to supervisors only.", {exact:true}).waitFor();
    const after=await page.evaluate(()=>window.requests.filter(request=>request.endsWith(' /entra/groups')).length);
    assert.equal(after,before);
  });
  await check("Administration group links open searchable, paged users and limited-profile notice", async () => {
    await open("mfe-admin");
    await remote.getByRole("link",{name:"Workbench Group 1",exact:true}).click();
    const path=await page.evaluate(()=>window.navigations.at(-1));
    assert.equal(path,"/admin/access/groups/00000000-0000-4000-8000-000000000001");
    await open("mfe-admin",path);
    await remote.getByRole("heading",{name:"Parent fixture",exact:true}).waitFor();
    assert.equal(await remote.locator("tbody tr").count(),50);
    await remote.getByRole("note").getByText(/User.ReadBasic.All/).waitFor();
    await remote.getByRole("button",{name:"Next",exact:true}).click();
    assert.equal(await remote.locator("tbody tr").count(),11);
    await remote.getByLabel("Search users").fill("user20@example.test");
    await remote.getByRole("cell",{name:"Fixture User 20",exact:true}).waitFor();
    assert.equal(await remote.locator("tbody tr").count(),1);
    await remote.getByRole("link",{name:"← Access Rights",exact:true}).click();
    assert.equal(await page.evaluate(()=>window.navigations.at(-1)),"/admin/access");
  });
  await check("Nested groups open at successive levels and group deep links reload correctly", async () => {
    await open("mfe-admin","/admin/access/groups/00000000-0000-4000-8000-000000000001");
    await remote.getByRole("tab",{name:/Nested groups/}).click();
    await remote.getByRole("link",{name:"Nested fixture",exact:true}).click();
    const child=await page.evaluate(()=>window.navigations.at(-1));
    await open("mfe-admin",child);
    await remote.getByRole("heading",{name:"Nested fixture",exact:true}).waitFor();
    await remote.getByRole("tab",{name:/Nested groups/}).click();
    await remote.getByRole("link",{name:"Deeper fixture",exact:true}).click();
    await open("mfe-admin",await page.evaluate(()=>window.navigations.at(-1)));
    await remote.getByRole("heading",{name:"Deeper fixture",exact:true}).waitFor();
    await remote.getByText(/no direct user members/).waitFor();
    await remote.getByRole("tab",{name:/Nested groups/}).click();
    await remote.getByText("This group has no directly nested groups.",{exact:true}).waitFor();
    await open("mfe-admin",child);
    await remote.getByRole("heading",{name:"Nested fixture",exact:true}).waitFor();
  });
  await check("Member errors retry safely; invalid and unprivileged links make no member request", async () => {
    await page.evaluate(()=>{window.failDirectory=true;});
    await remote.getByRole("button",{name:"Refresh users",exact:true}).click();
    await remote.getByRole("alert").getByText(/admin consent/).waitFor();
    assert.equal(await remote.locator("tbody tr").count(),0);
    await page.evaluate(()=>{window.failDirectory=false;});
    await remote.getByRole("button",{name:"Retry",exact:true}).click();
    await remote.getByRole("heading",{name:"Nested fixture",exact:true}).waitFor();
    const before=await page.evaluate(()=>window.requests.filter(request=>request.endsWith('/users')).length);
    await open("mfe-admin","/admin/access/groups/invalid");
    await remote.getByRole("heading",{name:"Group page unavailable",exact:true}).waitFor();
    await open("mfe-admin","/admin/access/groups/00000000-0000-4000-8000-000000000001",["user"]);
    await remote.getByText("This page is available to supervisors only.",{exact:true}).waitFor();
    assert.equal(await page.evaluate(()=>window.requests.filter(request=>request.endsWith('/users')).length),before);
  });
  assert.deepEqual(await page.evaluate(()=>window.unexpected), [], "All HTTP must stay on declared synthetic API fixtures");
  assert.deepEqual(failures, [], "No uncaught browser errors");
  console.log(`PASS ${checks} browser smoke checks; no live API/database calls`);
} finally {
  await browser?.close();
  await new Promise(resolve=>server.close(resolve));
}
