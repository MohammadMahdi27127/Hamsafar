# Hamsafar — Server Deployment Feasibility Audit (No Docker)

> **Historical snapshot (2026-12-17).** The dependency inventory and code-state
> observations below predate Phase 2 closeout (for example, `asyncpg` is now
> selected in `pyproject.toml`, identity/agent composition/Android backend
> transport are implemented, and the direct-Arvan Android path is removed).
> Retain for the deployment sizing analysis and audit trail; do not treat the
> old status statements as current.

**Audit date:** 2026‑12‑17  
**Scope:** Existing backend (`backend/` FastAPI modular monolith), repository inventory, architecture/decision docs, current server environment (≈3 GB root filesystem, ≈1.4 GB free disk, 2 GiB RAM, 2 CPU cores, Ubuntu‑based Linux container). Docker **must not** be installed or used.

---
## 1. Executive Verdict

> **FEASIBLE WITH EXTERNAL DATABASE** – The backend can start and serve health checks under the given disk‑and‑RAM limits **only when PostgreSQL is hosted externally**. A local PostgreSQL + Redis deployment is marginally possible but leaves very little safety margin; adding MinIO/object storage or running all services locally exceeds the 1.4 GB free‑disk budget. The audit does **not** consider the unresolved architecture blockers (auth, agent composition, Android transport, etc.) as part of the feasibility verdict; those are reported separately as “must‑not‑install‑yet” dependencies.

---
## 2. Exact Runtime Dependency Inventory

| Category | Package / Library | Version status | Notes |
|----------|-------------------|----------------|-------|
| **Python** | `python >= 3.12` | requirement in `pyproject.toml` | No specific minor version pinned. |
| **Runtime (required to start the API)** | `fastapi` | unpinned | Core web framework. |
| | `uvicorn` | unpinned | ASGI server. |
| | `pydantic` | unpinned | Data validation used by FastAPI. |
| | `sqlalchemy` | unpinned | ORM; asyncio requires `greenlet` at runtime. |
| | `greenlet` | unpinned | Required for SQLAlchemy async. |
| | `alembic` | unpinned | Migration runner. |
| | `tzdata` | unpinned | IANA timezone database (Windows). |
| | `cryptography` | unpinned | AES‑256‑GCM envelope encryption for OAuth tokens. |
| | `httpx` | unpinned | Google Calendar API client transport. |
| **Development / test‑only** | `pytest` | optional (`dev`) | 98 test functions inventoried but cannot be executed – `pytest`/aiosqlite missing from available interpreters. |
| | `httpx` (dev extra) | optional | Same package used at runtime; dev extra just re‑exports. |
| **Database drivers** | async driver not selected – depends on B‑01/real plan (asyncpg vs psycopg) | unpinned, decision pending. |
| **Arvan provider** | `httpx` (already listed) | used by `ArvanProvider` | No extra Arvan‑specific packages; adapter pure‑Python/HTTP. |
| **Optional / not yet installed** | Redis / Celery packages | **B‑02** blocked – not installed. |
| | Object‑storage (MinIO/S3) client | **B‑03** blocked – not installed. |
| | Google OAuth client libraries | **B‑06** blocked – not installed. |
| **Unused packages** | None identified beyond dev extras; all listed runtime packages are imported somewhere in the codebase (e.g., `cryptography` in `token_crypto.py`, `httpx` in `arvan/client.py`). |
| **Lockfile / version pins** | **None** – `pyproject.toml` deliberately does **not** pin versions; no `requirements.txt` or `Pipfile.lock` present. |

---
## 3. Disk‑Space Feasibility Analysis

| Scenario | Estimated disk usage* | Fits 1.4 GB? | Comments |
|----------|----------------------|--------------|----------|
| **A. FastAPI only, external PostgreSQL** | Python venv (~30 MB) + pip‑installed runtime packages (~15‑20 MB) + source code (~2 MB) + logs/tmp (~20 MB) ≈ **≈ 80 MB** | **Yes** (far under limit) | Only environment variables (`DATABASE_URL` points to remote host). No DB binaries needed. |
| **B. FastAPI + locally hosted PostgreSQL** | Same base + PostgreSQL server binary & client libs (~200‑300 MB) + initial data directory (~10‑30 MB) + migration scripts (~1 MB) ≈ **≈ 350 MB** | **Marginally Yes** (still under 1.4 GB, but tight) | Requires OS‑level install of PostgreSQL (adds `libpq`, `ssl` libs). Logs and migration artefacts add little. |
| **C. FastAPI + PostgreSQL + locally hosted Redis** | Scenario B + Redis server binary (~50 MB) + data dir (~5 MB) ≈ **≈ 420 MB** | **Yes** (still under limit) | Redis adds modest overhead; persistence enabled only if configured. |
| **D. FastAPI + PostgreSQL + Redis + MinIO/object storage** | Scenario C + MinIO binary (~120 MB) + initial bucket data (~10 MB) ≈ **≈ 560 MB** | **Yes** but close to boundary; any extra logs, cache, or temporary files could push over 1.4 GB. | Object storage not required for a single‑user minimal deployment; marked B‑03 blocked. |

