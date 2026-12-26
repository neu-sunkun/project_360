import { defineConfig } from 'vite';
import { tokens, fixtures, accepted } from './fixtures.mjs';

export default defineConfig({
  // 5173 is used by another local app.
  server: { port: 5194, strictPort: true },
  plugins: [{
    name: 'local-acceptance-api',
    apply: 'serve',
    configureServer(server) {
      const mock = process.env.MOCK_API === '1';
      const acceptedTokens = new Set();
      server.middlewares.use(async (req, res, next) => {
        if (req.url === '/config.json') {
          res.setHeader('Content-Type', 'application/json');
          res.setHeader('Cache-Control', 'no-store');
          res.end(JSON.stringify({ apiBaseUrl: mock ? '' : (process.env.PIF_GATEWAY_ORIGIN || 'http://127.0.0.1:4000') }));
          return;
        }
        if (!mock || !['/api/public/pif/acceptance/view', '/api/public/pif/acceptance/accept'].includes(req.url)) return next();
        res.setHeader('Content-Type', 'application/json');
        res.setHeader('Cache-Control', 'no-store');
        if (req.method !== 'POST') { res.statusCode = 405; res.end('{}'); return; }
        let body = '';
        for await (const chunk of req) { body += chunk; if (body.length > 1024) { res.statusCode = 413; res.end('{}'); return; } }
        try {
          const { token } = JSON.parse(body);
          const fixture = typeof token === 'string' && /^[A-Za-z0-9_-]{43}$/.test(token) && Object.hasOwn(fixtures, token) ? fixtures[token] : undefined;
          if (!fixture || token === tokens.invalid) { res.statusCode = 404; res.end(JSON.stringify({ code: 'LINK_INVALID', message: 'Invalid link' })); return; }
          if (req.url.endsWith('/accept')) {
            if (fixture.state === 'EXPIRED' || fixture.state === 'CLOSED') {
              res.statusCode = fixture.state === 'EXPIRED' ? 410 : 409;
              res.end(JSON.stringify({ code: fixture.state === 'EXPIRED' ? 'LINK_EXPIRED' : 'ORDER_CLOSED', message: 'Link unavailable' }));
              return;
            }
            if (fixture.state === 'PENDING') acceptedTokens.add(token);
          }
          res.end(JSON.stringify(acceptedTokens.has(token) ? accepted : fixture));
        } catch { res.statusCode = 400; res.end('{}'); }
      });
    },
  }],
});
