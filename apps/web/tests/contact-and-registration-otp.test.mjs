import test from "node:test";
import assert from "node:assert/strict";
import {readFile} from "node:fs/promises";
const source=path=>readFile(new URL("../"+path,import.meta.url),"utf8");
test("public contact details are tenant-configurable and dialable",async()=>{
 const header=await source("components/site-header.tsx");
 const footer=await source("components/site-footer.tsx");
 const page=await source("app/contact/page.tsx");
 for(const component of [header,footer,page]){
  assert.match(component,/useArenaBrand/);
  assert.match(component,/arena\.phone/);
  assert.match(component,/tel:\$\{arena\.phone\.replace/);
 }
 assert.doesNotMatch(header+footer+page,/9449284747|9448233989/);
});
test("verification step shows exact email and permits correcting address",async()=>{
 const registration=await source("app/register/page.tsx");
 assert.match(registration,/setSaved\(payload\);setOtpSent\(true\)/);
 assert.match(registration,/\{saved\?\.email\}/);
 assert.match(registration,/Wrong email\? Change address/);
 assert.match(registration,/registration-otp-destination/);
 assert.match(registration,/registerWithEmailOtp\(\{\.\.\.saved,otp:/);
});

test("registration requires mobile number without activating mobile OTP",async()=>{
 const registration=await source("app/register/page.tsx");
 const api=await source("lib/api.ts");
 assert.match(registration,/<label>Mobile number<input name="mobile" required type="tel"/);
 assert.doesNotMatch(registration,/optional, not verified/i);
 assert.match(registration,/payload\.mobile\.replace\(\/\[\^0-9\]\/g,""\)\.length<10/);
 assert.match(registration,/requestEmailRegistrationOtp\(payload\.email\)/);
 assert.doesNotMatch(registration,/requestRegistrationOtp\(payload\.mobile\)/);
 assert.match(api,/registration\/email\/request/);
});
