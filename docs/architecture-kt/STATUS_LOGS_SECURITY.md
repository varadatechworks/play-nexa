# Error/status messages, operational logs and security review

> Static implementation audit; not a live security penetration test. Use this as the standard for new code and UAT across all 38 web routes and 21 Expo screen routes.

## Status codes and UI response policy

| HTTP code | Meaning / expected user experience | Required server behavior |
|---|---|---|
| 200/201 | Action succeeded; show confirmed state from server | Do not equate checkout popup with a paid booking |
| 202 | Accepted/pending work; show pending, not completed | Return job/reference ID when available |
| 204 | Success with no body; avoid JSON parse errors | No payload required |
| 400/422 | Validation error; identify safe fields and correction | No Java exception traces, SQL or PII |
| 401 | Invalid credentials/expired session; MFA required must remain distinguishable | Return `MFA_REQUIRED` for OTP challenge, rotate refresh tokens safely |
| 403 | Authenticated but role lacks permission; do not sign out | Enforce RBAC on backend |
| 404 | Booking/resource unavailable; show refresh/navigation | Avoid disclosing existence of other users' records |
| 409 | Booking race, stale brand revision or duplicate action; offer retry/reload | Atomic capacity checks, uniqueness and optimistic version |
| 413 | Uploaded media too large; show supported limits | 4xx, no 500 for size-only issue |
| 426 | Supported app version required; point to correct arena APK | Do not reuse Jnapanam QR/app link |
| 429 | Too many requests; friendly cooldown | Server rate limit; `Retry-After` when possible |
| 500 | Unexpected failure; neutral message with support reference | Log safe class/code + correlation, never log tokens |
| 502/503/504 | Provider/network/maintenance timeout; preserve pending transaction state | Retry safely, no duplicate payment or booking |

Web `apps/web/lib/api.ts` centralizes JSON, refresh/session handling and basic user-facing messages. Mobile API failure texts must be similarly sanitized and translated. The backend's `GlobalExceptionHandler` uses RFC 9457-style `ProblemDetail`, stable `code` properties and a correlation `requestId` where present. Error responses should have `Cache-Control: no-store`.

## Safe logging and tracing

- **Request:** `X-Correlation-ID` (generated for absent/invalid supplied value; 8–80 alphanumeric/underscore/hyphen), route template/sanitized path, HTTP verb, timing, status, operation/error code and authenticated actor if authorized.
- **Location:** only with consent and policy, with appropriate retention, never more precision than required; treat client coordinates as untrusted.
- **Server:** masked exception class/category, not exception message or full request body, password, OTP, API key, PAN, GST identity or entire payment webhook payload.
- **Admin error logs:** read only for authorised ADMIN/SUPER_ADMIN; avoid unsafe data export and direct secrets; display reference IDs so support can correlate gateway/retry incidents.
- **Metrics:** 5xx by endpoint, rate-limit volume, held-slot expiry, payment webhook errors, provider reconciliation backlog, refund failures and failed operator check-ins.

**Observed source:** `ApiRequestTelemetryFilter`, `AdminAuditFilter`, `GlobalExceptionHandler`, `apps/web/app/admin/errors`. The filters still use legacy internal attribute names beginning `jnapanam.`; those names are internal implementation details, not intended public branding. Confirm retention, masking and admin authorization with integration tests and deployed log sink.

## Production configuration checks introduced in this review

- Explicit DB URL/user/password, distinct production JWT key and short access expiry.
- Production payment provider must be Razorpay with key/secret/webhook secret, not `mock`.
- No fixed/test OTP or exposure of password-reset tokens in production.
- Exact HTTPS CORS origins, not `localhost` or wildcards.
- Swagger/OpenAPI endpoints denied for production configuration.
- The shared-hosting safety gate remains active until real cross-tenant isolation.

These checks run when `APP_ENV=production`/`prod` or an active Spring `prod`/`production` profile is configured. Deployment managers MUST set one of those indicators; otherwise development safeguards remain permissive. Do not assume a platform domain by itself activates production mode.

## Negative UAT coverage

- Wrong password does not start MFA; correct privileged password produces MFA only after delivery is verified.
- 401 session refresh and logout; 403 role denial must not clear a healthy session.
- Inactive sports and facilities must not appear as bookable; stale/expired holds must release capacity.
- Retry concurrent bookings beyond capacity; expect 409/appropriate domain error, never oversell.
- Payment capture failure, browser return before webhook, duplicate webhooks, refund already processed, refund partially completed.
- Missing GST identity prevents falsely issuing an official invoice; customer sees actionable setup status.
- Broken logo/QR/custom arena domain, expired APK, failed notification, Kannada translation, small-screen usability.
- Cross-tenant attempt in SaaS must fail for *every* path before enabling shared production. The existing Java safety filter blocks SaaS entirely for now.

