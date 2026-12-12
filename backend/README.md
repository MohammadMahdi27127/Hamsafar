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
    v1/router.py     /api/v1 mount (domain routers land with contracts C-02)
  db/                base.py (DeclarativeBase, no models yet) ·
                     session.py (async engine/session_scope/ping)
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
The PostgreSQL async driver and real endpoint are BLOCKED/TBD (F.12/B-01) —
no endpoint or credential is hard-coded anywhere.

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
  (`core/security.require_authenticated_identity` fails closed until the
  token strategy is approved, B-12/C-10).
- DB: `session_scope` commits on success / rolls back on error; engine
  creation opens no connection; nothing connects at import time.
- Migrations: Alembic baseline `0001_initial_schema` (Phase 4 agent +
  Phase 5 planner/sync tables) — see `migrations/README.md`. `create_all`
  is test-only, never a production substitute.
