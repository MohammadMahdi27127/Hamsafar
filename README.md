# Hamsafar

Android Personal AI Agent (see `Hamsafar_Technical_Architecture_v2_FA.md`, the
single authoritative architecture document). This repository currently contains
only the **initial project scaffold** — no product features are implemented.

## Structure

- `backend/` — Python + FastAPI **Modular Monolith** (Architecture §26.1).
  Package root `backend/app/` (`main.py` app factory, `core/`, `api/v1/`,
  `db/`, `domains/`, `agent/`, `providers/`, `workers/`). Domain/Agent/
  Provider packages are boundaries with docstrings only — no business logic,
  no external connections, no migrations.
- `android/` — Kotlin + Jetpack Compose modular app (Appendix D):
  `:app`, `:core:*`, `:feature:*`. Each module is currently a README boundary;
  Gradle build files are intentionally absent because namespace/applicationId
  and Kotlin/AGP/Gradle/Compose versions are **BLOCKED/TBD** (F.12 #5) and
  must not be invented.
- `docs/architecture/` — Phase Zero audit artifacts (decision register,
  contract traceability C-01..C-12, conflicts/blockers, implementation plan).

## How the parts will relate (target, not implemented)

Android (Chat/Planner/Scanner UI + Room + local tool executors) talks to the
FastAPI backend by HTTPS + SSE. A single **Central Agent** in the backend
coordinates; Planner/Scanner/Memory are domain capabilities/tools, never
independent agents. The backend never accesses the device directly; local
tools execute only on Android after OS-permission/policy/confirmation checks.

## Next step (not done here)

Wait for architect review of this scaffold, then finalize blocked decisions
(F.12: Arvan slug, hosting/DB/Redis/storage plans, Android namespace/versions,
token policy, ...) before creating build files, contracts (Phase 1) or any
feature code.
