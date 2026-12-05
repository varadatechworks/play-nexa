import assert from "node:assert/strict";
import { readFile } from "node:fs/promises";
import test from "node:test";

test("browser refresh tokens are not persisted in JavaScript storage", async () => {
  const api = await readFile(new URL("../lib/api.ts", import.meta.url), "utf8");
  assert.doesNotMatch(api, /localStorage|sessionStorage|playnexa\.refresh-token/);
  assert.match(api, /\/api\/v1\/auth\/web\/refresh/);
  assert.match(api, /credentials:\s*"include"/);
  assert.match(api, /\/api\/v1\/auth\/web\/login/);
  assert.match(api, /\/api\/v1\/auth\/web\/logout/);
});

test("web registration exchanges access token while refresh credential stays in the HttpOnly cookie", async () => {
  const api = await readFile(new URL("../lib/api.ts", import.meta.url), "utf8");
  assert.match(api, /\/api\/v1\/auth\/web\/registration\/email\/verify/);
  assert.match(api, /\/api\/v1\/auth\/web\/registration\/sms\/verify/);
  assert.match(api, /function saveTokens\(tokens: TokenResponse\)/);
  assert.match(api, /Browser refresh credentials live only in the HttpOnly API cookie/);
});
