import { fileURLToPath } from 'node:url'

export default {
  testDir: fileURLToPath(new URL('.', import.meta.url)),
  testMatch: ['task-actions.spec.mjs', 'awaiting-publication.spec.mjs', 'service-task-user-proof.spec.mjs'],
  reporter: 'line',
  outputDir: fileURLToPath(new URL('../../../node_modules/.cache/task-actions-results', import.meta.url)),
  use: { baseURL: 'http://127.0.0.1:5197', browserName: 'chromium', trace: 'retain-on-failure' },
  projects: [
    { name: 'mobile', use: { viewport: { width: 390, height: 844 } } },
    { name: 'desktop', use: { viewport: { width: 1440, height: 900 } } },
  ],
  webServer: { command: 'node serve.mjs', cwd: fileURLToPath(new URL('.', import.meta.url)), url: 'http://127.0.0.1:5197', timeout: 120000 },
}
