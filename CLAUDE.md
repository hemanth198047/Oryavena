# Oryavena — working instructions (read first in every session)

"Connecting Care. Empowering Life." A multi-tenant healthcare coordination platform (working name in the source guides: MediGuide).

## Read before doing anything
1. `docs/source/MediGuide_Master_Prompt.md` — full product and engineering requirements
2. `docs/source/MediGuide_Bible.md` (original: `.docx` beside it) — scope provenance, data catalogue, delivery gates
3. `project-status.json`, `docs/PROJECT_STATUS.md`, `docs/DEVELOPMENT_ROADMAP.md` — where we are and the next batch

## Owner's working agreement (24 Dec 2026). Overrides the guides where they differ
- Implement in batches of **at least 10 features** each.
- Push to `main` after each set of changes.
- Finish coding first. The formal testing phase starts only after the owner declares coding complete.
  Still compile and start the app before pushing; never describe that as testing.
- No per-phase approval stop.

## Non-negotiable
- No secrets in the repository. It is public.
- Synthetic data only. No real patient data.
- No fake success: external services sit behind adapters and are labelled unverified until live.
- AI never diagnoses, prescribes, changes doses or signs records.
- Emergency information never requires login, payment, location or AI.
- Deny by default. Every protected read/write goes through an authorization check and is audited.
- Clinical entries are versioned, never silently overwritten.
- Flyway migrations are append-only once pushed.

## Layout
- `backend/` Java 21, Spring Boot 4.2, JdbcClient, Flyway, PostgreSQL (modular monolith, one package per domain)
- `web/` React + TypeScript + Vite
- `mobile/` React Native with Expo (planned)
