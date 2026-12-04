import test from 'node:test';
import assert from 'node:assert/strict';
import {readFile} from 'node:fs/promises';

const source=await readFile(new URL('../app/admin/subscriptions/page.tsx',import.meta.url),'utf8');
const styles=await readFile(new URL('../app/admin/subscriptions/admin-subscriptions.module.css',import.meta.url),'utf8');

test('admin subscriptions preserves successful sections when another endpoint fails',()=>{
  assert.match(source,/Promise\.allSettled\(\[/);
  assert.match(source,/if\(m\.status==="fulfilled"\)setMemberships\(m\.value\)/);
  assert.match(source,/if\(o\.status==="fulfilled"\)setOfferings\(o\.value\)/);
  assert.match(source,/if\(a\.status==="fulfilled"\)setAgreements\(a\.value\)/);
  assert.match(source,/if\(c\.status==="fulfilled"\)setCharges\(c\.value\)/);
  assert.match(source,/Successful sections remain available/);
});

test('admin subscriptions exposes accessible loading, partial failure and retry feedback',()=>{
  assert.match(source,/Loading recurring subscription data/);
  assert.match(source,/role="alert"/);
  assert.match(source,/onClick=\{\(\)=>void load\(\)\}/);
  assert.match(source,/aria-live="polite"/);
  assert.match(styles,/\.error button/);
});

test('subscription history never reports an empty state when its endpoint failed',()=>{
  assert.match(source,/failedSections\.includes\("recurring offerings"\)/);
  assert.match(source,/failedSections\.includes\("customer agreements"\)/);
  assert.match(source,/failedSections\.includes\("charge ledger"\)/);
  assert.match(source,/No recurring offerings configured/);
  assert.match(source,/No agreements yet/);
  assert.match(source,/No confirmed subscription charges yet/);
});
