> **SUPERSEDED / RETIRED (Phase 2 closeout, 2026-12-20).** The temporary
> Android direct-Arvan path described below has been removed from the codebase.
> Android Chat now uses `BackendChatCompletionProvider` through the
> authenticated backend Central Agent; no Android direct-AI provider or
> direct-AI release guard remains. This document is retained only as historical
> decision context. Legacy `hamsafarAi*` entries in ignored `local.properties`
> files are unused by the current build, should be removed locally, and any key
> previously placed in Android builds should be rotated.

# TEMPORARY — DEVELOPMENT ONLY — NOT PRODUCTION ARCHITECTURE

**Decision ID:** TEMPORARY_DIRECT_ARVAN_DECISION
**Status:** SUPERSEDED / HISTORICAL (formerly TEMPORARY / DEVELOPMENT ONLY)
**Extends (does not replace):** `Hamsafar_Technical_Architecture_v2_FA.md` §6, §26.2, §28

## Context

The canonical architecture routes all AI traffic through the Backend-hosted
**Central Agent**: Android → FastAPI Backend → Arvan Cloud AIaaS, with the
provider API key stored only in server-side secrets (§6, §26–§28). The user
has no running Backend server at this stage, so a plain AI text chat in the
Android app currently cannot work.

To unblock development of the Chat UI, this decision authorizes a **temporary,
debug-only** direct connection:

```
Current (temporary):  Android Chat → Direct Arvan provider (debug builds only)
Future  (canonical):  Android Chat → Backend API → Central Agent → Arvan provider
```

## Decision

1. A provider-neutral interface `ChatCompletionProvider` lives in
   `android/core/network` and is the only thing the Chat feature depends on.
2. `ArvanChatCompletionProvider` is a temporary direct implementation behind
   that interface. It is constructed **only** in `:app` for the `debug` build
   variant, and only when `BuildConfig.DEBUG == true`,
   `BuildConfig.DIRECT_AI_ENABLED == true`, and the debug-only API key field is
   non-blank.
3. The API key/base URL/model are read from the uncommitted local
   `local.properties` at build time. They are **never** placed in Kotlin
   sources, XML resources, committed Gradle files, documentation, logs, error
   messages, UI, or diagnostics.
4. `release` builds hardcode `DIRECT_AI_ENABLED = false` and empty
   base URL/key/model. A Gradle guard (`verifyNoDirectAiSecretsInRelease`)
   fails `assembleRelease`/`bundleRelease`/`packageRelease` while a direct AI
   key or `hamsafarAiEnabled` is configured locally.
5. This bridge performs **text conversation only**. It executes no tools, runs
   no shell/SQL/filesystem operations, and does not touch Planner or Scanner
   business logic or repositories. The model cannot trigger device actions.
6. The existing edit/delete/copy/feedback Chat interactions are preserved; no
   fabricated assistant responses are inserted, and a failed request is shown
   as failed (with retry), never as success.

## Security Notes (explicit residual risk)

- A key embedded in a debug APK is **extractable**. Keeping it in
  `local.properties` prevents accidental commits but does **not** make it
  secret inside the debug APK. This debug APK/AAB must never be distributed.
- `android/local.properties` and the repository-root `local.properties` are
  both Git-ignored.

## Migration Path (must be preserved)

When the Backend is available, replace the `ChatCompletionProvider`
implementation bound in the composition root (`DefaultHamsafarAppContainer`)
with a Backend/Central-Agent client. The Chat feature, its state logic, and the
UI remain unchanged because they depend only on the neutral interface. No
second Central Agent, and no duplicate Planner/Scanner agent architecture, is
created by this decision.

## Out of Scope

- No change to Backend code, API contracts, database schema/migrations.
- No change to Planner or Scanner business logic.
- No Google Calendar work.
- No local tool execution / local agent.
