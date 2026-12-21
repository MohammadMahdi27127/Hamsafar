# Hamsafar — Personal AI Agent for Android

Hamsafar (هم‌سفر) is a personal AI agent for Android that, with the user's
permission, analyzes information and requests, performs planning, and uses
permitted device tools and connected services. It is built on a single
**Central Agent** running in the backend; Planner and Scanner are modular
capabilities of that agent, not independent agents.

Canonical architecture document:
[`Hamsafar_Technical_Architecture_v2_FA.md`](./Hamsafar_Technical_Architecture_v2_FA.md)

## Project structure

| Path | Contents |
|---|---|
| `backend/` | FastAPI + SQLAlchemy/Alembic backend (Python 3.12): Central Agent, AI provider gateway, Planner, Calendar, Scanner, Sync, Auth, Room-style outbox idempotency. |
| `android/` | Native Kotlin / Jetpack Compose app (Material 3), modular Gradle build (`:app`, `:core:*`, `:feature:*`). |
| `docs/architecture/` | Decision register, contract traceability, conflicts/blockers. |
| `docs/architecture/contracts/` | Canonical contracts: `OPENAPI.yaml`, `DATABASE_CONTRACT.md`, `SYNC_CONTRACT.md`, `STATE_MACHINES.md`, `ANDROID_DATA_CONTRACT.md`, `CROSS_CONTRACT_MATRIX.md`, `ERD.md`, `DATA_DICTIONARY.md`, `SSE_CONTRACT.md`, `TOOL_JSON_SCHEMA.json`. |
| `.github/workflows/ci.yml` | CI: backend unit, PostgreSQL 18 integration, OpenAPI validation, Android compile + unit tests. |

## Architecture summary

- **One Central Agent** in the backend owns orchestration, policy,
  persistence, and AI credentials. Android never talks to an AI provider
  directly.
- **Planner** — proposal-first task creation: the agent proposes, the user
  approves; Task + Reminder are created atomically in one transaction.
  Recurrence rules support DAILY/WEEKLY/MONTHLY/YEARLY with INTERVAL,
  BYDAY, BYMONTHDAY, BYMONTH, COUNT, UNTIL, exceptions, IANA timezones and
  DST wall-clock semantics; occurrence identity is stable across sync.
- **Google Calendar integration** — backend-owned OAuth: the backend holds
  the client secret and the registered redirect, performs token exchange,
  and encrypts token material. Android only opens the authorization URL.
  Calendar writes are **disabled by default** and require explicit
  enablement; the backend enforces this on every write. Recurrence maps
  to Google `RRULE` + per-exception `EXDATE`; unsupported inbound rules are
  recorded as `unsupported_recurrence`, never silently simplified.
- **Scanner** — device/app/file inspection within permitted Android APIs;
  data that cannot be accessed is never reported as clean.
- **Arvan Cloud AIaaS** is the configured AI provider (server-side only).
- **Sync** — one shared sync engine with per-device outbox; operations are
  idempotent via `Idempotency-Key`; conflicts are auto-merged only when
  unambiguous (disjoint fields), otherwise the user decides; resolutions
  are versioned mutations.
- **Auth** — backend-issued sessions with refresh rotation; Android stores
  tokens only in Keystore-backed secure storage.

## Development prerequisites

- Python 3.12+
- Node (not required)
- Android Studio + Android SDK (compile/target SDK 35, min SDK 28)
- JDK 17 for Android builds
- PostgreSQL 18 (only for integration tests; unit tests use SQLite)

## Backend setup

```bash
cd backend
python -m venv .venv && .venv\Scripts\activate   # Windows
pip install -e "backend[dev]"                    # from repo root
# or: pip install -e ".[dev]"                    # from backend/
```

Configuration is environment-driven (`.env` / environment variables); no
secrets are committed. Provider credentials stay server-side.

### Tests

```bash
cd backend
python -m pytest tests/unit -q                                   # unit (SQLite)
# PostgreSQL 18 integration (requires a running PostgreSQL):
$env:HAMSAFAR_TEST_POSTGRES_URL='postgresql://user:pass@host:5432/postgres'
python -m pytest tests/integration/test_planner_calendar_postgres.py -q
```

Integration tests fail (not skip) when `HAMSAFAR_TEST_POSTGRES_URL` is
missing while `HAMSAFAR_REQUIRE_POSTGRES=1` is set.

## Android setup

```bash
cd android
# local.properties (git-ignored):
#   sdk.dir=<path to Android SDK>
#   hamsafarBackendBaseUrl=https://<backend-origin>   # empty = no transport
#   hamsafarDevAuthEnabled=true                       # debug-only bootstrap
gradlew.bat :app:assembleDebug
```

Never place AI provider keys or provider base URLs in `local.properties`,
Gradle, Kotlin, resources, or docs — the backend owns all AI credentials.

### Tests

```bash
cd android
gradlew.bat :feature:planner:testDebugUnitTest :feature:calendar:testDebugUnitTest
gradlew.bat :core:network:testDebugUnitTest :feature:chat:testDebugUnitTest
gradlew.bat :app:testDebugUnitTest
```

## CI

`.github/workflows/ci.yml` runs four independent jobs on every push/PR:

1. **Backend unit tests** (Python 3.12, SQLite)
2. **Backend PostgreSQL 18 integration tests** (real `postgres:18` service
   container with health checks)
3. **OpenAPI validation** (YAML parse + `openapi-spec-validator`)
4. **Android compile + unit tests** (Temurin 17, preinstalled SDK,
   `gradlew` wrapper)

## Implementation status (Phase 3 closure)

Verified locally and in CI (run
[#50768695569](https://github.com/MohammadMahdi27127/Hamsafar/actions/runs/50768695569)
— all four jobs green):

- Backend: 140/140 unit tests; 7/7 PostgreSQL 18 integration tests
  (concurrency, atomicity, idempotent replay, user isolation, sync claim
  concurrency, stale-claim recovery).
- Recurrence mapping: 22/22 mapping tests pass.
- OpenAPI: structural validation passes; every implemented `/api/v1`
  Phase 3 route is documented.
- Android: planner/calendar/chat/network/app compile; JVM unit tests pass;
  debug APK assembles.

**External verification pending** (not blocked by unit tests):

- Live Google OAuth requires a Google Cloud project, OAuth consent screen,
  verified scopes, the exact registered redirect URI, and a test account.
- Physical-device validation (navigation, OAuth browser transition,
  device-specific UI) is not automated by CI.

See `docs/architecture/CONTRACT_TRACEABILITY.md` for the
requirement → contract → implementation → test evidence chain, and
`docs/architecture/DECISION_REGISTER.md` /
`docs/architecture/CONFLICTS_AND_BLOCKERS.md` for decision and blocker
status.
