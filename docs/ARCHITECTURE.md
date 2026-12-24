# Architecture

Modular monolith: Java 21, Spring Boot 4.2, PostgreSQL, Flyway, `JdbcClient` with explicit SQL. React + TypeScript web. Mobile: React Native with Expo (shares TypeScript types and API client with the web; not started).

## Packages (`backend/src/main/java/com/oryavena`)
`common` errors, config · `security` tokens, encryption, TOTP, rate limit · `audit` append-only log ·
`identity` accounts, OTP, sessions, MFA · `tenancy` organizations, branches, roles · `platform` administration, public emergency info ·
`patient` records, family, sharing, documents.

## Decisions
- **Sessions:** 10-minute signed access token held in memory; rotating refresh token in an HttpOnly SameSite=Strict cookie. Reusing a rotated token revokes the session. Each request re-reads session and user, so revocation is immediate.
- **Organization access:** `AccessPolicy`, from memberships only. Administrative changes need two-step sign-in. No role grants record access.
- **Patient access:** `PatientAccess`, per request: self, guardian of a minor, or unexpired scoped delegation. Delegates never see confidential items.
- **Records:** health entries are append-only versions, enforced by database trigger; audit events likewise.
- **Encryption:** documents, policy numbers and MFA secrets use AES-256-GCM with a key from the environment. Disk and database encryption at rest is a deployment requirement still to be set up.
- **Errors:** problem responses with `code`, `nextAction` and `correlationId`.
