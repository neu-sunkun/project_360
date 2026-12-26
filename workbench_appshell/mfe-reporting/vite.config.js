import { defineConfig } from "vite";
import react from "@vitejs/plugin-react";

export default defineConfig({
  plugins: [react()],
  define: { "process.env.NODE_ENV": JSON.stringify("production") },
  build: {
    lib: { entry: "src/entry.jsx", formats: ["es"], fileName: () => "mount.js" },
    rollupOptions: { output: { entryFileNames: "mount.[hash].js", inlineDynamicImports: true } },
    outDir: "dist",
  },
  server: { host: "0.0.0.0", port: 5178, cors: true },
  preview: { host: "0.0.0.0", port: 5178, cors: true },
});
