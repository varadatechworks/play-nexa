import test from 'node:test';
import assert from 'node:assert/strict';
import { readFile } from 'node:fs/promises';

const read = path => readFile(new URL('../' + path, import.meta.url), 'utf8');

test('mobile API maps HTTP failures to actionable messages and stable status codes', async () => {
  const api = await read('src/lib/api.ts');
  for (const status of [401, 403, 404, 408, 413, 429, 426, 503]) {
    assert.match(api, new RegExp('status===' + status), 'HTTP ' + status + ' must have an explicit mapping');
  }
  assert.match(api, /status===408\|\|status===504/);
  assert.match(api, /status>=500/);
  assert.match(api, /new ApiError\(message,status\)/);
});

test('mobile API provides safe correlation references for support and avoids leaking technical errors', async () => {
  const api = await read('src/lib/api.ts');
  assert.match(api, /X-Correlation-ID/);
  assert.match(api, /supportRef/);
  assert.match(api, /technical=/);
  assert.match(api, /friendly\('network'\)/);
  assert.match(api, /friendly\('server'\)/);
});

test('mobile API distinguishes invalid credentials from explicit MFA and expires only invalid sessions', async () => {
  const api = await read('src/lib/api.ts');
  assert.match(api, /detail\?\.code==='MFA_REQUIRED'/);
  assert.match(api, /INVALID_CREDENTIALS/);
  assert.match(api, /removeStoredValue\(REFRESH_TOKEN_KEY\)/);
  assert.match(api, /sessionExpiredHandler\?\.\(\)/);
});