## UI/UX accessibility checklist

Every web/mobile screen requires actual human/automated browser/device validation for keyboard navigation, contrast, touch targets, loading/empty/error/success states, focus management, form label/validation, scroll on narrow Android screens, English/Kannada text overflow and device back behavior. The new `npm run audit:routes` reports **source-level review flags only**; it does not substitute for rendered or device UAT.


## Security review delta — 2026-12-05

See [Security baseline, BuildPro comparison and remediation register](../SECURITY_BASELINE_AND_REMEDIATION.md) for the full control inventory, evidence and prioritized gaps.

- Authentication throttling now has a dedicated negative-test suite planned in PR #101: spoofed `X-Forwarded-For`, trusted proxy chain handling, malformed chain fallback, OTP/refresh/password-recovery endpoint coverage, 429/Retry-After and no-store behavior.
- The filter must use the direct socket peer unless the immediate peer is explicitly configured in `app.security.trusted-proxy-addresses`. A reverse proxy must overwrite/append `X-Forwarded-For` correctly.
- The limiter is still process-local and is not a distributed abuse-control system. Configure an edge/shared limiter before claiming consistent quotas across multiple replicas.
- BuildPro's ClamAV INSTREAM security pattern is recorded as the parity target. PlayNexa profile/event image uploads currently validate size and image signatures but do not perform antivirus scanning or image re-encoding.
- Dependency/secret/SAST scanning and complete tenant data-plane isolation remain open. Shared SaaS remains blocked by the hard-coded safety gate.
- Do not treat source audits or test counts as penetration testing, production verification, or security certification.


## Security hardening update — 2026-12-05 (PRs #101–#103)

- PR #101 merged: authentication rate limiting now ignores untrusted forwarded-IP headers, uses configured trusted-proxy peers only, covers auth/OTP/refresh/password recovery routes and returns 429 with Retry-After/no-store. It remains process-local, so a shared edge/Redis limiter is still required for consistent multi-replica quotas.
- PR #102 merged: profile and event image upload bytes are scanned through ClamAV INSTREAM before persistence. Production uploads fail closed with 503 if malware scanning is disabled, misconfigured or unavailable. Configure APP_SECURITY_UPLOAD_MALWARE_SCAN_ENABLED=true, CLAMAV_HOST and CLAMAV_PORT on a private network; verify the service in deployment UAT.
- PR #103 adds CodeQL Java/JavaScript analysis, Gitleaks history scanning, production npm audit gates, full npm dependency inventory reporting and weekly Dependabot updates. Do not call these gates complete until all required checks on the latest PR head pass.
- Web refresh-token storage in localStorage remains an XSS exposure; use an HttpOnly Secure SameSite cookie/BFF with CSRF/origin controls. Native mobile uses Expo SecureStore.
- Full web build-tool dependency advisories, Maven transitive dependency scanning, repository-level dependency graph/secret scanning settings, image re-encoding, distributed auth throttling and shared SaaS RLS remain open.
- Updated control inventory: [Security baseline and remediation register](../SECURITY_BASELINE_AND_REMEDIATION.md).


- PR #104 merged: booking address-proof documents are scanned before any prior pending submission is superseded or new document bytes are stored. Address-proof, profile-photo and event-image POST routes now have a stricter ten-per-minute per-IP quota. This is still a per-process quota, not a distributed limit.


- PR #105 merged: production startup now queries the effective PostgreSQL role and fails closed if it is superuser, has BYPASSRLS or its privilege attributes cannot be verified. Provision a dedicated non-superuser runtime role with no BYPASSRLS and only required table/sequence grants. This is a prerequisite, not a certification of tenant isolation.


## First recursive OSV scan — 2026-12-05

- PR #103 OSV scan completed and reported 65 advisory records: 18 backend findings across Jackson 2/Jackson 3/Tomcat and 47 web lockfile findings across Undici, ws, Vite, sharp, image-size, esbuild and Satori. These are advisory records, not 65 distinct root-cause packages.
- Backend dependency fix is tracked in PR #106: Spring Boot 4.1.2, Jackson BOM 2.21.7/3.1.7 and Tomcat 11.0.29. Verify OSV and Maven dependency tree after the update.
- Web production npm audit is green; mobile full dependency inventory is clean. Web build-tool advisories remain and require a separate tested upgrade of the Vite/Cloudflare/Vinext toolchain and affected transitive packages.
- OSV is currently report-only; do not call the Maven dependency baseline clean until the backend fix and post-fix scan are green.

- PR #103 also adds a separate blocking OSV workflow scoped to apps/backend changes. PR #106 is the first patch that will validate the gate against the Spring Boot/Jackson/Tomcat dependency baseline; the recursive whole-repository scan remains report-only while web build-tool findings are triaged.


