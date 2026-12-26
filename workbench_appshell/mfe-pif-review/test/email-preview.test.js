import test from "node:test";
import assert from "node:assert/strict";
import { JSDOM } from "jsdom";
import createDOMPurify from "dompurify";
import { emailPreviewDocument, EMAIL_PREVIEW_CSP } from "../src/emailPreviewDocument.js";

function preview(html) {
  const window = new JSDOM("").window;
  try { return new JSDOM(emailPreviewDocument(html, createDOMPurify(window))); }
  finally { window.close(); }
}

test("sanitized preview preserves email tables and strips active/external content", () => {
  const dom = preview('<html><head><style>.quote td { border: 1px solid navy; }</style></head><body onload="alert(1)">' +
    '<table class="quote"><tr><th colspan="2">Order</th></tr><tr><td>Amount</td><td>100</td></tr></table>' +
    '<script>parent.document.body.remove()</script><img src="https://tracker.invalid/pixel"><a href="https://tracker.invalid">link</a></body></html>');
  const d = dom.window.document;
  assert.equal(d.querySelector("th").colSpan, 2);
  assert.equal(d.querySelector("script,img,[href]"), null);
  assert.match(d.querySelector("style").textContent, /border/);
  assert.equal(d.querySelector("meta").content, EMAIL_PREVIEW_CSP);
  dom.window.close();
});

test("missing html produces no iframe document and leaves plain text fallback to the caller", () => {
  assert.equal(emailPreviewDocument(null), null);
  assert.equal(emailPreviewDocument("<table></table>", { isSupported: false }), null);
});
