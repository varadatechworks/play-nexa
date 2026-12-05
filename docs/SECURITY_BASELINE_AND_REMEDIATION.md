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
