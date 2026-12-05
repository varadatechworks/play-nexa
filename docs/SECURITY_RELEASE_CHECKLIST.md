# PlayNexa security release checklist

**Review date:** 2026-12-06  
**Scope:** Backend, web, native mobile, PostgreSQL, payments, uploads, CI and deployment.  
**Review method:** Source/configuration and CI evidence review. Not a penetration test, production attestation or certification.

Status labels: **Implemented** = code exists and has targeted tests; **In flight** = open PR; **Partial** = important limitations remain; **Blocked** = release must not enable the feature; **Operational verification** = deployment evidence required.

| Domain | Control | Status | Evidence / gate |
|---|---|---|---|
| Identity | BCrypt password hashing, HS256 JWT signature/issuer/expiry | Implemented | SecurityConfig, TokenService, ProductionConfigurationGuard; set prod access expiry to 15 minutes |
| Identity | Persisted refresh tokens, SHA-256 hash at rest | Implemented | RefreshToken, AuthService |
| Identity | Refresh rotation concurrency, family replay revocation, 14-day idle / 30-day absolute expiry | In flight | PR #130 merged, V68; verify production refresh replay and family revocation |
| Identity | Privileged MFA | Partial | Email OTP exists; BuildPro TOTP/AES-GCM/recovery-code parity and attempt/replay hardening remain |
| Authorization | Method security and tenant membership role replacement | Implemented / test expansion open | Endpoint-by-endpoint route/role matrix and hostile tenant tests required |
| Abuse | Shared atomic auth/recovery/upload throttling; hashed client buckets; fail closed | In flight | PR #129 merged, V67; verify production table grants and multi-replica behavior |
| Abuse | Global read/write quotas and edge volumetric DDoS controls | Partial | Not provided by PR #129; configure edge controls and design global quotas |
| Payments | Idempotency, provider signature verification, amount/currency checks, duplicate webhook handling | Implemented / expand tests | Payment service, Razorpay gateway and webhook lifecycle tests |
| Uploads | Size/type/signature validation and ClamAV before persistence | Implemented / operational verification | Production ClamAV private service and health check; image decode/re-encode remains open |
| Storage | Private object storage, retrieval authorization and encryption evidence | Partial | Verify DB/object storage at rest and private access policy; do not expose uploaded files directly |
| Browser | Refresh token inaccessible to JavaScript | Blocked | Web currently stores refresh token in localStorage; implement HttpOnly Secure SameSite cookie/BFF + CSRF/Origin checks |
| Mobile | Refresh token in OS-backed secure storage | Implemented | Expo SecureStore adapter; verify on physical Android/iOS devices |
| Audit | API mutation/error audit, correlation ID, actor and status | Implemented / partial | Hash-linked tamper evidence, retention, access, export and alerting remain |
| Database | Production runtime role non-superuser, no BYPASSRLS, V67 table/grants checked at startup | Implemented | PR #135 merged; verify actual deployed role and least-privilege grants |
| Tenancy | Shared SaaS tenant-owned rows, composite FKs, FORCE RLS and async scoping | Blocked | Keep hard-coded shared SaaS gate false; complete hostile cross-tenant tests first |
| Supply chain | CodeQL, Gitleaks, npm audit, OSV and Dependabot workflows | Partial | Backend OSV gate passed on PR #129 head; web build-tool advisories and repository settings remain || Runtime | TLS, secret rotation, backups/restore, alerting, incident response, payment reconciliation | Operational verification | Evidence required from each production deployment |
| Assurance | Role-based web/mobile UAT, accessibility, device testing, penetration testing | Open | Source tests do not replace rendered/device UAT or external assessment |

## Merge and migration order

1. PR #129: apply V67, grant runtime role SELECT, INSERT, UPDATE, DELETE on api_rate_limit_buckets, verify all required CI checks on the exact head.
2. PR #130: re-run checks against updated main, then apply V68. Do not apply V68 before V67.
3. Verify deployed rate limiting across at least two backend replicas and confirm 503/no-store when the rate-limit database is unavailable.
4. Verify concurrent refresh requests, replay of a revoked token and family-wide descendant revocation against PostgreSQL.
5. Keep shared SaaS disabled regardless of the above.

## Production sign-off evidence

- [ ] Production config guard is active and passes without logging secrets.
- [ ] JWT access lifetime is explicitly configured to 15 minutes (or approved value <=60).
- [ ] Runtime DB role is non-superuser, has no BYPASSRLS and has only required grants.
- [ ] Flyway V67 and V68 applied in order; rate-limit table grants verified.
- [ ] Rate-limit quotas coordinate across replicas and fail closed.
- [ ] ClamAV is private, healthy and production uploads fail closed on scanner outage.
- [ ] Browser refresh token is not stored in localStorage; CSRF/Origin checks are tested.
- [ ] Privileged MFA policy, attempt limit, recovery and replay protections are tested.
- [ ] Web security headers are verified from the public deployed origin.
- [ ] Dependency, CodeQL and secret-scan checks are green on release SHA.
- [ ] Audit retention/access/export/alerting policy is approved.
- [ ] Backup restore, payment reconciliation and incident response have been rehearsed.
- [ ] Role-based web/mobile UAT and external penetration testing are complete.
- [ ] Shared SaaS remains disabled until its independent tenant isolation gate is signed off.

No single percentage or test count certifies security readiness. A release is security-ready only when every applicable control has implementation evidence, negative tests, exact-SHA CI, deployment verification and an owner-approved residual-risk decision.
| Browser policy | Baseline nosniff/frame/referrer/permissions/HSTS headers | Implemented | PR #132 merged; CSP remains open pending nonce-based policy and origin inventory |


Integrated migration evidence: PR #133 merged. The combined PostgreSQL integration test confirms V67 and V68 are both present and recorded successful in Flyway history on the same test database.


Additional MFA evidence: PR #134 merged. Privileged email OTP now has five-attempt account lockout, 15-minute cooldown, 60-second resend cooldown and row-locked one-time challenge verification. TOTP authenticator parity and one-time recovery codes remain open.
