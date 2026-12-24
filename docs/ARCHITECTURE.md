# Architecture

Modular monolith: Java 21, Spring Boot 4.2, PostgreSQL, Flyway, `JdbcClient` with explicit SQL. React + TypeScript web. Mobile: React Native with Expo in `mobile/`, with its own small API client (code sharing with the web is not set up).

## Packages (`backend/src/main/java/com/oryavena`)
`common` errors, config · `security` tokens, encryption, TOTP, rate limit · `audit` append-only log ·
`identity` accounts, OTP, sessions, MFA · `tenancy` organizations, branches, roles · `platform` administration, public emergency info ·
`patient` records, family, sharing, documents · `directory` providers, verification, public search · `scheduling` hours, appointments, queue, reviews · `notification` in-app messages · `clinical` consent, visit notes, prescriptions, referrals · `payment` adapter, signed events, refunds due · `pharmacy` catalogue, stock, orders, dispensing · `diagnostics` test catalogue, samples, reports, critical alerts · `hospital` wards, beds, admissions, discharge, bills, ward chart, theatre, operations; `emergency` ambulance requests, dispatch, trips; `care` therapy and home visits; `equipment` rental and sale.

## Decisions
- **Sessions:** 10-minute signed access token held in memory; rotating refresh token in an HttpOnly SameSite=Strict cookie. Reusing a rotated token revokes the session. Each request re-reads session and user, so revocation is immediate.
- **Organization access:** `AccessPolicy`, from memberships only. Administrative changes need two-step sign-in. No role grants record access.
- **Patient access:** `PatientAccess`, per request: self, guardian of a minor, or unexpired scoped delegation. Delegates never see confidential items.
- **Records:** health entries are append-only versions, enforced by database trigger; audit events likewise.
- **Double booking:** prevented by PostgreSQL exclusion constraints (doctor and patient), not by application checks. Walk-ins are exempt.
- **Mobile sessions:** `/auth/mobile/*` returns the refresh token in the body for the device's secure storage; the web keeps the cookie.
- **Clinical access:** `Clinicians` requires a checked, unexpired registration and two-step sign-in; reading a patient's record also needs that patient's unexpired consent. Notes are append-only versions; patients see the latest signed one. Prescription lines cannot be changed.
- **Money:** amounts come from the server; an online payment is paid only by a signed provider event, deduplicated by event id. Sandbox providers refuse to start in the `prod` profile.
- **Jobs:** reminders, waiting-list holds and the message outbox are scheduled in-process and safe to repeat or run on several instances (message delivery is at least once).
- **Stock:** reserved on acceptance (earliest expiry first, row locks), deducted only at handover; a database index allows one open order per prescription.
- **Listing rule:** the `listed_practitioner` and `listed_facility` views are the only definition of what may be shown or booked; expiry and suspension apply immediately.
- **Location:** Haversine in SQL rather than PostGIS for now. Searches are POSTs so health terms and location stay out of URLs.
- **Encryption:** documents, policy numbers and MFA secrets use AES-256-GCM with a key from the environment. Disk and database encryption at rest is a deployment requirement still to be set up.
- **Errors:** problem responses with `code`, `nextAction` and `correlationId`.
