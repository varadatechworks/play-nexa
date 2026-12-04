import test from 'node:test';
import assert from 'node:assert/strict';
import {readFile} from 'node:fs/promises';

const source=await readFile(new URL('../app/admin/bookings/page.tsx',import.meta.url),'utf8');

test('admin booking mutation success is announced through a polite status region',()=>{
  assert.match(source,/<div className=\{styles\.notice\} role="status" aria-live="polite">\{notice\}<\/div>/);
});

test('admin booking errors are announced through an assertive alert region',()=>{
  assert.match(source,/<div className=\{styles\.error\} role="alert">\{error\}<\/div>/);
});
