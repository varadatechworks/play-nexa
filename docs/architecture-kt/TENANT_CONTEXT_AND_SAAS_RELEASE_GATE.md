# Tenant context and shared SaaS release gate

## Implemented foundation in this branch

- Verified tenant-domain resolution normalizes hostnames, requires a verified domain, ACTIVE tenant lifecycle and a TRIAL/ACTIVE subscription whose period has not expired.
- Dedicated hosting modes now distinguish customer-hosted and PlayNexa-managed single-tenant deployments; both remain dedicated databases with the full feature set.
- Request tenant context is resolved from the verified host for SaaS, or from the deployment's configured tenant ID for a dedicated tenant. No client-supplied tenant header is trusted.
- Tenant membership authorization runs after JWT authentication. It replaces global tenant-admin/operator/coach/shopkeeper/customer roles with the role attached to the resolved tenant.
- Customer users are enrolled as CUSTOMER in a tenant on first authenticated visit; privileged roles require an explicit ACTIVE tenant membership. SUPER_ADMIN remains a platform-level role.
- Privileged MFA evaluation uses ACTIVE OWNER/ADMIN tenant membership when a tenant context is present; global ADMIN does not carry into a tenant where the user is not an administrator. Platform SUPER_ADMIN always requires MFA. JWTs use the reserved HTTPS issuer `https://playnexa.invalid` by default; production should set `JWT_ISSUER` to its canonical HTTPS issuer.
- Operator assignment, front-desk and equipment-inventory authorization consults ACTIVE tenant membership when tenant context is present. A global ADMIN role cannot bypass another tenant's operator facility scope; platform SUPER_ADMIN retains the platform-wide bypass.
- Organizer standings updates are limited to tournaments owned by the authenticated organizer; tenant ADMIN/SUPER_ADMIN roles retain broader administration rights.
- Tournament organizer application approval, organizer creation and the approved-organizer picker use ACTIVE tenant memberships when tenant context is present. Global ORGANIZER/ADMIN roles cannot grant tournament permissions in another tenant.
- Privileged MFA evaluation uses ACTIVE OWNER/ADMIN tenant membership when a tenant context is present; a global ADMIN does not carry into a tenant where the user is not an administrator. Platform SUPER_ADMIN remains privileged and subject to MFA.
- Access tokens use the configured canonical HTTPS `JWT_ISSUER`; the resource server validates the same issuer on incoming JWTs. Production requires a real public HTTPS issuer and rejects placeholder domains. Set the identical value on every backend instance before rollout; existing tokens minted with the old issuer must be allowed to expire or users must re-authenticate.
- Context is cleared in a finally block at request completion. Health checks do not require tenant context.
- The context filter is opt-in through `PLAYNEXA_TENANT_CONTEXT_ENABLED=false` by default. Use `DEDICATED_TENANT_PROVISIONING.md` to create the registry row and first OWNER membership for dedicated deployments before enabling tenant context.
- `TenantContextFilter` returns 503 for shared SaaS using a hard-coded code-level certification constant. `PLAYNEXA_SHARED_SAAS_READY=true` alone cannot open the gate. `ProductionConfigurationGuard` also rejects shared SaaS in production.

## Explicitly not complete

This foundation is **not** tenant data-plane isolation and does not authorize shared SaaS. No tenant-owned business table has yet been made tenant-scoped by database policy. The tenant context and membership filter alone cannot prevent a missing tenant predicate in a service query.

## Required before shared SaaS can be enabled

1. Add a non-null tenant identifier to every tenant-owned table, backfill the dedicated tenant safely, and make inserts derive tenant ID only from trusted server context.
2. Add tenant-aware unique constraints and composite foreign keys so child records cannot reference another tenant's parent rows.
3. Enable and FORCE PostgreSQL row-level security for every tenant-owned table. Policies must use transaction-local `app.tenant_id`; the runtime database role must not be superuser or BYPASSRLS.
4. Bind tenant context to every transaction with transaction-local `set_config('app.tenant_id', ..., true)`. Do not use a pooled connection's persistent session variable.
5. Scope every scheduled job, queue consumer, report, cache key, object-storage key, notification, webhook and payment-merchant mapping to a tenant.
6. Add hostile cross-tenant tests for SELECT/INSERT/UPDATE/DELETE, booking/slot holds, check-in, payments/refunds, Shop, promotions, memberships, coaching, tournaments, invoices, reports, files, webhooks and background jobs.
7. Rehearse database migrations, backup/restore and deployment for customer-hosted, PlayNexa-managed single-tenant and multi-tenant SaaS independently.

## Current release decision

- Customer-hosted and PlayNexa-managed single-tenant modes are permitted by configuration, but require a provisioned tenant ID and verified deployment-specific setup before enabling tenant context.
- Shared multi-tenant SaaS remains **disabled**. The hard-coded 503 safety gate and production configuration guard must not be changed until every item above is verified in CI and a hostile cross-tenant review is complete.


## Tenant membership administration

With tenant context enabled, an active OWNER/ADMIN can list, add by email, update, suspend and revoke tenant memberships through `GET /api/v1/admin/tenant-memberships`, `POST /api/v1/admin/tenant-memberships`, `PUT /api/v1/admin/tenant-memberships/{userId}` and `DELETE /api/v1/admin/tenant-memberships/{userId}`. OWNER is bootstrap-only and cannot be changed or revoked through this API. Global `/api/v1/admin/users` management is restricted to platform SUPER_ADMIN while tenant context is active, preventing tenant administrators from changing the platform-wide user directory.


- `GET /api/v1/tenant-memberships/me` is a self-only endpoint used to derive the current tenant role for UI navigation. It may auto-enroll an active global CUSTOMER as a tenant CUSTOMER; it never auto-enrolls privileged roles. INVITED users can still load their own profile and accept their invitation, but no other protected API access is granted until membership is ACTIVE.


### Database runtime role least-privilege gate

- Production startup guard checks the effective PostgreSQL current_user and rejects rolsuper=true or rolbypassrls=true; inability to verify is fail-closed (PR #105).
- Shared SaaS still requires separate tenant-owned rows, tenant-keyed composite foreign keys/unique constraints, ENABLE+FORCE RLS, transaction-local app.tenant_id, and hostile cross-tenant tests across synchronous and asynchronous flows. The runtime-role guard is necessary but not sufficient.


## Security controls that do not relax the shared-SaaS gate

- The shared PostgreSQL authentication/upload rate-limit table (V67, pending PR #129 merge) is a platform-wide abuse-control table. It is not tenant data-plane isolation and does not satisfy any tenant RLS requirement.
- Refresh-token family lineage (V68, pending PR #130 merge) is user/session scoped and does not replace tenant membership authorization or tenant-owned database rows.
- Production database runtime-role checks reject superuser and BYPASSRLS roles, but a non-superuser role alone cannot protect rows unless every tenant-owned table has ENABLE+FORCE RLS policies and trusted transaction-local tenant context.
- Do not set PLAYNEXA_SHARED_SAAS_READY=true or change SHARED_SAAS_DATA_PLANE_CERTIFIED as part of these security improvements. The shared data plane remains disabled until every gate above is proven.
