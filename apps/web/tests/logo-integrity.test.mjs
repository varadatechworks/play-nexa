import test from "node:test";
import assert from "node:assert/strict";
import {readFile} from "node:fs/promises";
const source=path=>readFile(new URL("../"+path,import.meta.url),"utf8");
test("web brand assets are resolved from the active arena configuration",async()=>{
 const brand=await source("components/arena-brand-provider.tsx");
 const header=await source("components/site-header.tsx");
 const footer=await source("components/site-footer.tsx");
 const layout=await source("app/layout.tsx");
 const admin=await source("app/admin/layout.tsx");
 assert.match(brand,/logoUrl:safeAsset\(b\.logoUrl\)/);
 assert.match(header,/arena\.logoUrl/);
 assert.match(footer,/arena\.logoUrl/);
 assert.match(layout,/arenaConfig\.logoUrl/);
 assert.match(admin,/arena\.logoUrl/);
 assert.doesNotMatch(header+footer+layout+admin,/jnapanam-logo\.png/);
});
