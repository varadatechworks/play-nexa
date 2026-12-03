import test from 'node:test';
import assert from 'node:assert/strict';
import {readFile} from 'node:fs/promises';
const source=p=>readFile(new URL('../'+p,import.meta.url),'utf8');
test('admin system nav links to App Management and exposes update policy controls',async()=>{
 const nav=await source('app/admin/admin-navigation.ts');
 const page=await source('app/admin/app-management/page.tsx');
 assert.match(nav,/href:"\/admin\/app-management"/);
 assert.match(page,/minimumSupportedVersionCode/);
 assert.match(page,/latestVersionCode/);
 assert.match(page,/OPTIONAL/);
 assert.match(page,/MANDATORY/);
 assert.match(page,/Save app settings/);
 assert.match(page,/api\/v1\/admin\/app-management/);
});
test('permanent Android download page resolves per-arena branding and app release policy',async()=>{
 const page=await source('app/app/page.tsx');
 const admin=await source('app/admin/app-management/page.tsx');
 assert.match(page,/useArenaBrand/);
 assert.match(page,/NEXT_PUBLIC_ARENA_ANDROID_ENABLED/);
 assert.match(page,/api\/v1\/public\/app-release\/android/);
 assert.match(page,/api\/v1\/public\/app-download\/android/);
 assert.match(admin,/window\.location\.origin\+"\/app"/);
 assert.match(admin,/QR artwork must be generated for this arena/);
 assert.doesNotMatch(page,/app-download-qr\.svg/);
});
