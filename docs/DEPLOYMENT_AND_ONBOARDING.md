# PlayNexa customer onboarding and deployment

**Current scope: full-featured arena booking and operations. No marketplace at launch.**

The customer chooses one of three arrangements:

| Deployment option | Infrastructure owner | Maintenance owner | Booking engine | Branding |
|---|---|---|---|---|
| `customer_hosted` | Arena | Arena or agreed vendor | Complete Jnapanam-derived engine | Arena |
| `playnexa_managed_single_tenant` | Varada Techworks | Varada Techworks | Complete engine | Arena |
| `multi_tenant_saas` | Varada Techworks | Varada Techworks | Same complete engine, once security-gated | Each arena |

A managed single-tenant customer's database and secrets must remain separate; the customer should not need to manage any servers.
The shared SaaS infrastructure uses one product codebase but requires tenant-aware storage, payments and admin.

## Onboarding wizard — required flows

1. **Arena identity:** registered legal name, display name, owner contact, address/GPS, GST/tax identity, currency and timezone.
2. **Customer hosting choice:** arena-hosted / PlayNexa-managed dedicated / multi-tenant SaaS, without changing feature entitlements.
3. **Branding:** logo, hero, colours, website/domain, English/Kannada, contact information, legal policies and privacy.
4. **Facility inventory:** sports, sites, courts, capacity and facilities, opening days/hours, schedule periods, holidays and closures.
5. **Customer online booking:** published live slots, hold/expiry, dynamic quotes, quantity/capacity control, conflict prevention, booking details and history.
6. **Revenue and billing:** base prices, peak/off-peak, offers, coupons, taxes, GST invoice/credit note, receipts, loyalty, subscriptions, shop.
7. **Merchant and refunds:** arena-owned Razorpay merchant, verified checkout/webhooks, partial/full refund controls, deduction reason, audit and reconciliation.
8. **People and operations:** customer accounts, MFA/OTP, operator, coach, shopkeeper, arena admin, check-in, QR, notifications, daily operation dashboard.
9. **Commerce and programs:** memberships, training camps, tournaments, organisers, inventory/counter sales, where enabled by the arena.
10. **UAT and publish:** test payment→booking→invoice→check-in→cancellation/refund, negative cases, roles, language, support and data backups.

Full product capability is in `packages/platform-core/deployment.mjs`. All hosting options produce the same entitlements. An operator may disable an irrelevant venue module without removing the underlying entitlement.

## Dedicated — customer-hosted or PlayNexa-managed

Both run **one arena per database**, with separate hosting configuration, domain, credentials, merchant, storage, logs and backup.
The only difference is who operates the infrastructure and who pays.
The dedicated environment generator can produce non-secret settings; it cannot deploy or verify UAT.

### Dedicated tenant bootstrap

After applying migrations and creating the first administrator account, use the [dedicated tenant bootstrap runbook](docs/architecture-kt/DEDICATED_TENANT_PROVISIONING.md) and `bash scripts/provision-dedicated-tenant.sh` to create the tenant registry row, ACTIVE subscription and confirmed OWNER membership. The script is idempotent, requires explicit owner confirmation, supports only customer-hosted and PlayNexa-managed single-tenant modes, and does not mark any SaaS domain as verified.

## Shared multi-tenant SaaS — required implementation

- A separately authenticated **platform control plane** provisions tenant ID, verified domains, membership, role bindings, branding and merchant secret references.
- One booking engine services all tenants; enforce `arena_id` on every slot, booking, hold, payment, refund, tax, invoice, notification, membership, shop order, audit log, attachment and scheduled task.
- Verify arena membership from signed identity and registered domain. Client-supplied arena IDs are selectors only, not authority.
- Use PostgreSQL RLS plus application-side scoping and tenant-specific foreign keys; test every cross-tenant read/write/export.
- Tenant-specific merchant routing, signed webhooks, idempotent payment capture/refunds, separate invoice numbers and tax identity.
- Tenant-scoped cache, file storage, reports, notifications, email/SMS senders, recurring jobs, backup/restore and data deletion.
- Test all Jnapanam booking and operational features before shared release, including malicious cross-tenant API requests.

**State:** the Java backend currently returns 503 outside dedicated hosting. Leave this safety gate intact until the real shared SaaS implementation and negative tests are complete.

## Marketing and billing

Each customer buys a complete booking + management package, not a maintenance-only service.
Subscription/service pricing can differ based on hosting costs and support SLA, but not by withholding core booking or payments. Payment gateway and messaging charges should be disclosed separately.

**Marketplace:** deferred. No automatic marketplace listings, new booking commissions or forced participation. Revisit only after the three hosting options operate reliably.

## Current demo

`npm run demo` opens an arena-branded **booking sample**. The local simulation neither holds live slots nor captures payment. To work with real bookings, use and test the imported `apps/backend`, `apps/web` and `apps/mobile` applications with their own isolated test database and sandbox merchant.

[Feature parity and release evidence checklist](PRODUCT_MODES_AND_FEATURE_PARITY.md).


## Authentication rate-limit and reverse-proxy configuration

