import {resolve} from 'node:path'
import {createRequire} from 'node:module'
import {pathToFileURL} from 'node:url'
import {flowableStyles} from '../frontend/flowable.styles.mjs'

// Dependencies remain installed once in the sibling frontend package.
const frontend = resolve(import.meta.dirname, '../frontend')
const dependencies = createRequire(resolve(frontend, 'package.json'))
const {defineConfig} = await import(pathToFileURL(dependencies.resolve('vite')).href)
const {default: react} = await import(pathToFileURL(dependencies.resolve('@vitejs/plugin-react')).href)

export default defineConfig({
  root: frontend, base: './', plugins: [react()],
  define: {'process.env.NODE_ENV': JSON.stringify('production')},
  resolve: {dedupe: ['react', 'react-dom', 'react-router', 'react-router-dom']},
  css: {postcss: {plugins: [flowableStyles()]}},
  build: {
    outDir: resolve(import.meta.dirname, 'dist'), emptyOutDir: true, assetsInlineLimit: Infinity,
    lib: {entry: resolve(import.meta.dirname, 'src/entry.tsx'), formats: ['es'], fileName: () => 'mount.js'},
    cssCodeSplit: false, rolldownOptions: {output: {entryFileNames: 'mount.[hash].js', codeSplitting: false}},
  },
})
