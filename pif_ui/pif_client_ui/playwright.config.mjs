import { defineConfig } from '@playwright/test';
export default defineConfig({
  testDir: './e2e',
  fullyParallel: true,
  reporter: 'line',
  use: { baseURL: 'http://127.0.0.1:5195', browserName: 'chromium', trace: 'retain-on-failure', screenshot: 'only-on-failure' },
  projects: [390, 599, 601, 640, 959, 961, 1280].map(width => ({ name: `${width}px`, use: { viewport: { width, height: width === 1280 ? 720 : 900 } } })),
  webServer: { command: 'npm run dev -- --port 5195 --strictPort', url: 'http://127.0.0.1:5195', env: { MOCK_API: '1' }, reuseExistingServer: false },
});
