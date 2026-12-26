# Awaiting Approval

Local Docker hosting: http://localhost:5193/. See [DOCKER.md](DOCKER.md) for independent build/start/stop commands.

Standalone React and TypeScript recreation of the supplied TR review-page screenshot. The browser title is Awaiting Approval; the visible heading is Awaiting your review, matching the reference.

## Run locally

Use Node.js 22.12 or newer:

```powershell
cd C:\Projects\WorkflowSystem\DEV\PIF_TR_EAM_UI\TR
npm ci
npm run dev
```

Open the local URL printed by Vite. Run `npm run build` to type-check and produce static files in `dist/`. Run `npm run preview` to inspect the production build locally.

The initial view reproduces the three sample orders awaiting review. Tabs switch local views; the other tabs show preview/empty states, and the awaiting acceptance count of four is fixed reference-image content.

Each Review link opens `#/review/<order-reference>` with that row's details. The review page reproduces the instruction panel, editable extracted fields, read-only Client/EAM fields, missing Knock-in barrier warning and action buttons from the supplied second screenshot. Use the Order notices breadcrumb or browser Back to return. Direct links and refresh retain the selected order; unknown references show Order not found. Edits are temporary and reset when leaving the review page.

The missing-field sample blocks Approve and send until every field has text. Clearing any extracted field also blocks the action. The unmatched-client sample stays blocked even after fields are completed. These are mockup presentation checks, not financial validation or backend authorization. The all-fields-read sample uses a fixed `[BARRIER]` placeholder to represent its read value. Approve and send and Return for correction only show explicit preview messages; they do not submit, persist, approve, return, or send anything. The original email panel is sample text, not an actual mailbox message.

Run `npm test` on Node.js 22.18 or newer for navigation and form-guard checks. Production builds continue to use `npm run build`.

All references, client details, dates, check badges, counts and explanatory wording are fixed screenshot examples. Mailbox extraction, sender/client checks, approval, Entra authentication and TR ownership scoping are not implemented. No API calls or browser storage are used. Shared sample orders live in `src/orders.ts`; the detail page is in `src/ReviewPage.tsx` and appearance is in `src/styles.css`.
