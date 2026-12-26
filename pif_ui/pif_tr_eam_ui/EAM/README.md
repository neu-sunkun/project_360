# Outstanding Notices

Local Docker hosting: http://localhost:5192/. See [DOCKER.md](DOCKER.md) for independent build/start/stop commands.

Standalone React and TypeScript recreation of the supplied EAM order notice screenshot. The page title is Outstanding Notices, as requested.

## Run locally

Use Node.js 22.12 or newer:

```powershell
cd C:\Projects\WorkflowSystem\DEV\PIF_TR_EAM_UI\EAM
npm ci
npm run dev
```

Open the local URL printed by Vite. Run `npm run build` to type-check and produce static files in `dist/`. Run `npm run preview` to inspect the production build locally.

The notice tabs and single/all-row checkboxes work locally. Accept selected is enabled when a notice is selected. Acceptance buttons display a static-preview message; they do not submit, persist or move notices to Accepted. The Accepted view contains an empty state.

All firm/client placeholders, dates, references, due badges and footer wording are fixed screenshot sample content. The footer describes the reference design's intended authenticated application; this static mockup implements no Entra login, firm scoping, business-day calculations or audit recording. There are no backend calls or browser storage. Update sample content in `src/App.tsx` and styling in `src/styles.css`.
