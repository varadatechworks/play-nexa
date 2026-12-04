# PlayNexa UI/UX Status Feedback Audit

**Audit date:** 2026-12-04  
**Scope:** Source-level review of 42 web route files and 21 Expo mobile screen files on `main`.  
**Important:** This is a code/UI-state audit, not a completed browser screenshot review, physical-device accessibility session, or customer UAT sign-off.

## Status-state standard

API-backed screens should distinguish:

1. **Loading / pending** — visible progress and disabled duplicate-submit actions.
2. **Success** — confirmation only after the write is persisted or the payment is verified.
3. **Error** — actionable, accessible feedback; do not silently turn request failures into empty lists.
4. **Empty** — shown only after a successful load, with context-specific next steps.
5. **Partial failure** — explain which section failed while preserving data from successful requests.
6. **Retry** — available where a transient load failure can be retried.

For web, use appropriate `role="status"` / `role="alert"` live regions. For React Native, use supported `accessibilityRole="alert"` for errors and `accessibilityLiveRegion` for polite/assertive announcements; do not use the unsupported RN `accessibilityRole="status"`.

## Web route inventory

| Route | Page/state review |
|---|---|
| `/` | Static marketing landing page; no page-level API loading state required. |
| `/about` | Static, tenant-branded content. |
| `/services` | Static service catalogue; contact CTA. |
| `/contact` | Pending state, disabled submit, success/error announcements; PR #36. |
| `/sports` | Live sports/facility catalogue; loading, retryable error and contextual empty state; refresh added in PR #38. |
| `/events` | Live events; loading, retryable error, empty/upcoming/past states; PR #38. |
| `/gallery` | Published media; loading, retryable error and empty state; PR #38. |
| `/login` | Pending submit, session-expired alert, credential/MFA error handling. |
| `/register` | Field validation, OTP-sent status, pending submit and error alert. |
| `/forgot-password` | Pending/disabled submit and accessible success/error announcements; PR #34. |
| `/dashboard` | Section-level loading/error/retry, booking/payment action feedback and contextual records; visual review still required for every dashboard section. |
| `/profile` | Profile and document upload/save success and error feedback. |
| `/account-services` | Tenant branding, history loading/error/empty, save success and retry; PR #36. |
| `/billing-profile` | Billing detail load/save feedback and accessible error/success states. |
| `/billing-documents/[id]` | Receipt/invoice loading, download and invoice-request error handling. |
| `/subscriptions` | Subscription loading/error/empty and action feedback. |
| `/memberships` | Public membership-plan catalogue; loading, retryable error and empty state via `LiveMemberships`; PR #38. |
| `/shop` | Resilient settings/catalogue/cart loading, partial failures, checkout and payment-due feedback. |
| `/shop-counter` | Independent orders/products/sales/returns loading, partial-load preservation, retryable error announcement and contextual empty states; PR #79. |
| `/tenant-invitation` | Accepting state, active-membership confirmation and expired/missing invitation alerts. |
| `/operations` | Booking queue plus incident/equipment/handover partial-load errors, retry, empty states and save confirmations; PR #40. |
| `/operations/front-desk` | Walk-in pending/success/error and equipment loading/empty/retry states; PR #36. |
| `/app` | Public arena app-download/release lookup; loading/status/error and retry after failed release lookup; PR #43. |
| `/admin` | Admin console loading/access guard and section-level data errors. |
| `/admin/app-management` | Retryable error when release policy cannot load; no longer silently blank; PR #36. |
| `/admin/arena-branding` | Loading, save success and error states. |
| `/admin/billing` | Billing/tax/payment load, save and invoice-issue feedback. |
| `/admin/bookings` | Filter/load errors, action busy state, cancellation/refund transparency and accessible success/error live regions; PR #83. |
| `/admin/commerce` | Catalogue/order lifecycle loading, validation and action feedback. |
| `/admin/errors` | Error-log loading, filter and retry states. |
| `/admin/features` | Explicit loading/retry/empty states and separate success/error announcements; PR #34. |
| `/admin/notification-providers` | Provider loading, validation, save and test feedback. |
| `/admin/operator-assignments` | Retryable loading, partial assignment failures, selected-operator loading and accessible save/error states; PR #42. |
| `/admin/player-growth` | Separate assessment/goal pending labels and success/error semantics; PR #40. |
| `/admin/pricing` | Pricing/tax loading, validation, slot-query errors and save feedback. |
| `/admin/promotions` | Loading, create/update success and error states. |
| `/admin/release-readiness` | Independent support/payment data loading and partial-failure reporting. |
| `/admin/subscriptions` | Independent membership/training/offer/agreement/charge loading, partial-load preservation, retryable errors and false-empty suppression; PR #90. |
| `/admin/tenant-memberships` | Membership loading, permission and mutation feedback. |
| `/admin/uat-otp` | Intentionally returns not-found; fixed-OTP administration is not exposed on the live production site. |
| `/admin/users` | Loading, error and save/role-update announcements; PR #42. |
| `/admin/verification` | Loading-before-empty, review success and accessible error feedback; PR #34. |

Public static routes do not need artificial spinners. Data-backed routes must never display an empty state merely because a request failed.

## Mobile screen inventory

