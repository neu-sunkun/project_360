import { defineConfig } from "vite";

// No React plugin: this wrapper has no JSX, and React ships inside vendor/uam.js.
// One self-contained ES bundle, as the shell's Blob-URL loader requires.
export default defineConfig({
  define: { "process.env.NODE_ENV": JSON.stringify("production") },
  build: {
    lib: { entry: "src/entry.js", formats: ["es"], fileName: () => "mount.js" },
    rollupOptions: { output: { entryFileNames: "mount.[hash].js", inlineDynamicImports: true } },
    outDir: "dist",
  },
  server: { host: "0.0.0.0", port: 5179, cors: true },
  preview: { host: "0.0.0.0", port: 5179, cors: true },
});
