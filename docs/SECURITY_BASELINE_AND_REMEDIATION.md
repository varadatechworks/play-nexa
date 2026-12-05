# PlayNexa security baseline, BuildPro comparison and remediation register

**Review date:** 2026-12-05  
**Review type:** repository/source/configuration and regression-test review. This is not a penetration test, production configuration attestation, or independent compliance certification.

See the companion [STRIDE threat model](SECURITY_THREAT_MODEL.md) for trust boundaries, protected assets, abuse scenarios and release blockers.

## Executive status

PlayNexa has meaningful security foundations: BCrypt password hashing, issuer-validated HS256 JWTs, hashed/rotated refresh tokens, privileged MFA, method and tenant-membership authorization, production configuration checks, payment idempotency, signed webhook verification, API audit events, upload size/type checks, ClamAV scanning, and a fail-closed shared-SaaS gate.

The highest-risk architectural gap remains **shared SaaS tenant data-plane isolation**. The code-level shared SaaS certification flag remains false; shared SaaS must not be enabled by environment variables or deployment configuration alone.

Current operational risks and status:
1. PR #101 is merged: authentication rate limiting ignores untrusted X-Forwarded-For values and covers auth/OTP/recovery routes. The limiter remains process-local and does not enforce a consistent quota across replicas.
2. PRs #102 and #104 are merged: all three MultipartFile upload paths—profile photos, event images and booking address proofs—scan through ClamAV INSTREAM before persistence. Production uploads fail closed with 503 if scanning is disabled or unavailable; sensitive uploads also have a ten-per-minute per-IP quota. Image decode/re-encode remains open.
3. PR #105 is merged: production startup rejects PostgreSQL runtime roles that are superuser, have BYPASSRLS, or cannot be verified.
4. PR #103 adds CodeQL, Gitleaks, production npm audit, recursive OSV dependency scanning and weekly Dependabot. Production npm audits are green for web/mobile; mobile full inventory is clean. The first OSV run reported 65 findings: 18 backend findings across Jackson 2/Jackson 3/Tomcat and 47 web lockfile findings across Undici, ws, Vite, sharp, image-size, esbuild and Satori. PR #106 addresses the backend dependency baseline; the web build-tool dependency set still needs a reviewed remediation. OSV remains report-only pending triage and remediation.
5. Shared tenant membership/context checks are not equivalent to tenant-owned database rows, composite foreign keys, PostgreSQL FORCE RLS, or tenant-aware asynchronous work.
6. Web refresh tokens are still stored in localStorage and remain accessible to same-origin JavaScript; migrate to HttpOnly Secure SameSite cookies or a server-side BFF with CSRF/origin protections. Mobile native uses Expo SecureStore.
7. Audit location/device/session fields are not proof of physical client location or device identity. Client coordinates must be treated as untrusted metadata.
8. GitHub dependency graph/alerts and repository secret-scanning/push-protection settings require owner verification.

## BuildPro comparison

BuildPro is the implementation reference, not a claim that the two applications share code or deployment infrastructure.

| Control | BuildPro evidence | PlayNexa source status | Action |
|---|---|---|---|
| Password hashing and JWT auth | Authentication implementation commit `6ee4381`; password hashing, access tokens and JWT filter | Present: BCrypt strength 12, HS256 JWT, issuer validation and production secret checks | Keep; continue negative tests for expired/invalid tokens and account state |
| Refresh-token lifecycle | BuildPro auth implementation included persisted refresh tokens, rotation, logout/revocation | Present: opaque random refresh tokens are SHA-256 hashed at rest; refresh revokes old token and issues a new one; logout revokes | Keep; add replay/concurrent-refresh tests and verify family-wide reuse revocation policy |
| Role authorization | BuildPro role authorization was implemented alongside workflow features | Present: method security plus tenant membership role replacement; platform SUPER_ADMIN remains distinct | Continue endpoint-by-endpoint authorization matrix and hostile tenant tests |
| Authentication abuse controls | BuildPro had authentication rate-limit negative tests in the verified security suite | Present: PR #101 merged; forwarded-IP trust is restricted to explicitly configured proxies and auth/OTP/recovery endpoints are covered by negative tests | Move quotas to shared infrastructure for multi-replica deployments |
| Payment idempotency/replay | BuildPro PR #15 added payment idempotency/replay protection | Present: user-scoped idempotency keys and payload mismatch conflict; signed webhook checked before deduplication | Continue concurrent duplicate and provider failure tests |
| Webhook authenticity | BuildPro's payment workflow used replay protection | Present: Razorpay webhook signature is verified before event ID deduplication; amount/currency checks guard capture | Continue invalid-signature, duplicate-event and reconciliation tests |
| Malware scanning for uploads | BuildPro security commit `baacbf1` added a simulated ClamAV INSTREAM request test before the response | Present: PRs #102 and #104 merged; PlayNexa scans profile photos, event images and booking address proofs before persistence, rejects infected bytes and fails closed on scanner outage | Provision and verify the private ClamAV service in every production environment; add image decode/re-encode |
| Audit/event evidence | BuildPro requirement: timestamp, user, role, action/entity IDs, device/session when available and location status without inventing coordinates | PlayNexa has API audit events, actor, request path/status, correlation ID, User-Agent and optional client location headers | Verify retention/access; add explicit device/session identifiers where available; label coordinates as client-reported |
| CI quality/security | BuildPro uses negative tests and a configured JaCoCo gate; latest reported baseline was 174 tests, 0 failures, ~34% instructions/~33% branches | PlayNexa has backend JaCoCo, backend/web/mobile/platform tests and targeted security tests | Add dependency, secret and SAST gates; do not treat test count as coverage |

