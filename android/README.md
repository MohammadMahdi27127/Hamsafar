# Hamsafar Android — Foundation

Modular Kotlin / Jetpack Compose app per Appendix D of
`../Hamsafar_Technical_Architecture_v2_FA.md`. This stage is **Android
Foundation only**: source-code architectural boundaries (interfaces and
pure models). No feature behavior, no device scanning, no permission
requests yet. Build configuration is finalized (B-08 approved decisions:
applicationId `app.hamsafar.android`, Gradle 8.9 / AGP 8.7.2 / Kotlin
2.1.21 / KSP 2.1.21-2.0.2 (KSP2) / Room 2.7.2 / Coroutines 1.9.0, compileSdk &
targetSdk 35, minSdk 28) — see `gradle/libs.versions.toml`. No build has
been run yet (architect performs build validation).

> **Package/namespace FINALIZED (B-08):** applicationId and every module
> namespace/package derive from `app.hamsafar.android` (module paths;
> `tool-api`/`tool-runtime` → `toolapi`/`toolruntime`). Every Kotlin file
> carries its module `package` declaration. `build.gradle.kts` exists for
> every module listed below (including `:feature:calendar`).

## Modules and responsibilities

| Module | Responsibility |
|---|---|
| `:app` | Composition root: `HamsafarApplication`, `MainActivity` (single-activity host), `HamsafarAppContainer` (DI boundary), `TopLevelNavigator` (navigation boundary). No business logic. |
| `:core:common` | Pure primitives: `AppResult`/`AppError`, `HamsafarClock`. No Android framework types. |
| `:core:model` | Shared IDs/models only (`UserId`, `DeviceId`, opaque `SyncCursor`). Feature models stay in their feature. |
| `:core:designsystem` | Theme/typography/components (Material 3). Boundary README only — theming code waits for Compose versions. |
| `:core:database` | Room boundary (local entities/DAOs/migrations). No schema in Foundation — Room schema is contract C-01. |
| `:core:datastore` | Small non-sensitive preferences only. Tokens/secrets are forbidden here (see `:core:security`). |
| `:core:network` | `HamsafarApiTransport` boundary over relative `/api/v1` paths. Transport implementation (Retrofit/OkHttp) deferred with versions; nothing connects. |
| `:core:security` | `SecureTokenStore` boundary — Keystore-backed token vault. No implementation; token strategy unresolved (B-12). |
| `:core:sync` | `SyncEngine` boundary: outbox/inbox, cursor-after-local-commit, idempotency, conflict surface. No sync behavior yet. |
| `:core:notifications` | Notification channels/deep-link boundary. Nothing is scheduled. |
| `:core:tool-api` | Local tool contract: `LocalToolManifest`, `LocalToolRequest`/`LocalToolResult` envelopes, `LocalToolExecutor`. |
| `:core:tool-runtime` | `ToolRuntime` boundary: validates manifest/schema version, checks permissions + confirmation, then delegates to an executor. Tools may not bypass it. |
| `:core:permissions` | `PermissionGateway` — the only permission path. Opaque permission IDs (catalog unresolved, F.12 #6); requests via UI only. |
| `:core:testing` | Test-only fakes (`FakeHamsafarClock`). Never referenced by production code. |
| `:feature:chat` | Chat UI over the Central Agent API. |
| `:feature:planner` | Proposal/Task/Reminder UI + local planner tools. A capability of the Central Agent, **not** an independent agent. |
| `:feature:scanner` | Scan UI + local scanner tools. A local tool of the Central Agent, **not** an independent agent. |
| `:feature:extensions` | External-service connection status / OAuth handoff surface. |
| `:feature:settings` | Account/devices/access/privacy surfaces. |

## Dependency direction (Appendix D)

```
:app ──▶ :feature:* ──▶ :core:*
:app ────────────────▶ :core:*
```

- Feature → Core only. Core never depends on a Feature or on `:app`.
- Features never depend on each other directly; cross-feature coordination
  goes through `:app` (navigation/composition root) or a shared `:core:*`
  contract.
- `:core:testing` is test-only and is never a production dependency.

## Presentation / Domain / Data (every feature)

Each `:feature:*` module has `presentation/`, `domain/`, `data/` source
roots (currently boundary READMEs):

- **presentation/** — Compose UI + UI state. Depends on its own domain only.
- **domain/** — use-cases and domain models. No Android UI, network DTOs,
  or Room entities.
- **data/** — repositories mapping `:core:network` DTOs, `:core:database`
  rows and `:core:sync`/`:core:tool-runtime` results into domain models.

## Local tools, permissions, confirmation

- Android executes local tools on-device; the Backend owns Central Agent
  orchestration and policy. A local tool is never an agent.
- `:core:tool-api` defines the versioned manifest/envelope contract
  (schema version is mandatory on every request).
- `:core:tool-runtime` is the single invocation path: it validates the
  manifest version, checks `:core:permissions`, coordinates user
  confirmation, and only then calls the executor. The model can never
  supply executable code, SQL, or shell.
- Denied/unknown permission surfaces as `PermissionRequired` — it is
  reported as *unknown*, never as success/clean (Appendix B).

## Network, database, sync boundaries

- **Network** (`:core:network`): transport only, relative `/api/v1` paths,
  DTOs stay in data layers; domain never sees HTTP types.
- **Database** (`:core:database` + `:core:datastore`): Room is the local
  source for offline-first data; DataStore only for small non-sensitive
  preferences. No schema/migration exists until contract C-01.
- **Sync** (`:core:sync`): dedicated engine boundary — outbox with stable
  operation IDs, cursor advances only after local commit, conflicts are
  surfaced to the user, never silently overwritten.
- **Secrets**: only via `:core:security` (Keystore) at runtime; nothing is
  hardcoded in source, and tokens are never logged.

## Authority split (do not cross)

- **Backend**: Central Agent orchestration, policy decisions, shared truth.
- **Android**: UI, local persistence, OS permissions, local tool execution.
- The backend must never access the device directly; the device must never
  trust a client-supplied identity — identity comes from the server-side
  session (token strategy: B-12, unresolved).

## Remaining configuration decisions (BLOCKED/TBD)

1. Namespace / applicationId (F.12 #5) — blocks package declarations and manifests.
2. Kotlin, AGP, Gradle wrapper, Compose BOM, and all library versions (Version Catalog).
3. DI framework binding style (Hilt modules vs manual composition root).
4. Room schema + migrations (contract C-01), DataStore editor policy.
5. Permission catalog / on-device capability matrix per Android version (F.12 #6).
6. Token storage format + rotation UX (B-12), SQLCipher decision, crash/analytics choices (F.12 #10).
7. Navigation route names/graph (no screens exist yet).
8. Exact tool manifests/schema versions for planner/scanner tools (contract C-06).

Nothing in this module implements Planner, Scanner, Chat, sync, or any
product behavior yet.