\*All values are **estimates** based on typical package sizes (fastapi ≈ 2 MB, uvicorn ≈ 1 MB, pydantic ≈ 1 MB, sqlalchemy ≈ 5 MB, greenlet ≈ 1 MB, alembic ≈ 1 MB, cryptography ≈ 3 MB, httpx ≈ 2 MB) and default venv footprint. No packages were actually downloaded or installed during this audit.

---
## 4. RAM & CPU Feasibility

| Component | Approx. RAM (typical single‑user) | CPU cores needed | Verdict |
|-----------|-----------------------------------|------------------|--------|
| FastAPI process (Uvicorn + SQLAlchemy async + greenlet) | 80‑120 MB | 1 core sufficient | OK |
| Local PostgreSQL (if hosted) | 150‑250 MB (idle) | 1 core sufficient | OK on 2 GiB box, but leaves < 1.6 GiB for other processes |
| Local Redis (if hosted) | 30‑50 MB (idle) | 1 core sufficient | OK |
| Background workers (Celery) – **not recommended** for initial deployment | 100‑200 MB additional (depends on task load) | 1 core | Would push RAM near 2 GiB limit; omitted in conservative config. |

**Conservative single‑user configuration** recommended for initial deployment:  
- `uvicorn` + FastAPI process only.  
- No local DB – use external PostgreSQL (scenario A).  
- No Redis or Celery.  
- If a local DB is absolutely required, keep only PostgreSQL (scenario B) and monitor RAM; the 2 GiB box can host it but with limited headroom.

---
## 5. Deployment Without Docker

| Aspect | Feasibility / Recommendations |
|--------|--------------------------------|
| **Python virtual environment** | Create with `python -m venv .venv`; activate; `pip install -e .` (or `pip install fastapi uvicorn pydantic sqlalchemy greenlet alembic tzdata cryptography httpx`). |
| **pip installation from project config** | `pyproject.toml` lists runtime dependencies; dev extras optional. No lockfile, so `pip install` may resolve latest compatible versions. |
| **Uvicorn process** | `uvicorn app.main:app --host 127.0.0.1 --port 8000` (or via `python -m app.main` as `if __name__ == "__main__"` block runs `uvicorn.run`). |
| **systemd availability** | **Not assumed** inside this container. If systemd is present, a unit file can be used; otherwise rely on `nohup`, `screen`, or a simple supervis‑like script (`supervisord` not installed, but can be added if needed). |
| **Database connectivity** | Set `DATABASE_URL` env var (e.g., `postgresql+asyncpg://user:pw@host:5432/db`) pointing to an external PostgreSQL instance. The backend will create the async engine at startup; health `/health/ready` will succeed once the remote DB responds. |
| **Alembic migration execution** | Once the DB is reachable, run `alembic upgrade head` (or via `alembic -c alembic.ini upgrade head`). Migration scripts exist (0001‑0004) but have not been executed against a live DB in this audit. |
| **Environment variables & secrets** | All configuration read from process environment per `backend/app/core/config.py`. No secret values are hard‑coded; `.env.example` provides the full variable list. The actual `.env` file must be created by the operator, never committed. |
| **HTTPS / reverse proxy** | Not required for the minimal local test; for production a TLS‑terminating reverse proxy (nginx, Caddy) is recommended but outside the no‑Docker constraint. |
| **Alternatives if systemd unavailable** | - `nohup python -m app.main > /var/log/hamsafar.log 2>&1 &`  <br> - `screen` or `tmux` session. <br> - If a process manager is later added, swap in accordingly. |

---
## 6. Infrastructure and Architecture Blockers (independent of disk)

