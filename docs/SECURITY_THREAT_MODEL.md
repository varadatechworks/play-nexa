# PlayNexa security threat model

**Review date:** 2026-12-05  
**Scope:** backend, web, native mobile, PostgreSQL, payment/webhook integration, uploads, deployment and CI.  
**Method:** source/configuration review using STRIDE-style threat categories. This is not a penetration test or production environment attestation.

## System and trust boundaries

PlayNexa supports three deployment patterns:

1. Customer-hosted single-tenant deployment.
2. PlayNexa-managed single-tenant deployment.
3. A future shared multi-tenant SaaS data plane.

The shared SaaS data plane is not certified and must remain blocked. The current tenant context and membership controls do not replace database-enforced row isolation.

Trust boundaries:

- Browser/mobile client to public API and reverse proxy.
- Reverse proxy to backend, including forwarded-IP headers.
- Backend to PostgreSQL and Flyway migrations.
- Backend to Razorpay APIs and webhook ingress.
- Backend to ClamAV service for uploaded documents/images.
- Backend to notification/email/SMS providers.
- Tenant host resolution, tenant membership and tenant-scoped data.
- CI runners, package registries, source repository and deployment secrets.

## Assets requiring protection

- Password hashes, access JWTs, refresh tokens, MFA/OTP challenges and device/session identifiers.
- User profiles, phone/email, booking data, address proofs and identity documents.
- Payment orders, provider references, refunds, subscription state and webhook payloads.
- Tenant configuration, membership roles, venue/operator data and financial reports.
- Audit events, correlation IDs, security configuration, DB credentials and signing secrets.
- Uploaded profile/event media and customer identity files.
- Source code, dependency manifests, build artifacts and deployment credentials.

## STRIDE review

| Threat | Attack path / impact | Existing controls | Remaining risk / acceptance gate |
|---|---|---|---|
| Spoofing | Stolen credentials, brute-force OTP/login, forged forwarding headers, stolen refresh token | BCrypt 12; JWT signature/issuer/expiry validation; privileged MFA; refresh tokens hashed and rotated; PR #101 trusted-proxy IP handling and auth/OTP throttling | Web refresh token is still in localStorage; migrate to HttpOnly Secure SameSite cookie/BFF with CSRF/origin checks. Rate limiter is per-process; use shared edge/Redis quotas |
| Tampering | Change payment amount, replay webhook, alter checkout/booking state, upload disguised malware | Server-side amount/currency checks; idempotency payload binding; Razorpay signature verification before event deduplication; file size/MIME/signature checks; ClamAV INSTREAM before all multipart persistence | Add more concurrent replay/reconciliation tests; image decode/re-encode; verify ClamAV deployment for every production replica |
| Repudiation | User/admin disputes mutation or payment action | API audit events, actor/request/status/correlation ID, User-Agent and optional location status; payment/webhook records | Coordinates are client-reported; define retention/access and immutable export/alerting. Do not claim device/location attestation |
| Information disclosure | Cross-tenant reads, exposed secrets, XSS token theft, public file access, verbose errors | Tenant membership role checks; safe error messages; production secret/config guard; production DB non-superuser/no-BYPASSRLS guard; address proof authorization; profile image MIME and nosniff | Tenant-owned rows, composite FKs and FORCE RLS remain incomplete; web localStorage refresh token; repository secret scanning/push protection settings require owner verification |
| Denial of service | OTP floods, upload floods, expensive requests, scanner outage, multi-replica bypass | Auth limiter; stricter 10/min per-IP limit on address-proof/profile-photo/event-image uploads; bounded upload sizes; ClamAV timeout/fail-closed behavior; bounded rate-limit map | Process-local quotas do not coordinate replicas; add edge/shared rate limiting, alerting and resource budgets |
| Elevation of privilege | Role escalation, tenant role confusion, privileged API access, DB superuser bypass | Method security, endpoint checks, tenant membership role replacement, privileged MFA; PR #105 rejects production superuser/BYPASSRLS DB roles | Complete route-by-route authorization matrix and hostile cross-tenant tests; shared SaaS stays disabled until database RLS and async scoping are proven |

## Implemented control evidence

- Authentication abuse: PR #101 merged. X-Forwarded-For is ignored unless the direct peer is explicitly trusted; OTP, login, refresh and recovery routes are throttled.
- Upload security: PR #102 merged for profile/event media; PR #104 merged for address proofs and stricter upload quotas. All multipart upload paths scan before persistence.
- Runtime DB privilege: PR #105 merged. Production startup fails closed if current PostgreSQL role is superuser, has BYPASSRLS, or privilege attributes cannot be verified.
- Supply-chain/SAST: PR #103 adds CodeQL Java/JavaScript, Gitleaks, production npm audit, report-only full web build-tool inventory, recursive OSV scanning, a blocking backend-only OSV gate for backend changes and weekly Dependabot. The first OSV run found 65 records (18 backend, 47 web); backend dependency remediation is tracked in PR #106.
- Gitleaks allowlist is limited to two test-only files and exact deterministic test JWT fixture values. It does not ignore test directories generally.
- Production npm audit is green for web and mobile. The full mobile inventory is clean. The full web inventory has 15 build-tool advisories (6 moderate, 9 high); OSV found 47 web lockfile findings including vulnerable Undici, ws, Vite, sharp, image-size, esbuild and Satori versions. These require reviewed upgrades and build validation.

## Release blockers and required evidence

