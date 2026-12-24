# Oryavena

**Connecting Care. Empowering Life.**

A multi-tenant healthcare coordination platform. Under construction: **not for real patient data or clinical use.**

## Run locally
Needs Java 21, Maven, Node 22, and PostgreSQL 16 (or Docker).

```bash
cp .env.example .env            # fill in; secrets: openssl rand -base64 32
docker compose up -d db         # or use your own PostgreSQL
(cd backend && mvn -DskipTests package)
set -a; . ./.env; set +a
java -jar backend/target/oryavena-api-0.1.0-SNAPSHOT.jar
(cd web && npm install && npm run dev)   # http://localhost:5173
(cd mobile && npm install && npm start)  # optional; copy mobile/.env.example to mobile/.env first
```

On Windows, set the same variables in PowerShell before starting the jar.

For local payments and messages set `ORYAVENA_PAYMENT_PROVIDER=sandbox`, a random `ORYAVENA_PAYMENT_WEBHOOK_SECRET`
and `ORYAVENA_MESSAGE_SENDER=log`.

With `ORYAVENA_OTP_SENDER=log`, verification codes are printed in the API log (development only).
The first platform administrator is created from the two `ORYAVENA_BOOTSTRAP_ADMIN_*` variables.
Turn on two-step sign-in for that account before using platform administration.

Project state: `docs/PROJECT_STATUS.md`. Requirements: `docs/source/`.
