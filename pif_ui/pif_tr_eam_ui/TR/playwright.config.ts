import { defineConfig } from '@playwright/test';

export default defineConfig({
  testDir: './e2e', reporter: 'line', outputDir: './node_modules/.playwright-results',
  use: { baseURL: 'http://127.0.0.1:5297', trace: 'off' },
  webServer: { command: 'npm run preview -- --port 5297 --strictPort', url: 'http://127.0.0.1:5297', reuseExistingServer: false },
});
