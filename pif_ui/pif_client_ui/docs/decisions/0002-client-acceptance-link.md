# 0002 - Public client acceptance through fragment links

## Decision

Replace the static preview with a public acceptance page. The email link carries a 43-character URL-safe bearer token in `#t=`, so it is not sent in the initial HTTP URL. Read the fragment once, remove it immediately with history.replaceState, retain it only in memory and validate its shape before any config/API request. Do not use login, cookies, local/session storage, token URL parameters or logging. Reopening the email link is required after a page reload.

The browser POSTs JSON `{token}` with credentials omitted to the gateway's public `/api/public/pif/acceptance/view` and `/accept` endpoints. View exposes identifying summary fields only while pending. Accepted, expired and closed screens do not retain/render that summary. The gateway owns authoritative expiry, availability, idempotency and acceptance evidence. The client cannot independently prove those outcomes.

Pending displays the named client, reference, masked account, notice sent and expiry times in Asia/Singapore. The full email is the record. Acceptance requires checking the email confirmation checkbox, followed by pressing Accept order; controls are disabled during submission. Unknown/network outcomes show a retry action that reads view before offering confirmation again, avoiding implicit resubmission. Terminal errors and rate limits use dedicated screens; API content is validated before rendering and React escapes text.

Runtime PIF_GATEWAY_ORIGIN generates both /config.json and the CSP connection allowlist in /tmp under the existing read-only, non-root nginx container. Allow only a validated HTTP(S) origin, self and that origin for connections, no frames, no referrer, and no-store for index/config. Preserve all other container hardening and hashed-asset caching. The gateway must allow the page origin through CORS. This supersedes ADR 0001's no-network, same-origin-framing and HTML-revalidation policies; its independent hosting choice remains.

## Development and verification

A MOCK_API=1 Vite-only middleware exposes synthetic pending, accepted, expired, closed and invalid fixtures. It never ships in the client bundle or nginx image. Playwright uses page.route mocks for API behavior and the real dev middleware for fixture-screen checks; cover 390/1280 px and both sides of the single 600 px breakpoint, keyboard focus/acceptance and retry reconciliation. No new runtime dependency is required.

## Consequences

The token grants access: forwarded links can be used by their recipient until the backend expires/closes them. Fragment stripping limits URL persistence but does not protect a compromised browser or malicious same-origin script. Reopening the email restores access after reload. No client-only acceptance record is created; service availability and durable evidence remain backend responsibilities. Production deployment requires HTTPS for the page and gateway and matching gateway CORS policy.
