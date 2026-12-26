import DOMPurify from "dompurify";

export const EMAIL_PREVIEW_CSP = "default-src 'none'; script-src 'none'; style-src 'unsafe-inline'; img-src 'none'; font-src 'none'; connect-src 'none'; frame-src 'none'; object-src 'none'; base-uri 'none'; form-action 'none'";

// This document only enters a sandboxed srcDoc iframe, never the host DOM.
export function emailPreviewDocument(html, purifier = DOMPurify) {
  if (!html || !purifier.isSupported) return null;
  const root = purifier.sanitize(html, {
    USE_PROFILES: { html: true },
    WHOLE_DOCUMENT: true,
    RETURN_DOM: true,
    ADD_TAGS: ["style"],
    FORBID_TAGS: ["script", "iframe", "object", "embed", "link", "meta", "base", "form", "input", "button",
      "textarea", "select", "option", "img", "video", "audio", "source", "track"],
    FORBID_ATTR: ["src", "srcset", "href", "xlink:href", "action", "formaction", "poster", "background",
      "ping", "target", "download", "srcdoc", "data", "autofocus", "nonce"],
  });
  const head = root.querySelector("head");
  const policy = root.ownerDocument.createElement("meta");
  policy.setAttribute("http-equiv", "Content-Security-Policy");
  policy.setAttribute("content", EMAIL_PREVIEW_CSP);
  head.prepend(policy);
  return "<!doctype html>" + root.outerHTML;
}
