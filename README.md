# Hamsafar

Android personal AI agent with a FastAPI modular-monolith backend. The
authoritative architecture document is `Hamsafar_Technical_Architecture_v2_FA.md`.

## Current state

Implemented in this repository:

- Backend identity, device registration, provisional session/refresh-token
  rotation, and authenticated API transport (B-12 policy remains provisional).
- One backend **Central Agent** with a provider-neutral gateway and the Arvan
  adapter (OpenAI-compatible chat completions; API key stays server-side).
- Backend conversation list/create/message endpoints and agent-run endpoints.
- Planner (proposals, tasks, reminders, sync) and Scanner domain features, with
  Planner/Scanner exposed to the Central Agent as tools rather than agents.
- Google Calendar OAuth/two-way sync backend plus local-first Android Calendar.
- Android modular app with Room persistence, Keystore token storage, authenticated
  backend transport, Planner, Calendar, Scanner, and Chat.

Known boundaries and gaps:

- Android Chat routes through the backend Central Agent (`BackendChatCompletionProvider`)
  by starting a run, polling its status, and reading the resulting assistant message;
  it does not yet consume incremental token streaming.
- Agent runs execute via FastAPI `BackgroundTasks`; there is no durable Redis/Celery
  worker, so process restarts can interrupt an in-flight run.
- Production hosting, managed PostgreSQL/backups, final B-12 auth policy, and
  true end-to-end physical-device validation remain deployment/closeout items.
- Canonical architecture: Android talks only to the backend; the backend is the
  single orchestration/policy authority; Android executes local tools after OS
  permission and policy/confirmation checks.

## Layout

- `backend/` — FastAPI modular monolith: `app/core`, `app/api/v1`, `app/db`
  (SQLAlchemy models + Alembic migrations `0001`–`0005`), `app/domains`,
  `app/agent`, `app/providers`, `app/workers`, `tests/`. See `backend/README.md`.
- `android/` — Kotlin/Jetpack Compose app: `:app`, `:core:*`, `:feature:*`
  (including `chat`, `planner`, `calendar`, `scanner`, `mytasks`, `addtask`,
  `settings`, `extensions`). See `android/README.md`.
- `docs/architecture/` — decision register, contract traceability, conflicts and
  blockers, and the canonical contracts under `docs/architecture/contracts/`.

## Backend quick start

```bash
cd backend
py -3.12 -m pip install -e ".[dev]"
py -3.12 -m app.main          # http://127.0.0.1:8000
py -3.12 -m pytest -q
```

Copy `backend/.env.example` to `backend/.env` for local configuration. AI chat
requires `AI_BASE_URL`, `AI_MODEL`, and `AI_API_KEY` on the backend; never place
provider keys in Android, Git, docs, or logs. PostgreSQL is configured through
`DATABASE_URL`; schema changes use Alembic migrations, not `create_all`.

## Android build and tests

```bash
cd android
gradlew.bat :core:network:testDebugUnitTest :feature:chat:testDebugUnitTest
gradlew.bat :app:testDebugUnitTest :app:compileDebugKotlin
```

Set `hamsafarBackendBaseUrl` in `android/local.properties` (for example
`http://10.0.2.2:8000` on an emulator) and `hamsafarDevAuthEnabled=true` only
for a local debug backend. Android requires an authenticated session for backend
chat and never stores an AI provider key.
