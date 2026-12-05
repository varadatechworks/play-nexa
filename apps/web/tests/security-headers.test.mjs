import assert from "node:assert/strict";
import { readFile } from "node:fs/promises";
import test from "node:test";

test("static hosting response headers enforce baseline browser protections", async () => {
  const headers = await readFile(new URL("../public/_headers", import.meta.url), "utf8");
  for (const header of [
    "X-Content-Type-Options: nosniff",
    "X-Frame-Options: DENY",
    "Referrer-Policy: strict-origin-when-cross-origin",
    "Permissions-Policy: camera=(), microphone=(), geolocation=(self)",
    "Strict-Transport-Security: max-age=31536000",
  ]) {
    assert.ok(headers.includes(header), `Missing security header: ${header}`);
  }
});

test("Next.js server hosting applies the same security header set", async () => {
  const config = await readFile(new URL("../next.config.ts", import.meta.url), "utf8");
  assert.match(config, /async headers\(\)/);
  assert.match(config, /X-Content-Type-Options/);
  assert.match(config, /X-Frame-Options/);
  assert.match(config, /Strict-Transport-Security/);
});