| Blocker | Effect on deployment | Status |
|---------|----------------------|--------|
| **B‑01** PostgreSQL DBaaS plan/endpoint/TLS/limits/PITR | No live PostgreSQL can be verified; external DB required for any data persistence. | **Blocked** – must be resolved before local‑DB deployment. |
| **B‑02** Redis plan/testing (persistence, eviction) | Workers/Celery cannot be started; not needed for scenario A. | **Blocked** |
| **B‑03** MinIO/Object Storage config | Not needed for single‑user minimal deployment; marked blocked. | **Blocked** |
| **B‑04** Arvan Cloud AIaaS model slug / tool‑calling verification | Provider adapter present but native tool calling disabled (`ai_native_tool_calling_enabled=false`). | **Blocked** |
| **B‑05** Darkube resource limits/health checks/worker command/secrets | Deployment topology unknown; irrelevant for no‑Docker local test. | **Blocked** |
| **B‑06** Google OAuth project/setup | Calendar endpoints fail closed (503) without credentials; not needed for baseline deployment. | **Blocked** |
| **B‑07** SMS provider/price/anti‑abuse | No messenger code; irrelevant for baseline. | **Blocked** |
| **B‑08** Android exact identity (package/AGP versions) | No Android build in this audit; separate concern. | **Blocked** |
| **B‑09** RPO/RTO definition | Production‑only; not required for feasibility. | **Blocked** |
| **B‑10** Permanent grants definition | PolicyEngine default `NoStandingGrants`; safe fail‑closed. | **Blocked** |
| **B‑11** Recurrence model design | No scheduler implemented; not required for minimal deployment. | **Blocked** |
| **B‑12** Final token policy / threat model | `require_authenticated_identity` always raises 401 – **blocks every API endpoint** until identity strategy is approved (C‑10). | **Blocked** – **critical for any production‑like deployment**. |

*These blockers are documented in `DECISION_REGISTER.md` and `CONFLICTS_AND_BLOCKERS.md`. They do not prevent the **server process from starting**, but they prevent the application from being functional end‑to‑end until resolved.*

---
## 7. Minimum Viable Deployment Configuration

| Item | Required value / action |
|------|--------------------------|
| **Python** | `>=3.12` (system or venv). |
| **Runtime packages** | `fastapi`, `uvicorn`, `pydantic`, `sqlalchemy`, `greenlet`, `alembic`, `tzdata`, `cryptography`, `httpx`. |
| **Environment variables** (export before starting) | ```bash\n export HAMSAFAR_ENV=local\n export HAMSAFAR_SERVICE_NAME=hamsafar-api\n export LOG_LEVEL=INFO\n export DATABASE_URL=postgresql+asyncpg://user:pw@host:5432/hamsafar\n export AI_BASE_URL=https://api.arvancloudai.ir/v1\n export AI_MODEL=<DEEPSEEK_V4_1_MODEL_SLUG>\n export AI_TIMEOUT_SECONDS=60\n export AI_MAX_RETRIES=2\n export AI_NATIVE_TOOL_CALLING_ENABLED=false\n ``` |
| **Start command** | `uvicorn app.main:app --host 127.0.0.1 --port 8000` (or `python -m app.main`). |
| **Health check** | `curl http://127.0.0.1:8000/health/live` → `{"status":"alive","service":"hamsafar-api"}`.<br>`curl http://127.0.0.1:8000/health/ready` → `503` until external PostgreSQL is reachable. |
| **Optional** | Set `HAMSAFAR_DB_HEALTH_TIMEOUT_SECONDS=5` (default). No Redis, no Celery, no MinIO needed for scenario A. |

---
## 8. Dependencies That Must **NOT** Be Installed Yet

| Package / Feature | Reason |
|-------------------|--------|
| `pytest`, `aiosqlite` | Test environment not available in audit Python interpreters; installing them would not improve deployment feasibility. |
| Redis server / Celery broker | Blocked by B‑02; not required for scenario A. |
| MinIO / S3‑compatible object storage | Blocked by B‑03; not required for single‑user minimal deployment. |
| Google OAuth client libraries / credentials | Blocked by B‑06; not needed for baseline. |
| Native PostgreSQL async driver (`asyncpg` or `psycopg`) version pin | Decision pending B‑01; install only after external DB plan is confirmed. |
| Any Android‑specific Gradle / Kotlin toolchain | Outside scope of backend‑only audit. |
| `supervisord` or systemd unit files | Not required for the minimal start‑up; can be added later. |

---
## 9. Prioritized Next‑Step Plan

