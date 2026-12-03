import test from 'node:test';
import assert from 'node:assert/strict';
import {readFile} from 'node:fs/promises';
const source=p=>readFile(new URL('../'+p,import.meta.url),'utf8');

test('shop checkout displays order recorded and payment due, even after refresh',async()=>{
 const shop=await source('app/shop/page.tsx');
 assert.match(shop,/const placed=await api<Order>\("\/api\/v1\/commerce\/checkout"/);
 assert.match(shop,/const refreshed=await load\(true\)/);
 assert.match(shop,/Payment is due/);
 assert.match(shop,/Check My Orders before placing another order/);
});

test('website booking payment success occurs only after verification, not browser return',async()=>{
 const page=await source('app/dashboard/page.tsx');
 assert.match(page,/Payment not confirmed for booking/);
 assert.match(page,/result=`Payment successful./);
 assert.match(page,/setMessageKind\("error"\);setMessage\(warning\)/);
});

test('backend payment notification is emitted after verification has marked payment paid',async()=>{
 const service=await readFile(new URL('../../backend/src/main/java/com/jnapanam/sportszone/payment/service/PaymentService.java',import.meta.url),'utf8');
 assert.ok(service.indexOf('order.paid(request.providerPaymentId());')<service.indexOf('notificationService.payment(userId, order.getReceiptNumber()'));
 assert.match(service,/payment\.failed \/ payment\.authorized \/ order\.paid/);
});

test('cart mutations distinguish successful write from failed totals refresh',async()=>{
 const shop=await source('app/shop/page.tsx');
 const css=await source('app/shop/shop.module.css');
 assert.match(shop,/Item added, but cart totals could not refresh/);
 assert.match(shop,/Item removed, but cart totals could not refresh/);
 assert.match(shop,/messageKind==="error"\?"alert":"status"/);
 for(const cls of ['messageSuccess','messageWarning','messageError'])assert.ok(css.includes('.'+cls));
});


test("PlayNexa shop delivery checkout validates address and shows tax and delivery estimates",async()=>{const shop=await source("app/shop/page.tsx");const css=await source("app/shop/shop.module.css");assert.match(shop,/settings\.deliveryEnabled/);assert.match(shop,/fulfilmentType,paymentMethod:"PAY_AT_PICKUP"/);assert.match(shop,/valid six-digit PIN code/);for(const field of ["addressLine","city","state","postalCode"])assert.ok(shop.includes(field));assert.match(shop,/settings\.deliveryFeePaise/);assert.match(shop,/taxEstimatePaise/);assert.match(css,/\.deliveryFields/);assert.match(css,/\.fulfilment/);});
test("delivery checkout uses facility collection semantics and strips non-numeric PIN characters",async()=>{const shop=await source("app/shop/page.tsx");assert.match(shop,/at the facility before delivery/);assert.match(shop,/Place delivery order · pay at facility/);assert.match(shop,/replace\(\/\\D\/g,""\)\.slice\(0,6\)/);});

test('forgot password exposes loading, success and error feedback accessibly',async()=>{
 const page=await source('app/forgot-password/page.tsx');
 assert.match(page,/const \[busy,setBusy\]=useState\(false\)/);
 assert.match(page,/setBusy\(true\)/);
 assert.match(page,/finally\{setBusy\(false\);\}/);
 assert.match(page,/disabled=\{busy\}/);
 assert.match(page,/role="status" aria-live="polite"/);
 assert.match(page,/role="alert"/);
});
test('feature visibility has retryable loading/error/empty and distinct success/error feedback',async()=>{
 const page=await source('app/admin/features/page.tsx');
 for(const pattern of [/Loading feature settings/,/Retry/,/No configurable features/,/role=\{messageKind==="error"\?"alert":"status"\}/,/aria-busy=\{loading\|\|!!saving\}/])assert.match(page,pattern);
});
test('verification page shows loading, successful review, errors and empty states',async()=>{
 const page=await source('app/admin/verification/page.tsx');
 for(const pattern of [/Loading verification documents/,/Document \$\{status\.toLowerCase\(\)\} successfully/,/role="alert"/,/role="status"/,/disabled=\{loading\}/,/aria-busy=\{loading\|\|!!busy\}/])assert.match(page,pattern);
});

test('account services distinguishes history loading, empty, failure and saved confirmation with tenant branding',async()=>{
 const page=await source('app/account-services/page.tsx');
 assert.match(page,/useArenaBrand/);
 assert.doesNotMatch(page,/JNĀPANAM SPORTS ZONE/);
 assert.match(page,/Loading history/);
 assert.match(page,/No records yet for this section/);
 assert.match(page,/role="alert"/);
 assert.match(page,/role="status" aria-live="polite"/);
 assert.match(page,/setNotice\(tab===/);
 assert.match(page,/disabled=\{saving\}/);
});
test('front desk separates booking success from errors and inventory loading/empty states',async()=>{
 const page=await source('app/operations/front-desk/page.tsx');
 assert.match(page,/Loading equipment availability/);
 assert.match(page,/No equipment inventory has been recorded/);
 assert.match(page,/role="alert"/);
 assert.match(page,/role="status" aria-live="polite"/);
 assert.match(page,/disabled=\{busy\}/);
 assert.match(page,/setNotice\('Walk-in booking created:/);
});

test('app management shows retryable load errors even when no release policy is returned',async()=>{
 const page=await source('app/admin/app-management/page.tsx');
 assert.match(page,/!policy\?/);
 assert.match(page,/role="alert"/);
 assert.match(page,/Retry loading settings/);
});
test('contact form disables duplicate submissions and announces sending, success and errors',async()=>{
 const page=await source('app/contact/page.tsx');
 assert.match(page,/const \[busy,setBusy\]=useState\(false\)/);
 assert.match(page,/aria-busy=\{busy\}/);
 assert.match(page,/disabled=\{busy\}/);
 assert.match(page,/statusKind==="error"\?"alert":"status"/);
 assert.match(page,/Sending your enquiry/);
});

test('public catalogue pages announce loading, expose retry and prevent duplicate refresh requests',async()=>{
 const catalog=await source('components/public-catalog.tsx');
 for(const label of ['Loading published events…','Loading gallery…','Loading active activities…','Loading membership plans…'])assert.ok(catalog.includes(label),label);
 assert.match(catalog,/role="status" aria-live="polite"/);
 assert.match(catalog,/disabled=\{loading\}/);
 assert.match(catalog,/disabled=\{loading\|\|facilitiesLoading\}/);
 assert.match(catalog,/function ErrorNotice\(\{error,refresh\}/);
 assert.match(catalog,/role="alert"/);
});

test('operations page reports partial register-load failures and confirms incident/handover writes',async()=>{
 const page=await source('app/operations/page.tsx');
 assert.doesNotMatch(page,/catch\(\)=>\{\}\)\},\[allowed\]/);
 assert.match(page,/Promise\.allSettled/);
 assert.match(page,/opsError&&<p role="alert"/);
 assert.match(page,/opsNotice&&<p role="status"/);
 assert.match(page,/recordIncident/);
 assert.match(page,/saveHandover/);
 assert.match(page,/No incidents have been recorded/);
 assert.match(page,/No equipment issue records have been recorded/);
 assert.match(page,/No shift handovers have been recorded/);
});
test('player growth distinguishes success from failure and indicates which form is saving',async()=>{
 const page=await source('app/admin/player-growth/page.tsx');
 assert.match(page,/resultKind==="error"\?"alert":"status"/);
 assert.match(page,/aria-busy=\{busy==="assessment"\}/);
 assert.match(page,/aria-busy=\{busy==="goal"\}/);
 assert.match(page,/busy==="assessment"\?"Saving…"/);
 assert.match(page,/busy==="goal"\?"Saving…"/);
});

test('operator assignments exposes retry, loading and accessible result states',async()=>{
 const page=await source('app/admin/operator-assignments/page.tsx');
 assert.match(page,/role="alert"/);
 assert.match(page,/role="status" aria-live="polite"/);
 assert.match(page,/Loading operators and facilities/);
 assert.match(page,/Loading selected operator assignments/);
 assert.match(page,/onClick=\{\(\)=>void load\(\)\}/);
 assert.match(page,/Unable to load assignments — select Edit to retry/);
});
test('admin users announces save confirmations and errors accessibly',async()=>{
 const page=await source('app/admin/users/page.tsx');
 assert.match(page,/className=\{styles\.notice\} role="status"/);
 assert.match(page,/className=\{styles\.error\} role="alert"/);
});

test('public app download page provides a retry action after the release lookup fails',async()=>{
 const page=await source('app/app/page.tsx');
 assert.match(page,/const \[attempt,setAttempt\]=useState\(0\)/);
 assert.match(page,/\},\[enabled,attempt\]\)/);
 assert.match(page,/role="alert" className=\{styles\.notice\}/);
 assert.match(page,/onClick=\{\(\)=>setAttempt\(value=>value\+1\)\}/);
 assert.match(page,/role="status" aria-live="polite"/);
});
