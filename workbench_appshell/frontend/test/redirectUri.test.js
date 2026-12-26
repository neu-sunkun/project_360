import test from 'node:test';
import assert from 'node:assert/strict';
import { resolveEntraRedirectUri } from '../src/auth/redirectUri.js';

test('ordinary builds retain their configured redirect and localhost fallback', () => {
  assert.equal(resolveEntraRedirectUri('https://workbench.example.test', { origin: 'https://other.example.test' }), 'https://workbench.example.test');
  assert.equal(resolveEntraRedirectUri(undefined), 'http://localhost:5173');
});
test('LAN login and logout return to the origin used by that browser', () => {
  assert.equal(resolveEntraRedirectUri('origin', { origin: 'https://10.160.102.6:5443' }), 'https://10.160.102.6:5443');
  assert.equal(resolveEntraRedirectUri('origin', { origin: 'http://localhost:5173' }), 'http://localhost:5173');
  assert.throws(() => resolveEntraRedirectUri('origin', {}), /origin is unavailable/);
});