1. **Shared SaaS:** tenant-owned schema and tenant IDs, composite foreign keys/unique constraints, ENABLE + FORCE RLS, non-superuser/no-BYPASSRLS runtime role, transaction-local app.tenant_id, and hostile cross-tenant tests for bookings, holds, payments/refunds, shop, memberships, coaching, tournaments, invoices, reports, files, webhooks, queues and caches.
2. **Web session storage:** remove refresh tokens from browser localStorage/JavaScript. Use HttpOnly Secure SameSite cookies or server-side BFF and CSRF/origin protection.
3. **Distributed abuse protection:** shared atomic limiter across replicas, plus monitoring and alerts.
4. **Uploads:** provision private ClamAV in every production environment; verify clean/infected/unavailable cases; decode/re-encode supported images.
5. **Dependencies:** resolve the 15 web build-tool advisories through reviewed, tested upgrades; keep production npm audit blocking; retain OSV results for Maven and npm; enable GitHub dependency graph/alerts and repository secret scanning/push protection.
6. **Audit operations:** define retention, restricted access, export, alerting and deletion; distinguish client-reported coordinates from trusted location.
7. **Operational resilience:** verify TLS/HSTS, secret rotation, least-privilege migration/runtime roles, encrypted backups, restore rehearsal, payment reconciliation and security incident response.
8. **Assurance:** role-based web/mobile UAT, device testing, dependency review, external penetration testing and security sign-off.

## Security release rule

No single percentage or test count certifies security readiness. Each control must have code evidence, negative tests, green CI on the exact SHA, deployment configuration evidence and a maintained operator/QA runbook. Do not enable shared SaaS or claim 98% security readiness while any P0/P1 release blocker above remains open.


## Security review delta — 2026-12-06

| Threat | PlayNexa status | Required mitigation / verification |
|---|---|---|
| Distributed authentication abuse | The prior in-memory limiter could be bypassed across replicas and reset on restart. PR #129 replaces it with atomic PostgreSQL counters and fail-closed 503 behavior. | Merge only after backend/security/OSV checks pass. Ensure runtime DB role can use V67 table. Add edge-level volumetric controls; this limiter is not a DDoS service. |
| Refresh-token replay and concurrent rotation | Prior refresh rotation revoked one token but did not revoke active descendants and did not serialize concurrent refreshes. PR #130 adds row locking, family lineage, replay-family revocation and 14-day idle/30-day absolute bounds. | Merge after PR #129 and re-run exact checks; V67 must precede V68. Validate replay and concurrent refresh against PostgreSQL integration tests. |
| Browser token theft via XSS | Web refresh token remains in localStorage; native mobile uses SecureStore. | HttpOnly Secure SameSite cookie or BFF, strict Origin validation and CSRF controls; reduce JS token exposure. |
| Privileged MFA compromise | Email OTP is implemented, but BuildPro's TOTP/AES-GCM/recovery-code pattern is not present in PlayNexa. | Add attempt throttling, one-time challenge/replay protection, secure TOTP secret encryption and one-time recovery codes, or document explicit residual-risk acceptance. |
| Audit tampering/repudiation | API audit events exist but a hash-linked append-only chain and operational retention controls are not evidenced. | Add tamper evidence, restricted access, retention, alerting and tested export/recovery. |
| Supply-chain compromise | CodeQL, Gitleaks, npm audit and OSV workflows exist. PR #129 includes Spring Boot 4.1.2/Tomcat 11.0.29 and its backend OSV gate passed on the observed head. | Keep backend OSV blocking. Resolve web build-tool advisories; verify dependency graph, Dependabot alerts and repository secret-scanning/push-protection settings. |

### Release boundaries reaffirmed

- PR #129 adds shared, database-backed quotas only for authentication/recovery/password and sensitive upload routes. It is not equivalent to BuildPro's persistent global read/write quota policy.
- PR #130 adds refresh-token family revocation; it does not remove the browser localStorage exposure.
- ClamAV covers identified multipart upload routes but does not replace safe image decoding/re-encoding or private object-storage authorization.
- Email OTP MFA is not TOTP MFA. Do not state BuildPro MFA parity until authenticator enrollment, encrypted secret storage, recovery codes, attempt limits and replay tests are implemented.
- Shared SaaS remains blocked. Database runtime-role least privilege alone does not provide tenant row isolation.
- All production security claims require deployed configuration evidence, not just source code or CI.
- PR #132 merged adds baseline browser response headers for both Next.js and Cloudflare Pages static hosting. Content Security Policy remains open pending an origin/script inventory and nonce-based implementation; do not count the header PR as CSP completion.


- PR #129 and PR #130 are now merged. PR #133 validates both security migrations together on current main. PR #132 has merged baseline browser-header hardening; CSP remains open.


## Additional MFA and runtime configuration controls — 2026-12-06

- PR #134 merged: privileged email MFA now locks the account for 15 minutes after five invalid codes, applies a 60-second resend cooldown, and serializes challenge verification with a row lock. This is account-scoped protection in addition to the shared IP/route limiter.
- TOTP authenticator enrollment, AES-256-GCM secret protection, one-time recovery codes and TOTP replay prevention remain open; email OTP must not be described as full BuildPro MFA parity.
- PR #135 is in flight: production startup verifies the V67 rate-limit table and the runtime role's SELECT/INSERT/UPDATE/DELETE grants; startup fails closed when the table or privileges are missing.
