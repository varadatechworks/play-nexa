# PlayNexa security baseline, BuildPro comparison and remediation register

**Review date:** 2026-12-05  
**Review type:** repository/source/configuration and regression-test review. This is not a penetration test, production configuration attestation, or independent compliance certification.

## Executive status

PlayNexa already has meaningful security foundations: JWT issuer validation, password hashing, refresh-token hashing/rotation/revocation, privileged MFA, endpoint/method authorization, tenant-membership role scoping, a production configuration guard, payment idempotency, signed webhook verification, audit events, upload size/type checks, and a fail-closed shared-SaaS gate.

The highest-risk architectural gap remains **shared SaaS tenant data-plane isolation**. The code-level shared SaaS certification flag remains false; shared SaaS must not be enabled by environment variables or deployment configuration alone.

The highest-risk operational gaps found in this source review are:
1. Authentication rate limiting previously trusted arbitrary `X-Forwarded-For` values and did not cover OTP registration/email OTP endpoints. The fix and negative tests are in PR #101; see CI status before considering it complete.
2. The rate limiter is process-local. It does not enforce a consistent quota across multiple backend replicas.
3. Profile and event image uploads validate size, MIME/signature and storage boundaries, but no antivirus/malware scanning or image re-encoding is present.
4. CI has unit/integration/contract and selected security regression jobs, but this review did not find a complete dependency vulnerability, secret scanning, or SAST/code-scanning gate.
5. Tenant context/membership authorization is not equivalent to tenant-owned database rows, composite foreign keys, PostgreSQL RLS, or tenant-aware asynchronous work.
6. Audit location/device/session fields are not proof of the physical client location or device identity. Client-supplied coordinates must be treated as untrusted metadata.

## BuildPro comparison

BuildPro is the implementation reference, not a claim that the two applications share code or deployment infrastructure.

| Control | BuildPro evidence | PlayNexa source status | Action |
|---|---|---|---|
| Password hashing and JWT auth | Authentication implementation commit `6ee4381`; password hashing, access tokens and JWT filter | Present: BCrypt strength 12, HS256 JWT, issuer validation and production secret checks | Keep; continue negative tests for expired/invalid tokens and account state |
| Refresh-token lifecycle | BuildPro auth implementation included persisted refresh tokens, rotation, logout/revocation | Present: opaque random refresh tokens are SHA-256 hashed at rest; refresh revokes old token and issues a new one; logout revokes | Keep; add replay/concurrent-refresh tests and verify family-wide reuse revocation policy |
| Role authorization | BuildPro role authorization was implemented alongside workflow features | Present: method security plus tenant membership role replacement; platform SUPER_ADMIN remains distinct | Continue endpoint-by-endpoint authorization matrix and hostile tenant tests |
| Authentication abuse controls | BuildPro had authentication rate-limit negative tests in the verified security suite | PlayNexa has an in-process filter; PR #101 fixes forwarded-IP trust and broadens coverage to auth/OTP/password routes | Merge only after green CI; later move quotas to shared infrastructure for multi-replica deployments |
| Payment idempotency/replay | BuildPro PR #15 added payment idempotency/replay protection | Present: user-scoped idempotency keys and payload mismatch conflict; signed webhook checked before deduplication | Continue concurrent duplicate and provider failure tests |
| Webhook authenticity | BuildPro's payment workflow used replay protection | Present: Razorpay webhook signature is verified before event ID deduplication; amount/currency checks guard capture | Continue invalid-signature, duplicate-event and reconciliation tests |
| Malware scanning for uploads | BuildPro security commit `baacbf1` added a simulated ClamAV INSTREAM request test before the response | **Gap:** PlayNexa validates image signatures and size but does not scan uploaded bytes with ClamAV | Add scanner integration and fail closed for production uploads before declaring parity |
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
- Profile image uploads enforce a 5 MB limit, supported image media types and file signatures, then store bytes in PostgreSQL.
- Event image uploads enforce a 2 MB limit and supported image signatures; responses set `X-Content-Type-Options: nosniff`.
- **Not complete:** no antivirus/malware scanner or image decoder/re-encoder is currently wired into these upload paths. Signature checks alone do not establish that content is benign or structurally safe.

### Audit and privacy
- API mutation and error outcomes are recorded with actor ID when authenticated, request method/path, status, correlation ID, client socket address, User-Agent and optional location status/coordinates.
- Error responses use stable safe codes/correlation references; the admin audit filter avoids logging request bodies and secrets.
- Client coordinates and User-Agent are untrusted claims, not device/location attestation. Define retention, access control, export and deletion policies before production compliance claims.

### Runtime and CI
- Backend Docker runtime uses a dedicated non-root `spring` user.
- Backend CI runs Maven verify with PostgreSQL integration tests and JaCoCo reporting; platform, web and mobile contract jobs are separate.
- Web/mobile contract counts are not app-source coverage. No browser/device UAT or complete frontend/mobile source coverage claim is made here.
- **Not evidenced in the current workflow inventory:** automated dependency vulnerability scanning across all ecosystems, secret scanning, and SAST/code scanning. Add and validate these gates.

## Remediation register

| Priority | Gap | Required implementation / evidence | Status |
|---|---|---|---|
| P0 | Shared SaaS data isolation | Tenant-owned schema, tenant IDs, composite FKs/unique constraints, FORCE RLS, non-superuser DB role, transaction-local tenant context, async/cache/storage/webhook scope, hostile cross-tenant tests | Open; shared mode blocked |
| P1 | Auth rate-limit spoofing and OTP coverage | Trust XFF only behind explicit trusted proxy; cover login, refresh, registration, SMS/email OTP and recovery; 429 + Retry-After | PR #101; CI pending |
| P1 | Distributed auth quotas | Shared Redis/database/edge limiter with atomic fixed/sliding window, fail-closed policy and abuse telemetry | Open; process-local limiter is not distributed |
| P1 | Upload malware and content sanitization | ClamAV INSTREAM or equivalent scanner, bounded stream, timeout, fail closed on scanner unavailable, infected-file rejection, image decode/re-encode | Open |
| P1 | Dependency, secret and SAST scanning | PR dependency review, scheduled full dependency scan, secret scanning, Java/JS SAST; actionable severity policy and documented suppressions | Open |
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