| Screen | Page/state review |
|---|---|
| `_layout` | App navigation/auth shell. |
| `admin` | Admin route entry/guard. |
| `index` | Sports loading, empty catalogue vs request failure, localized retry; PR #33. |
| `login` | Pending sign-in, MFA-required and invalid-credential messages; assertive error announcement; PR #31/#41. |
| `register` | Registration validation and email OTP pending/recipient/error feedback. |
| `forgot-password` | Mobile/OTP/password validation, pending indicator, localized success/error and sign-in action; PR #35. |
| `explore` | Explore/discovery screen; verify final visual interaction in device UAT. |
| `bookings` | Loading/error/empty, payment verification and success feedback; accessible announcements; PR #41. |
| `profile` | Profile/document/password actions; accessible errors; PR #41. |
| `billing` | Billing/invoice loading, save and invoice request feedback. |
| `subscriptions` | Subscription loading, errors and authorization/payment guidance; accessible errors; PR #37. |
| `memberships` | Loading/error/empty/action feedback with screen-reader announcements; PR #37. |
| `training` | Loading/error/empty/enrolment/payment/cancel feedback; accessible announcements; PR #37. |
| `tournaments` | Loading/error/empty/team/payment feedback; accessible announcements; PR #37. |
| `notifications` | Loading/error/empty/read/preference feedback; accessible errors; PR #37. |
| `shop` | Catalogue/cart/checkout loading, empty/error and persisted-order feedback; accessible errors; PR #37. |
| `shop-counter` | Independent loading for orders/products/sales/returns, partial-load preservation, retryable error announcement and contextual empty states; PR #79. |
| `operations` | Booking queue, check-in/out/no-show, warning and success/error announcements; PR #41. |
| `checkin` | Success/warning/error live-region urgency reflects the actual check-in result; PR #41. |
| `growth` | Progress loading, empty and error feedback; accessible errors; PR #41. |
| `payment-return` | Does not mark payment successful based on the browser return route; payment must be verified by the backend. |

## Regression and CI evidence

Latest successful page-quality run (PR #90; all three suites completed independently):

| Suite | Tests | Passed | Failed |
|---|---:|---:|---:|
| Web Node contract tests | 113 | 113 | 0 |
| Mobile contract tests | 37 | 37 | 0 |
| Platform contract tests | 47 | 47 | 0 |

Latest integrated backend verification branch (PR #92, based on main after payment, subscription, billing, tenancy, Shop Counter and tournament-registration changes):

| Suite | Tests | Passed | Failed |
|---|---:|---:|---:|
| Backend unit + PostgreSQL integration tests | 499 | 499 | 0 |

The PR #92 JaCoCo report measured 433 backend classes:

| Backend metric | Covered | Total | Coverage |
|---|---:|---:|---:|
| Instructions | 33,769 | 50,768 | 66.52% |
| Branches | 2,316 | 4,297 | 53.90% |
| Lines | 3,767 | 5,284 | 71.29% |

The [PR #92 backend verification run](https://github.com/varadatechworks/play-nexa/actions/runs/47319435421) retains the JaCoCo HTML/XML artifact and ranked missed-instruction class list. These are backend-only coverage figures. Web/mobile contract test counts are not application-source coverage percentages; those packages still do not publish trustworthy line/branch coverage reports.

### Next backend test targets from the latest JaCoCo class report

| Class | Missed instructions | Missed branches |
|---|---:|---:|
| CommerceService | 511 | 47 |
| TournamentService | 473 | 65 |
| BookingService | 456 | 89 |
| ShopCounterService | 442 | 37 |
| Release1OperationsService | 434 | 14 |
| TrainingService | 399 | 56 |
| RazorpayGateway | 395 | 59 |
| PaymentService | 386 | 88 |
| OperatorAssignmentService | 347 | 33 |
| RecurringSubscriptionService | 318 | 45 |
| AdvancedLifecycleService | 314 | 0 |
| HostedPaymentCheckoutController | 304 | 36 |
| VenueBillingService | 303 | 54 |
| RegistrationEmailOtpService | 302 | 32 |
| PlayerGrowthController | 300 | 14 |

Recent PRs #81–#92 added valid interstate/intrastate invoice issuance, recurring start token hashing and duplicate-payment guards, team-registration validation, fixture lifecycle tests and a controlled bye-fixture result conflict. Continue with behavior-level coverage in CommerceService, TournamentService, BookingService, ShopCounterService, Release1OperationsService, TrainingService, RazorpayGateway and PaymentService. Prefer authorization, state-transition, idempotency and persistence-boundary tests over line-only assertions.

## Remaining release gates

- Perform rendered browser review at desktop/tablet/mobile breakpoints for every route, including focus order, dialog focus management, contrast, truncation and responsive tables.
- Run physical Android screen-reader and keyboard/input-method checks for auth, booking/payment, check-in, shop-counter and notifications.
- Run role-by-role UAT for customer, operator, coach, arena admin and super admin.
- Add trustworthy web/mobile source coverage instrumentation before setting coverage thresholds.
- Raise backend line/branch coverage by targeting untested business/security logic; baseline is materially below 98%.
- Complete tenant-owned data-plane isolation, hostile cross-tenant tests, queue/cache/storage/payment/webhook scoping, provisioning and backup/restore rehearsals before shared SaaS certification.

**Release posture:** page-level source feedback has been improved and CI contracts pass, but this audit does not certify visual polish, production UAT, 98% coverage or shared SaaS readiness.
