import { build, preview } from 'vite'
import react from '@vitejs/plugin-react'
import { fileURLToPath } from 'node:url'
import { flowableStyles } from '../../flowable.styles.mjs'

const root = fileURLToPath(new URL('.', import.meta.url))
const config = {
  configFile: false,
  root,
  plugins: [react(), {
    name: 'fixture-live-stream',
    configurePreviewServer(server) {
      server.middlewares.use((request, response, next) => {
        if (!request.url?.startsWith('/fixture-api/services/') || !request.headers.accept?.includes('text/event-stream')) {
          next()
          return
        }
        response.writeHead(200, { 'Content-Type': 'text/event-stream' })
        response.write(': connected\n\n')
      })
    },
  }],
  css: { postcss: { plugins: [flowableStyles()] } },
  resolve: { dedupe: ['react', 'react-dom', 'react-router', 'react-router-dom'] },
  build: {
    outDir: fileURLToPath(new URL('../../../node_modules/.cache/task-actions-e2e', import.meta.url)),
    emptyOutDir: true,
    rolldownOptions: { input: ['index.html', 'service-task-user-proof.html'].map(path => fileURLToPath(new URL(path, import.meta.url))) },
  },
  preview: { host: '127.0.0.1', port: 5197, strictPort: true },
}
await build(config)
await preview(config)
