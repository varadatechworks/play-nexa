import test from 'node:test';
import assert from 'node:assert/strict';
import {readFile} from 'node:fs/promises';

const source=await readFile(new URL('../app/shop-counter/page.tsx',import.meta.url),'utf8');
const styles=await readFile(new URL('../app/shop-counter/shop-counter.module.css',import.meta.url),'utf8');

test('Shop Counter loads independent sections without discarding successful data',()=>{
  assert.match(source,/Promise\.allSettled\(\[api<Row\[]>\("\/api\/v1\/shop-counter\/orders"\)/);
  assert.match(source,/if\(o\.status==="fulfilled"\)setOrders\(o\.value\)/);
  assert.match(source,/if\(p\.status==="fulfilled"\)setProducts\(p\.value\.filter/);
  assert.match(source,/if\(s\.status==="fulfilled"\)setSales\(s\.value\)/);
  assert.match(source,/if\(r\.status==="fulfilled"\)setReturns\(r\.value\)/);
});

test('Shop Counter exposes accessible loading, partial failure and retry feedback',()=>{
  assert.match(source,/Loading shop counter records/);
  assert.match(source,/role="alert"/);
  assert.match(source,/Successful sections remain available/);
  assert.match(source,/onClick=\{\(\)=>void load\(\)\}/);
  assert.match(source,/disabled=\{loading\}/);
  assert.match(source,/role="status" aria-live="polite"/);
});

test('Shop Counter only presents contextual empty states after a successful load',()=>{
  assert.match(source,/!loading&&!error&&visibleOrders\.length===0/);
  assert.match(source,/!loading&&!error&&variants\.length===0/);
  assert.match(source,/!loading&&!error&&returns\.length===0/);
  assert.match(styles,/\.empty\{/);
  assert.match(styles,/\.error button/);
});
