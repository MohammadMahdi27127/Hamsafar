# Hamsafar Backend

Python + FastAPI **Modular Monolith** (Architecture §26.1). This stage is
**Backend Foundation only**: application core, async DB boundary, security
boundaries and tests. No Central Agent orchestration, Planner/Scanner/
Memory product logic, Google Calendar integration, or real service
connections exist yet. See `../Hamsafar_Technical_Architecture_v2_FA.md`.

## Layout

```
app/
  main.py            create_app() + lifespan (config validate, DB runtime
                     create-if-configured, dispose on shutdown)
  core/              config.py (env Settings) · logging.py (JSON + request-id
                     + redaction) · errors.py (AppError + envelope) ·
                     middleware.py (X-Request-ID correlation) ·
                     security.py (fail-closed identity boundary)
  api/
    deps.py          get_settings, get_db_session (transactional)
    v1/router.py     /api/v1 mount (auth/devices + existing domain routers)
  db/                base.py (DeclarativeBase) · models/ (SQLAlchemy ORM
                     aligned to Alembic 0005) · session.py (async engine/
                     session_scope/ping)
  domains/           identity · conversation · planner (Phase 5: proposals,
                     tasks, reminders, sync) · calendar (Phase 6: Google
                     OAuth + two-way sync) · memory ·
                     scanner · storage · analytics
  agent/             single Central Agent component boundaries (no logic)
  providers/         provider-neutral boundary + arvan/ stubs (not connected)
  workers/           Celery boundary (broker not configured; B-02 blocked)
tests/               conftest (fake DB runtime) · unit/ · integration/ · contract/
```

## Configuration

Copy `.env.example` to `.env` locally (never commit it). Variables:
`HAMSAFAR_ENV`, `HAMSAFAR_SERVICE_NAME`, `LOG_LEVEL`, `DATABASE_URL`,
`DATABASE_ECHO`, `HAMSAFAR_DB_HEALTH_TIMEOUT_SECONDS`.
`DATABASE_URL` is optional locally (readiness → 503 `database_not_configured`)
and **required when `HAMSAFAR_ENV=production`** (startup fails fast otherwise).
The PostgreSQL async driver (`postgresql+asyncpg://`) is validated against
PostgreSQL 18 in the test environment; the production endpoint is deployment
configuration (F.12/B-01) and no endpoint or credential is hard-coded anywhere.

Identity (PROVISIONAL pending B-12): `HAMSAFAR_AUTH_SIGNING_KEY` (base64 of
exactly 32 bytes; required in production, ephemeral per-process key otherwise),
`HAMSAFAR_ACCESS_TOKEN_TTL_SECONDS` (900), `HAMSAFAR_SESSION_TTL_SECONDS`
(2592000) and `HAMSAFAR_DEV_AUTH_ENABLED` (default false; forbidden in
production). Auth surface under `/api/v1`:
`POST /auth/dev/session` (dev-only bootstrap, 404 when disabled),
`POST /auth/token/refresh`, `POST /auth/logout`, `POST /auth/logout-all`,
`GET /auth/sessions`, `DELETE /auth/sessions/{session_id}`,
`POST /devices/register`. Access tokens are signed short-lived tokens
validated against the server session on each request; refresh tokens are
opaque, rotated, stored only as SHA-256 hashes, with reuse detection revoking
the token family. This is a provisional strategy, not the final B-12 policy.

## Run (local, no database needed for liveness)

```bash
cd backend
python -m pip install -e ".[dev]"        # exact versions are not pinned yet (see pyproject)
python -m app.main                       # http://127.0.0.1:8000
curl localhost:8000/health/live          # {"status":"alive",...}
curl localhost:8000/health/ready         # 503 until DATABASE_URL is configured & reachable
python -m pytest -q                      # foundation unit tests (fake DB, no services)
```

## Boundaries & rules

- Errors: one envelope `error.{code,message,details,retryable,request_id}`;
  validation errors expose field/type only, never submitted values.
- Identity: a client-supplied `user_id` is never trusted
  (`core/security.require_authenticated_identity` resolves a Bearer token
  through the identity service and fails closed; provisional policy pending
  B-12/C-10).
- DB: `session_scope` commits on success / rolls back on error; engine
  creation opens no connection; nothing connects at import time.
- Migrations: Alembic baseline `0001_initial_schema` (Phase 4 agent +
  Phase 5 planner/sync tables) — see `migrations/README.md`. `create_all`
  is test-only, never a production substitute.