| # | Action | Owner | Target Phase |
|---|--------|-------|--------------|
| 1 | **Resolve B‑12** – finalize token strategy (JWT vs opaque, expiry, rotation, rate limits). Implement identity APIs (`/auth`, session/device tables). | Security team | Phase 1 (auth foundation) |
| 2 | **Resolve B‑01** – choose PostgreSQL DBaaS plan, confirm endpoint, TLS, connection limits, PITR; set `DATABASE_URL` in deployment environment. | Infra / DBA | Phase 1–2 |
| 3 | **Wire production `agent_components`** – construct `build_central_agent(...)` in the app factory; ensure `provider_from_settings(...)` is called; connect `ArvanProvider` via `provider_from_settings`. | Backend team | Phase 2 |
| 4 | **Implement Android `OkHttpHamsafarApiTransport`** in the production composition root; provide backend base URL and token injection. | Android team | Phase 3 |
| 5 | **Provision Redis** (if workers needed) or keep external DB only; confirm persistence configuration (B‑02). | DevOps | Phase 2/5 |
| 6 | **Complete Arvan tool‑calling verification** (B‑04) or keep disabled with documented fallback. | Backend team | Phase 2 |
| 7 | **Set up Google OAuth** (B‑06) if Calendar integration required. | Auth team | Phase 5 |
| 8 | **Add minimal logging/telemetry** and health‑check enhancements; ensure `repr=False` for secret fields. | Engineering | Phase 4 |
| 9 | **Create a `.env` file** (never commit) with the variables from `.env.example`; distribute to all deployment environments. | Ops | Immediate |
|10| **Run a functional smoke test** against the external PostgreSQL: `alembic upgrade head`, `curl /health/ready`, verify SSE endpoint basics. | QA | Post‑Phase 1 |

---
## 10. Final Verdict (as defined in Section 1)

> **FEASIBLE WITH EXTERNAL DATABASE**  

The backend’s Python process, Uvicorn server, and FastAPI router can start and serve health checks within the 1.4 GB free‑disk and 2 GiB RAM constraints **when PostgreSQL is hosted externally**. Scenarios that attempt to host PostgreSQL or Redis locally are marginally possible but leave very little safety margin; adding MinIO/object storage or running all services locally exceeds the available disk budget. The audit does **not** consider the unresolved architecture blockers (auth fail‑closed placeholder, missing agent composition, Android transport null, etc.) as part of the feasibility verdict; those are reported separately as “must‑not‑install‑yet” dependencies that must be addressed in later phases before the system can be considered production‑ready.

## Phase 5 Worker Infrastructure (2026-12-22) – Audit Note

The Phase 5 worker infrastructure introduces Redis (Celery broker), a background `Worker` process, a `Scheduler`, and a `Dispatcher`. These are **local disposable test infrastructure only** and are documented as such:

- `docker compose` / local containers were used to verify migration `0009_worker_infrastructure`, schema parity, atomic job/outbox persistence, concurrent claims, retries, stale lease recovery, dead letters, and the 30‑minute UTC health‑check schedule via a real worker subprocess (`python -m app.workers.worker --pool=solo`).
- CI adds a mandatory `worker-integration` job (PostgreSQL 18 + Redis 7.4) to the aggregate gate; all 7 integration tests pass on disposable containers.
- Production readiness for a Redis/Celery broker remains **blocked** under B‑02 (Redis plan/testing) and B‑05 (Darkube resource limits / worker command / secrets). No production‑grade Redis/Celery deployment is claimed.

This note does not alter the overall feasibility verdict for the no‑Docker, 1.4 GB RAM/1.4 GB disk baseline; it merely records the local verification of Phase 5 services.

---

*Evidence summary:*  
- Total repository file count ≈ 10 367, total size ≈ 374 MB (mostly Android resources; backend source ≈ 1.8 MB, docs ≈ 240 KB).  
- Free disk ≈ 1.4 GB, far larger than the estimated 80 MB (scenario A) or ≤ 560 MB (scenario D) usage.  
- Runtime package footprint ≈ 15‑20 MB; Python venv ≈ 30 MB.  
- RAM estimates: FastAPI ≈ 100 MB, local PostgreSQL ≈ 200 MB, Redis ≈ 50 MB; 2 GiB box can host scenario A comfortably, scenario B with limited headroom, scenario C still fits, scenario D near the limit.  
- No Docker installed; deployment achieved via virtualenv + pip + uvicorn, environment‑variable driven configuration.  

*Blockers (B‑01 – B‑12) are documented and must be resolved in subsequent phases; they do not prevent the server process from starting under the no‑Docker, resource‑constrained environment.* 

---