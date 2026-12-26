import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';

const root = new URL('../../', import.meta.url);
const read = path => readFileSync(new URL(path, root), 'utf8').replace(/\r\n/g, '\n');

const BASE_SECURITY_HEADERS = [
  ['X-Content-Type-Options', 'add_header X-Content-Type-Options "nosniff" always;'],
  ['X-Frame-Options', 'add_header X-Frame-Options "DENY" always;'],
  ['Strict-Transport-Security', 'add_header Strict-Transport-Security "max-age=31536000; includeSubDomains" always;'],
];
const EKS_CSP = "default-src 'self'; script-src 'self' blob:; style-src 'self' 'unsafe-inline'; img-src 'self' data:; font-src 'self' data:; connect-src 'self'; form-action 'self'; frame-ancestors 'none'; object-src 'none'; base-uri 'self'";
const LOCAL_CSP = "default-src 'self'; script-src 'self' blob:; style-src 'self' 'unsafe-inline'; img-src 'self' data:; font-src 'self' data:; connect-src 'self' http://localhost:5175 http://localhost:5176 http://localhost:5177 http://localhost:5178 http://localhost:5179 http://localhost:5183 http://127.0.0.1:3000; form-action 'self'; frame-ancestors 'none'; object-src 'none'; base-uri 'self'";
const CSP_HEADERS = ['Content-Security-Policy', 'Content-Security-Policy-Report-Only'];
const LOCATION_RE = /^    location (.+?) \{\n([\s\S]*?)^    \}$/gm;

function checkShellConfig(path, { upstream, excluded = upstream, cspHeader, expectedCsp, allowLocalhost = false }) {
  const text = read(path);
  const serverText = text.replace(LOCATION_RE, '');
  const forbiddenCsp = CSP_HEADERS.find(h => h !== cspHeader);

  assert.match(text, /^\s*server_tokens off;$/m, `${path}: missing server_tokens off;`);
  assert.doesNotMatch(text, new RegExp(`^\\s*add_header\\s+["']?${forbiddenCsp}["']?(?=\\s)`, 'im'), `${path}: must not set ${forbiddenCsp}`);
  assert.doesNotMatch(serverText, /^\s*add_header\b/m, `${path}: must not set server-level add_header`);

  const cspDefs = [...serverText.matchAll(/^\s*set\s+\$csp\s+"([^"]+)";$/gm)];
  assert.equal(cspDefs.length, 1, `${path}: must define server-level set $csp once (found ${cspDefs.length})`);
  assert.equal((text.match(/^\s*set\s+\$csp\b/gm) ?? []).length, 1, `${path}: must define $csp only once`);
  const policy = cspDefs[0][1];
  const scriptSrcs = policy.split(';').map(d => d.trim()).filter(d => /^script-src(?:\s|$)/i.test(d));
  assert.equal(scriptSrcs.length, 1, `${path}: policy must declare script-src once`);
  assert.doesNotMatch(scriptSrcs[0], /'unsafe-inline'|'unsafe-eval'|\*/i, `${path}: script-src must not allow unsafe-inline, unsafe-eval or wildcard`);
  if (!allowLocalhost) {
    assert.doesNotMatch(policy, /localhost|127\.0\.0\.1/i, `${path}: policy must not include localhost or 127.0.0.1`);
  }
  assert.equal(policy, expectedCsp, `${path}: unexpected $csp policy`);

  const headers = [...BASE_SECURITY_HEADERS, [cspHeader, `add_header ${cspHeader} $csp always;`]];
  const locations = [...text.matchAll(LOCATION_RE)].map(([, target, body]) => ({ target, body }));
  const totalLocations = (text.match(/^\s*location\b/gm) ?? []).length;
  assert.equal(locations.length, totalLocations, `${path}: unparsed location block (expected ${totalLocations}, parsed ${locations.length})`);
  assert.ok(locations.length > excluded.size, `${path}: expected more than ${excluded.size} locations, found ${locations.length}`);

  for (const { target, body } of locations) {
    if (upstream.has(target)) {
      for (const name of [...BASE_SECURITY_HEADERS.map(([n]) => n), ...CSP_HEADERS]) {
        assert.ok(!body.toLowerCase().includes(name.toLowerCase()), `${path} ${target}: must not set ${name}`);
      }
      assert.doesNotMatch(body, /^\s*add_header\b/m, `${path} ${target}: upstream location must not set headers`);
      continue;
    }
    if (excluded.has(target)) {
      assert.doesNotMatch(body, /^\s*add_header\b/m, `${path} ${target}: excluded location must not set headers`);
      continue;
    }
    const lines = body.split('\n').map(l => l.trim());
    for (const [name, exact] of headers) {
      const count = (body.match(new RegExp(`^\\s*add_header\\s+["']?${name}["']?(?=\\s)`, 'gim')) ?? []).length;
      assert.equal(count, 1, `${path} ${target}: must declare add_header ${name} once (found ${count})`);
      assert.equal(lines.filter(l => l === exact).length, 1, `${path} ${target}: must set ${name} once with always`);
    }
  }
}

test('local shell nginx.conf enforces M5 CSP, sets security headers and hides version', () => {
  const upstream = new Set(['^~ /api/', '^~ /ui/cdb/', '^~ /ui/delegation/', '^~ /ui/cases/']);
  checkShellConfig('frontend/nginx.conf', {
    upstream,
    excluded: new Set([...upstream, '= /health']),
    cspHeader: 'Content-Security-Policy',
    expectedCsp: LOCAL_CSP,
    allowLocalhost: true,
  });
});

test('EKS shell nginx.eks.conf.template keeps report-only M5 CSP, sets security headers and hides version', () => {
  const upstream = new Set(['/api/', '/api/pif-test/', '= /api/pif-test/intake/emails', '/api/pif-batch-test/', '= /api/modules', '^~ /uam/']);
  checkShellConfig('frontend/nginx.eks.conf.template', {
    upstream,
    cspHeader: 'Content-Security-Policy-Report-Only',
    expectedCsp: EKS_CSP,
  });
});

test('the image the UAT pipeline builds is the EKS shell, and local builds ask for theirs', () => {
  const stages = read('frontend/Dockerfile').split(/^(?=FROM )/m);
  const last = stages.at(-1);
  assert.match(last, /^FROM \S+ AS eks$/m, 'a plain docker build takes the last stage');
  for (const line of ['COPY nginx.non-root.conf /etc/nginx/nginx.conf', 'COPY nginx.eks.conf.template /etc/nginx/templates/default.conf.template', 'USER 101', 'EXPOSE 8080'])
    assert.ok(last.split('\n').includes(line), `EKS stage: ${line}`);
  assert.equal(read('frontend/nginx.non-root.conf'), read('deployment/docker/non-root-nginx.conf'), 'keep both copies of the non-root nginx.conf equal');
  assert.match(read('docker-compose.yml'), /context: \.\/frontend\n\s+target: local\n/);
});