## Implemented PlayNexa controls and evidence

### Identity and session management
- Passwords use BCrypt with strength 12.
- Access tokens use HS256, configured issuer, issued-at and expiry claims. The decoder validates the issuer and default JWT validators.
- Production startup validation runs before DataSource/Flyway startup through the environment post-processor and is retained at application-ready as defence in depth.
- Production requires explicit database credentials, a strong non-placeholder JWT key, a canonical public HTTPS issuer, short access-token lifetime (1–60 minutes), explicit HTTPS CORS origins, Razorpay credentials/provider, non-test OTP/reset settings, and an explicit dedicated hosting mode.
- Refresh tokens are opaque random values; only their SHA-256 hashes are persisted. Refresh revokes the presented token and issues a replacement; device signature hash is checked when one was bound. Logout revokes the presented token.
- Privileged membership roles are subject to MFA policy. Test OTP is blocked on production profiles.

### Authorization and tenancy
- Spring method security is enabled; endpoint policies and role checks are present.
- PR #105 adds a production ApplicationRunner guard that checks the effective PostgreSQL role and blocks startup if it is superuser, has BYPASSRLS, or the role attributes cannot be verified. Production must use a dedicated least-privilege runtime role.
- Tenant membership filter replaces global tenant roles with the active role for the resolved tenant.
- Tenant context is resolved from verified host or trusted dedicated deployment configuration; no client-supplied tenant ID header is authority.
- Shared SaaS is blocked by a hard-coded certification flag and a separate shared-hosting safety gate.
- **Not complete:** tenant-owned data tables are not comprehensively tenant-keyed and protected by forced RLS/composite relationships. No shared SaaS release is permitted until the checklist in `architecture-kt/TENANT_CONTEXT_AND_SAAS_RELEASE_GATE.md` is complete.

### Payments
- Payment creation requires a bounded idempotency key scoped to user; a reused key with a different purchase/promotion/loyalty payload returns conflict.
- Razorpay webhook signatures are checked before checking duplicate event IDs.
- Capture processing validates amount and currency and preserves unmatched/late captures for reconciliation rather than blindly granting access.
- Refund, recurring billing and provider-failure tests exist; continue expanding concurrent/idempotency and failure-recovery tests.

