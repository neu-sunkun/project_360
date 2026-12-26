import { defineConfig } from 'vitest/config';
export default defineConfig({
  root: new URL('.', import.meta.url).pathname.replace(/^\/([A-Za-z]:)/, '$1'),
  resolve: { dedupe: ['react', 'react-dom'] },
  test: { environment: 'jsdom', globals: true, include: ['shared/tests/**/*.test.tsx'],
    environmentOptions: { jsdom: { url: 'http://localhost:5193/' } } },
});
