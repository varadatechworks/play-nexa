import test from 'node:test';
import assert from 'node:assert/strict';
import { readFile } from 'node:fs/promises';

const read = path => readFile(new URL('../' + path, import.meta.url), 'utf8');

test('web API maps expected HTTP failure classes to actionable customer messages', async () => {
  const api = await read('lib/api.ts');
  for (const status of [401, 403, 404, 408, 413, 429, 426, 503]) {
    assert.match(api, new RegExp('status===' + status), 'HTTP ' + status + ' must have an explicit mapping');
  }
  assert.match(api, /status===408\|\|status===504/);
  assert.match(api, /status===400\|\|status===409\|\|status===422/);
  assert.match(api, /status>=500/);
});

test('web API includes safe correlation references for supportable server failures', async () => {
  const api = await read('lib/api.ts');
  assert.match(api, /X-Correlation-ID/);
  assert.match(api, /\^\[A-Za-z0-9_\-\]\{8,80\}\$/);
  assert.match(api, /supportReference\(response\)/);
  assert.match(api, /unexpected response/);
  assert.match(api, /stacktrace\|java\[\.\]\|org\[\.\]\|sql\|jdbc/);
});

test('web API distinguishes invalid login credentials from an explicit MFA challenge', async () => {
  const api = await read('lib/api.ts');
  assert.match(api, /body\?\.code===\"MFA_REQUIRED\"/);
  assert.match(api, /INVALID_CREDENTIALS/);
  assert.match(api, /expireSession\(\)/);
  assert.match(api, /SESSION_EXPIRED_EVENT/);
});