### Uploads and content
- Profile image uploads enforce a 5 MB limit, supported image media types and file signatures, then invoke ClamAV INSTREAM before storing bytes in PostgreSQL.
- Event image uploads enforce a 2 MB limit and supported image signatures, invoke ClamAV before persistence and set `X-Content-Type-Options: nosniff` on media responses.
- Booking address proofs enforce a 2 MB limit, allowed DL/Voter ID/Passport types and JPEG/PNG/PDF signatures, then invoke ClamAV before superseding an existing pending review or persisting the new document.
- Address-proof, profile-photo and event-image POST endpoints have a stricter ten-per-minute per-IP quota (PR #104); quotas remain process-local.
- In production, scanning disabled, scanner misconfiguration, timeout or scanner outage returns 503 and the upload is not persisted. Configure `APP_SECURITY_UPLOAD_MALWARE_SCAN_ENABLED=true`, `CLAMAV_HOST` and `CLAMAV_PORT` on the private service network.
- In local development, scanning is opt-in; production profiles fail closed. Signature validation and antivirus scanning do not replace image decoding/re-encoding, which remains open.

### Audit and privacy
- API mutation and error outcomes are recorded with actor ID when authenticated, request method/path, status, correlation ID, client socket address, User-Agent and optional location status/coordinates.
- Error responses use stable safe codes/correlation references; the admin audit filter avoids logging request bodies and secrets.
- Client coordinates and User-Agent are untrusted claims, not device/location attestation. Define retention, access control, export and deletion policies before production compliance claims.

### Runtime and CI
- Backend Docker runtime uses a dedicated non-root spring user.
- Backend CI runs Maven verify with PostgreSQL integration tests and JaCoCo reporting; platform, web and mobile contract jobs are separate.
- PR #103 adds CodeQL Java and JavaScript/TypeScript analysis, Gitleaks full-history scanning, blocking production npm audits, a report-only full web dependency inventory, recursive OSV scanning for Maven/npm, a separate blocking backend-only OSV gate for backend changes, and weekly Dependabot updates. The first recursive OSV scan completed successfully and reported 65 findings (18 backend, 47 web); PR #106 is the backend dependency remediation. The security scans and contract jobs must pass on the latest exact PR head before merge.
- Gitleaks allowlists only exact deterministic test JWT fixture values in two test-only files; it does not broadly ignore test paths.
- Production npm audit is green for web and mobile. Full mobile dependency inventory is clean. Full web build-tool inventory reports 15 advisories (6 moderate, 9 high); those toolchain upgrades need separate compatibility/build validation and are not hidden by the blocking production audit.
- OSV scanning includes Maven transitive dependency resolution and npm lockfiles; it is report-only until the initial result set is triaged and suppressions/upgrade work are reviewed.
- The repository dependency graph was unavailable to the Dependency Review action. Enable dependency graph/Dependabot alerts and GitHub secret scanning/push protection in repository settings, then verify those settings separately.
- Web/mobile contract counts are not app-source coverage. No browser/device UAT or complete frontend/mobile source coverage claim is made here.
- Web refresh tokens are currently in localStorage; move web sessions to HttpOnly Secure SameSite cookies or a server-side BFF, with CSRF/origin protections, before a stronger XSS/session-security claim.

## Remediation register

| Priority | Gap | Required implementation / evidence | Status |
|---|---|---|---|
| P0 | Shared SaaS data isolation | Tenant-owned schema, tenant IDs, composite FKs/unique constraints, FORCE RLS, non-superuser DB role, transaction-local tenant context, async/cache/storage/webhook scope, hostile cross-tenant tests | Production non-superuser/no-BYPASSRLS role is now enforced (#105); tenant schema/RLS/context/scoping tests remain open and shared mode blocked |
| P1 | Auth rate-limit spoofing and OTP coverage | Trust XFF only behind explicit trusted proxy; cover login, refresh, registration, SMS/email OTP and recovery; 429 + Retry-After | Implemented and merged (#101); process-local only |
| P1 | Distributed auth/upload quotas | Shared Redis/database/edge limiter with atomic fixed/sliding window, fail-closed policy and abuse telemetry | Auth routes and sensitive uploads are rate-limited per process (#101, #104); shared quota and abuse telemetry remain open |
| P1 | Upload malware and content sanitization | ClamAV INSTREAM or equivalent scanner, bounded stream, timeout, fail closed on scanner unavailable, infected-file rejection, image decode/re-encode | All MultipartFile paths scan before persistence (#102, #104); production service provisioning and image re-encoding open |
| P1 | Web refresh-token exposure | Replace localStorage refresh-token storage with HttpOnly Secure SameSite cookie or server-side BFF; add CSRF/origin checks and session regression tests | Open; mobile native uses SecureStore |
| P1 | Dependency, secret and SAST scanning | PR dependency review, scheduled full dependency scan, secret scanning, Java/JS SAST; actionable severity policy and documented suppressions | CodeQL/Gitleaks and production npm audit gates merged and green (#103); full web dev-tool inventory still has 15 advisories, Maven full dependency scan and repository settings remain open |
| P1 | Refresh replay policy | Concurrent refresh/reuse tests; consider token-family revocation and user session revocation policy | Partial |
| P1 | Tenant authorization coverage | Route inventory and role matrix with negative tests for every privileged endpoint and tenant | Partial |
| P2 | Audit device/session evidence | Record trusted session/device identifiers when available; clearly mark client-reported location; retention and access policy | Partial |
| P2 | Web/mobile source coverage and security tests | Instrument source coverage, add auth/session storage/permission tests, browser/device UAT | Open |
| P2 | Production operational evidence | Verify actual env values without exposing secrets, TLS/headers, DB least privilege, backup restore, log retention, key rotation, alerting | Deployment verification required |

## Release acceptance gates

A release may claim a control as complete only when:
1. The code path is implemented and code-reviewed.
2. Negative tests demonstrate the denial/failure path and regression behavior.
3. CI evidence is green on the exact commit SHA.
4. Deployment configuration and runtime behavior are verified in the target environment.
5. Relevant runbooks, data-flow diagrams, threat model and operator/QA test matrix are updated.

Do not claim 98% security readiness from a test count or backend coverage percentage. Security readiness is a set of independently evidenced controls, including operational and tenant isolation gates.


## Security parity review — 2026-12-06

This review compares PlayNexa against the BuildPro security patterns previously implemented: short-lived JWTs; persisted/revocable sessions; refresh-token rotation and replay-family revocation; role-based endpoint enforcement; privileged MFA; shared fail-closed abuse quotas; payment idempotency and webhook authenticity; tamper-evident audit evidence; private file handling with malware scanning; dependency/SAST/secret scanning; and operational monitoring/backup controls.

### Changes under review (not merged until exact-head CI passes)

- **PR #129 — shared authentication/upload throttling and dependency baseline.** Replaces the per-process ConcurrentHashMap with atomic PostgreSQL fixed-window counters shared by backend replicas. Persisted bucket keys are SHA-256 hashed; trusted-proxy-only forwarding logic and stricter upload limits remain. If the counter store fails, protected endpoints return 503/no-store. Adds Flyway V67. The PR also upgrades Spring Boot to 4.1.2 and Tomcat to 11.0.29; its backend OSV gate and backend-security suite passed on the latest observed head. Backend tests and CodeQL Java were still running at the last check.
- **PR #130 — refresh-token family replay protection.** Adds token-family lineage, a 14-day inactivity expiry bounded by a 30-day absolute family expiry, row-locked refresh/logout, and family-wide revocation on reuse, device mismatch, expiry/inactive account and logout. Adds Flyway V68 and focused tests. Its backend tests and other checks passed on the branch snapshot, but the backend OSV gate failed against the pre-upgrade base. Re-run exact checks after PR #129 updates main; merge V67 before V68.

### BuildPro parity matrix — refreshed

| Control | PlayNexa status | Evidence / next action |
|---|---|---|
| Password hashing and signed JWT | Implemented | BCrypt strength 12; HS256 with issuer/expiry validation. Production guard requires a strong key and 1–60 minute access expiry. Set production JWT_ACCESS_MINUTES=15 to match the short-lived BuildPro policy; the development default is intentionally rejected in production. |
| Persisted refresh sessions | Implemented, replay hardening in PR #130 | Opaque random refresh tokens are SHA-256 hashed at rest. Family-wide replay revocation and 14/30-day idle/absolute bounds are pending merge and CI. |
| RBAC and tenant role replacement | Implemented with release gaps | Spring method security and tenant membership role replacement exist. Finish endpoint-by-endpoint authorization matrix and hostile cross-tenant tests. |
| Privileged MFA | Partial | PlayNexa uses an email OTP challenge for privileged roles. It does not yet match BuildPro's TOTP authenticator, AES-256-GCM protected authenticator secret, one-time recovery codes and explicit replay controls. Keep privileged MFA mandatory; design and test authenticator enrollment/recovery before claiming parity. |
| Authentication/upload abuse controls | Distributed implementation in PR #129 | PostgreSQL counters coordinate replicas and fail closed. This protects auth/recovery/password and sensitive upload routes, not every API read/write. Edge volumetric DDoS controls and global read/write quotas remain separate work. |
| Payment integrity | Implemented with further test expansion | User-scoped idempotency, Razorpay signature verification before event deduplication, amount/currency validation, duplicate-event handling and refund reconciliation tests. Continue concurrent replay/provider outage tests. |
| Upload security | Implemented with operational and transformation gaps | Profile photos, event images and address proofs scan through ClamAV before persistence and production fails closed. Verify private ClamAV deployment; image decode/re-encode and private object-storage migration remain open. |
| Audit evidence | Partial | API mutation/error events capture actor/request/status/correlation and client-reported metadata. Hash-linked tamper evidence, explicit retention, restricted export and alerting are not yet verified. |
| Web session protection | Open high priority | Browser refresh tokens remain in localStorage and are accessible to same-origin JavaScript. Migrate to HttpOnly Secure SameSite cookies or a server-side BFF with explicit CSRF and Origin validation. Mobile uses Expo SecureStore. |
| Runtime/database isolation | Dedicated mode hardened; shared SaaS blocked | Production rejects superuser/BYPASSRLS runtime roles. Tenant-owned tables, composite tenant FKs, FORCE RLS and async tenant scoping remain incomplete; do not enable shared SaaS. |
| Supply-chain and code scanning | Partially implemented | CodeQL, Gitleaks, npm audits, OSV and Dependabot workflows exist. PR #129 backend OSV gate passed after the Spring Boot/Tomcat upgrade. Full web build-tool advisories, repository security settings and whole-repository OSV triage remain open. |
| Security headers and browser policy | Baseline implemented; CSP/deployment verification open | PR #132 adds HSTS, frame, MIME, referrer and permissions headers for Next.js and Cloudflare Pages. A nonce-based CSP and public-origin verification remain open. |
| Operational resilience | Not yet evidenced end-to-end | Verify encrypted backups and restore, secret rotation, alerting, incident response, TLS/HSTS, ClamAV health, payment reconciliation and least-privilege migration/runtime identities. |

### Prioritized remaining work

**P0 — before production sign-off**
1. Merge PR #129 only after every required check passes on its exact head; apply V67 and grant the runtime role table privileges.
2. Merge PR #130 only after rebasing/rechecking against V67; apply V68 in order.
3. Remove browser refresh-token access from localStorage using an HttpOnly cookie/BFF design with CSRF/Origin protections.
4. Complete privileged MFA parity or explicitly approve the email-OTP residual risk with attempt limits, replay protection and recovery procedure.
5. Keep shared SaaS disabled until tenant-owned schema, composite relationships, ENABLE+FORCE RLS, transaction-local tenant context and hostile sync/async isolation tests are complete.
6. Verify production ClamAV, database privileges, TLS/security headers, backups and monitoring in the deployed environment.

**P1 — before security parity is claimed**
1. Add global/shared read/write quotas and edge abuse protection beyond the auth/upload route limiter.
2. Add tamper-evident/hash-linked audit events and retention/export/alerting policy.
3. Re-encode images after decoding and move sensitive files to private object storage with authorization at retrieval.
4. Resolve web build-tool dependency advisories and enable repository dependency graph, Dependabot alerts, secret scanning and push protection.
5. Complete role-based web/mobile UAT, Android device testing and external penetration testing.

A source review and green CI do not prove production configuration or constitute a penetration test. Do not convert these controls into a single unverified percentage.
- **PR #132 — baseline web response headers.** Adds nosniff, frame denial, strict-origin referrer policy, permissions policy and HSTS to Next.js hosting and Cloudflare Pages static headers, with contract tests. CSP is deliberately deferred until third-party scripts, payment flows and image/API origins are inventoried; use a nonce-based policy rather than an unsafe-inline policy.


### Integrated migration verification
- PR #129 and PR #130 are merged. Main contains V67 and V68 in ascending Flyway order.
- PR #133 adds a PostgreSQL integration test that asserts both versions are successfully recorded and the new table/columns exist together. Keep production rollout blocked until that combined CI check passes and deployment DB grants are verified.
- PR #132 adds baseline web headers and remains open; CSP is still deferred pending a script/origin inventory.

- PR #132 merged: baseline browser headers are implemented in both hosting paths; CSP and deployed-origin verification remain open.
- PR #133 merged: the combined V67/V68 PostgreSQL integration test passed, alongside backend-security, CodeQL, Gitleaks and dependency gates.


## Privileged MFA and runtime grant hardening — 2026-12-06

- **PR #134 merged (V69):** privileged email-MFA challenges now have a five-invalid-code limit, a 15-minute account-level lockout, a 60-second resend cooldown, and row-locked one-time verification. Failed-attempt updates commit even when the API returns 401/429. This closes the distributed-IP bypass for repeated guesses against one privileged account.
- BuildPro TOTP parity remains open: PlayNexa still uses email OTP and does not yet provide TOTP authenticator enrollment, AES-256-GCM secret encryption, one-time recovery codes or authenticator-step replay prevention.
- **PR #135 merged:** production startup now verifies that V67's api_rate_limit_buckets table exists and that the runtime DB role has SELECT/INSERT/UPDATE/DELETE privileges. This prevents a production instance from starting with a rate limiter that would fail closed on every protected request.

- PR #135 merged: the V67 table and required runtime grants are now checked during production startup, in addition to request-time fail-closed throttling.