The backend rate limiter uses the direct TCP peer address by default and ignores client-supplied `X-Forwarded-For`. When deployed behind a reverse proxy, configure only the exact trusted proxy peer addresses:

- `APP_SECURITY_TRUSTED_PROXY_ADDRESSES=10.0.0.10,10.0.0.11` (example only; replace with actual ingress peer IPs)
- `APP_SECURITY_AUTH_RATE_LIMIT_PER_MINUTE=60` (default)

The proxy must remove any client-supplied forwarding chain and append the actual connecting client address. The application walks the chain from right to left and selects the first non-trusted hop. Never add public client ranges or arbitrary CIDRs to the trusted proxy list.

The limiter is in-process and each replica maintains its own counters. Edge/shared rate limiting is required for consistent enforcement across horizontally scaled replicas. Do not present the per-process limiter as a distributed quota.

For the complete control inventory and remaining release gates, see [Security baseline and remediation register](SECURITY_BASELINE_AND_REMEDIATION.md).


## Upload malware-scanning configuration

Profile-photo and event-image uploads now invoke the ClamAV INSTREAM scanner before the database write. For production deployments, set:

- APP_SECURITY_UPLOAD_MALWARE_SCAN_ENABLED=true
- CLAMAV_HOST to the private ClamAV service hostname/address
- CLAMAV_PORT=3310 (or the private service port)
- Optional APP_SECURITY_UPLOAD_SCAN_TIMEOUT_MS=5000

Keep ClamAV reachable only from the backend network. Do not expose the daemon port publicly. The backend sends bounded 64 KiB INSTREAM chunks and rejects infected content with 422. If the scanner is disabled, misconfigured, times out or is unavailable, production upload requests return 503 and no file is persisted. Local development may leave scanning disabled; this is not a production setting.

Before enabling profile/event image uploads in production, run a clean-file, EICAR test-file (in an isolated test environment only), timeout and scanner-outage UAT. Confirm the production scanner is reachable from every backend replica.


The ClamAV scanner is applied to all backend multipart upload endpoints: profile photos, event images and booking address proofs (DL/Voter ID/Passport). Address proofs are scanned before any previous pending review is superseded. The three upload POST endpoints have a stricter ten-per-minute per-IP quota; use edge/shared throttling for multi-replica enforcement.


## Production database runtime role

Production startup verifies the current PostgreSQL role's rolsuper and rolbypassrls attributes. Use a dedicated runtime login role that is neither a superuser nor granted BYPASSRLS, and grant only the required table/sequence privileges. Do not use a database owner/admin role as the application runtime identity. Startup fails closed if the role is over-privileged or the role attributes cannot be queried. Migration ownership and runtime access should be separated where the hosting platform supports it.


## Security rollout notes — 2026-12-06

The following database and session changes are merged. Production deployment must apply them in Flyway version order:

1. **V67 — shared rate-limit counters (PR #129):** after Flyway applies the migration, grant the dedicated runtime role SELECT, INSERT, UPDATE and DELETE on api_rate_limit_buckets. The application stores only a SHA-256 bucket key, not the raw client IP. If the database is unavailable, authentication and sensitive upload endpoints intentionally fail closed with 503/no-store.
2. **V68 — refresh-token families (PR #130):** deploy only after V67 is present. Existing refresh tokens are backfilled as independent families with a 30-day absolute expiry. New sessions use a 14-day inactivity window bounded by the 30-day family expiry. Reuse of a rotated token revokes its active family and requires sign-in again.

For production:
- Set APP_ENV=production (or the Spring prod/production profile) so startup guards actually run.
- Set JWT_ACCESS_MINUTES=15 (or another explicitly approved value no greater than 60); do not rely on the development default.
- Use a dedicated non-superuser PostgreSQL runtime role with no BYPASSRLS and least-privilege grants. Keep migration ownership separate where the host supports it.
- Configure trusted proxy IPs only when the immediate peer is a controlled proxy that overwrites/normalizes X-Forwarded-For.
- Verify the ClamAV service is private, reachable and healthy; production uploads must fail closed if scanning is unavailable.
- Verify HTTPS/HSTS, CSP and other browser security headers at the actual hosting edge. Do not assume Next.js runtime headers are applied by static hosting.
- Keep browser refresh-token localStorage migration, privileged TOTP parity, hash-linked audit evidence and shared SaaS isolation as release blockers until completed.

- PR #133 merged: CI integration coverage verifies V67 and V68 are installed together and recorded as successful. Production still requires deployment-side grants and behavior verification.


## Privileged MFA rollout — V69

PR #134 merged Flyway V69. Apply it after V68. The migration adds failed-attempt and lockout fields to privileged_mfa. Privileged MFA now permits at most five invalid codes before a 15-minute lockout and enforces a 60-second resend cooldown. No new environment secret is required for this email-OTP control. TOTP authenticator parity remains a separate security requirement.

PR #135 merged: production startup now checks that api_rate_limit_buckets exists and that the active runtime role has SELECT, INSERT, UPDATE and DELETE privileges. Ensure the V67 migration and grants are present before starting the production backend.
