import { defineConfig } from 'vitest/config'
import react from '@vitejs/plugin-react'
export default defineConfig({
  plugins: [react()], base: './', define: { 'process.env.NODE_ENV': JSON.stringify('production') },
  build: { lib: { entry: 'src/entry.tsx', formats: ['es'] }, cssCodeSplit: false,
    rolldownOptions: { output: { entryFileNames: 'mount.[hash].js', codeSplitting: false } } },
  test: { environment: 'jsdom', setupFiles: ['src/testSetup.ts'], pool: 'threads',
    coverage: { provider: 'v8', reporter: ['text', 'lcov'], include: ['src/**/*.{ts,tsx}'], exclude: ['src/**/*.test.*', 'src/testSetup.ts'] } },
})