## Security hardening update — 2026-12-06

- **PR #129 (merged):** replaces process-local authentication/upload rate counters with atomic PostgreSQL fixed-window counters shared across backend replicas. Bucket keys are SHA-256 hashes; raw IP addresses are not stored. The limiter fails closed with 503/no-store when PostgreSQL is unavailable. V67 is merged and must be applied and the runtime role granted SELECT/INSERT/UPDATE/DELETE on api_rate_limit_buckets. This only covers auth/recovery/password and sensitive upload paths; global read/write and edge DDoS quotas remain open.
- PR #129 also upgrades Spring Boot 4.1.2 and Tomcat 11.0.29. The backend OSV gate passed on the latest observed PR head; backend tests and CodeQL Java were still running at the time this note was written. Do not merge until all required checks pass on the exact head SHA.
- **PR #130 (merged):** adds refresh-token family lineage, row-locked rotation/logout, 14-day idle expiry and 30-day absolute family expiry. Reuse of a revoked token, device mismatch, expired family or inactive account revokes active descendants. Logout revokes the family. V68 is merged and must be applied after V67. Its backend OSV check was against the pre-upgrade base and must be rerun after PR #129 updates main.
- Browser refresh-token storage in apps/web/lib/api.ts remains localStorage. This is still a high-priority XSS/session-theft risk. Native mobile uses Expo SecureStore. Cookie/BFF migration must include CSRF and Origin validation.
- Privileged PlayNexa MFA currently uses email OTP. It does not yet have BuildPro's TOTP, AES-256-GCM secret protection, one-time recovery codes and explicit replay protections.
- The database-backed limiter does not provide global read/write quotas or volumetric DDoS mitigation. Edge controls remain required.
- Audit events exist, but hash-linked append-only evidence, retention policy, restricted export and alerting remain open.
- Image uploads are ClamAV-scanned before persistence, but decode/re-encode and private object storage/retrieval controls remain open.
- Shared SaaS remains disabled; tenant-owned rows, composite FKs, ENABLE+FORCE RLS, transaction-local tenant context and hostile async cross-tenant tests are still mandatory.
- **PR #132 merged:** adds X-Content-Type-Options, X-Frame-Options, Referrer-Policy, Permissions-Policy and HSTS to both Next.js runtime and Cloudflare Pages static-hosting configuration. CSP is intentionally deferred until third-party script/payment/API origins are inventoried and a nonce-based policy can be tested.

- PR #129 merged: distributed PostgreSQL rate limits and Spring Boot 4.1.2/Tomcat 11.0.29 dependency baseline. Backend OSV, backend-security, backend tests, CodeQL, Gitleaks and npm audit checks passed on the exact PR head.
- PR #130 merged: refresh-token family replay protection and privileged MFA challenge row locking. Backend tests, backend-security, CodeQL, Gitleaks, npm audits and OSV checks passed on its PR head. Production rollout still requires applying V67 then V68 and verifying runtime grants/behavior.
- PR #133 merged adds integrated PostgreSQL migration-order coverage on current main. PR #132 merged adds baseline browser security headers; CSP remains deferred pending origin/script inventory.

- PR #132 merged: baseline browser headers now exist in Next.js server config and Cloudflare Pages _headers. CSP remains deferred until script/payment/API origins are inventoried and a nonce-based policy is tested.
- PR #133 merged: integrated PostgreSQL migration test for V67+V68 passed backend unit/integration tests and backend-security on its exact head; CodeQL Java and remaining workflow checks were still running at last review.


## Privileged MFA and runtime database grant update — 2026-12-06

- PR #134 merged: V69 adds privileged MFA failed-attempt and lockout state. The fifth invalid code clears the challenge and locks that account for 15 minutes; resend is limited to once per 60 seconds while a valid challenge exists. Challenge verification uses SELECT ... FOR UPDATE and invalid-attempt updates commit with the 401/429 response.
- Email OTP is still not equivalent to BuildPro's TOTP implementation. Authenticator enrollment, AES-256-GCM encrypted TOTP secrets, one-time recovery codes and TOTP step replay prevention remain open.
- PR #135 (open): ProductionDatabasePrivilegeGuard verifies that V67's rate-limit table exists and that the runtime role has SELECT/INSERT/UPDATE/DELETE. This is a startup gate; verify the grants on the actual production role.

- PR #135 merged: production startup now verifies the V67 rate-limit table exists and the runtime role has SELECT/INSERT/UPDATE/DELETE. Missing migration, missing grants or privilege-query failure blocks startup. Its backend tests, backend-security, CodeQL, OSV, npm audit and secret-scan checks passed on the exact PR head.
