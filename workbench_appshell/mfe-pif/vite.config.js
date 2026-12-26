import { defineConfig } from "vite";
import react from "@vitejs/plugin-react";

// No `shared`/`external` config anywhere here on purpose: React and
// ReactDOM get bundled straight into this file, so the shell needs zero
// knowledge of this package's dependency versions. The cost is a ~45KB
// gzip duplicate of React per remote - the trade-off for not negotiating
// a shared scope with the host.
//
// Output is content-hashed (mount.<hash>.js) and never overwritten -
// every build is a permanently-addressable, immutable artifact. The
// postbuild script (scripts/generate-manifest.mjs) computes its SRI hash
// and writes dist/manifest.json, which is the *only* mutable pointer -
// see mfe-pif/README.md for the release/rollback flow.
export default defineConfig({
  plugins: [react()],
  define: { "process.env.NODE_ENV": JSON.stringify("production") },
  build: {
    lib: {
      entry: "src/entry.jsx",
      formats: ["es"],
      fileName: () => "mount.js", // overridden by rollupOptions below
    },
    rollupOptions: {
      output: { entryFileNames: "mount.[hash].js", inlineDynamicImports: true },
    },
    outDir: "dist",
  },
  server: {
    port: 5174,
    cors: true, // manifest.json and the entry file are fetched cross-origin by the shell during local dev
  },
  preview: {
    port: 5174,
    cors: true, // `vite preview` (what actually serves dist/ for docker-compose/npm run dev) needs this too
  },
});
