# Hamsafar Backend

Python 3.12+ / FastAPI **Modular Monolith** (Architecture §26.1). See
`../Hamsafar_Technical_Architecture_v2_FA.md` for the canonical design.

## Implemented surface

- **Identity/session (provisional, B-12):** dev bootstrap, token refresh with
  rotation/reuse detection, logout/logout-all, session listing/revocation, and
  device registration under `/api/v1/auth` and `/api/v1/devices`.
- **Central Agent:** one orchestrator composed in the application lifespan when
  both database runtime and AI configuration are present. It uses a
  provider-neutral gateway, the Arvan adapter, the Planner/Scanner tool
  registry, and a policy/confirmation engine. Feature and domain modules never
  import Arvan-specific types.
- **Chat/conversation API:** authenticated `POST/GET /api/v1/agent/runs...`,
  durable run events, and `GET/POST /api/v1/conversations` plus
  `GET /api/v1/conversations/{id}/messages`.
- **Domain features:** Planner (proposals, tasks, reminders, sync), Scanner,
  Google Calendar OAuth/two-way sync, and supporting sync/device endpoints.
- **Background execution limitation:** agent runs use FastAPI `BackgroundTasks`.
  There is no Redis/Celery worker yet, so a process restart can leave an active
  run non-terminal; run state is durable in PostgreSQL and recoverable through
  the orchestrator boundary.

## Layout

```
app/
  main.py            create_app() + lifespan: validates config, creates DB runtime,
                     identity service, and Central Agent when configured
  core/              Settings/env config, structured logging/redaction, error envelope,
                     request correlation, provisional auth dependencies
  api/v1/endpoints/  auth, devices, agent, conversations, planner, scanner, sync, calendar
  db/                SQLAlchemy models (owner-scoped), async session, repositories
  domains/           identity, conversation, planner, calendar, scanner, memory/storage
                     boundaries, analytics, sync
  agent/             composition.py, orchestrator, context builder, repository tools,
                     policy engine, confirmation manager, run state
  providers/         provider-neutral interface + gateway, Arvan adapter, mock provider
  workers/           reserved background-worker boundary (no durable worker yet)
migrations/          Alembic revisions 0001–0005 (PostgreSQL-authoritative schema)
tests/               unit, integration, contract tests (SQLite is test-only)
```

## Configuration

Copy `.env.example` to `.env` locally (never commit it). Main variables:

- Core: `HAMSAFAR_ENV`, `HAMSAFAR_SERVICE_NAME`, `LOG_LEVEL`, `DATABASE_URL`,
  `DATABASE_ECHO`, `HAMSAFAR_DB_HEALTH_TIMEOUT_SECONDS`.
- AI (server-side only): `AI_BASE_URL` (HTTPS, e.g. Arvan `/v1`),
  `AI_MODEL`, `AI_API_KEY`, `AI_TIMEOUT_SECONDS` (minimum 60),
  `AI_MAX_RETRIES`. Partial AI configuration fails startup validation.
- Auth (provisional B-12): `HAMSAFAR_AUTH_SIGNING_KEY` (base64 of 32 bytes;
  required in production), `HAMSAFAR_ACCESS_TOKEN_TTL_SECONDS`,
  `HAMSAFAR_SESSION_TTL_SECONDS`, `HAMSAFAR_DEV_AUTH_ENABLED` (development only,
  forbidden in production).

`DATABASE_URL` is optional for liveness checks and required in production.
Readiness returns `503` until the database answers `SELECT 1`. Never put secrets
in source, tracked configuration, logs, error messages, or API responses.

## Run and test

```bash
cd backend
py -3.12 -m pip install -e ".[dev]"
py -3.12 -m app.main                 # http://127.0.0.1:8000
curl http://127.0.0.1:8000/health/live
curl http://127.0.0.1:8000/health/ready
py -3.12 -m pytest -q
```

For schema changes, use Alembic revisions under `migrations/versions/`
(see `migrations/README.md`). `Base.metadata.create_all` is test-only.

## Boundaries and rules

- Errors use one envelope: `error.{code,message,details,retryable,request_id}`;
  validation errors expose field/type only, never submitted values.
- A client-supplied `user_id` is never trusted. Identity and device context come
  from the authenticated session dependency.
- Ownership is enforced by `user_id` on repository queries and composite
  ownership constraints in the schema.
- Agent endpoints answer `503` when the Central Agent is not configured, after
  identity resolution.
- Live Arvan/PostgreSQL/device verification is tracked separately from mocked
  tests; see the Phase 2 closeout report and architecture audit documents.
