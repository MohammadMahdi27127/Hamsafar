# Hamsafar Android

Modular Kotlin / Jetpack Compose app per Appendix D of
`../Hamsafar_Technical_Architecture_v2_FA.md`.

## Current state

- Build configuration is defined in `gradle/libs.versions.toml` and module
  `build.gradle.kts` files (applicationId `app.hamsafar.android`, compile/target
  SDK 35, min SDK 28, Room 2.7.2, Compose).
- `:core:security` stores auth tokens through Android Keystore-backed secure
  storage; `:core:network` provides the OkHttp transport, authenticated
  transport (access token + refresh rotation), session manager, and
  `BackendChatCompletionProvider`.
- `:core:database` owns Room schema version 7 with explicit migrations for local
  conversations, Planner, Calendar, and Scanner data.
- Features include Chat, Planner, Smart Calendar, Scanner, My Tasks, Add Task,
  Settings, and Extensions. Planner/Scanner local capabilities are tools, never
  independent agents.
- Chat uses only the provider-neutral `ChatCompletionProvider` interface. The
  production binding is `BackendChatCompletionProvider`, which calls the
  authenticated backend Central Agent API, polls the run until it settles, and
  reads the assistant reply. Android contains no AI provider endpoint or key.
- Chat streaming is currently one final delta after polling completes, not
  token-by-token SSE.
- Voice Companion wake-word detection uses the offline **sherpa-onnx KWS**
  engine (`sherpa-onnx-kws-zipformer-gigaspeech-3.3M-2024-01-01`, INT8) with
  the default English phrase `Computer`. It consumes PCM from the single
  shared `TyniAsrEngine` capture owner and requires no AccessKey, account,
  network call, or paid SDK. Speaker verification (Sherpa embedding) and
  Persian Tyni ASR remain separate stages. See
  [`../docs/architecture/VOICE_COMPANION_SHERPA_KWS.md`](../docs/architecture/VOICE_COMPANION_SHERPA_KWS.md).

## Modules

| Module | Responsibility |
|---|---|
| `:app` | Application, single Activity, navigation, DI/composition root, startup session bootstrap. |
| `:core:common` | Pure primitives: `AppResult`/`AppError`, clock. |
| `:core:model` | Shared IDs/models. |
| `:core:designsystem` | Material 3 theme, typography, shared components. |
| `:core:database` | Room entities, DAOs, schema migrations (v7). |
| `:core:datastore` | Small non-sensitive preferences only. |
| `:core:network` | Transport DTOs/client, authenticated session transport, chat provider boundary. |
| `:core:security` | Keystore-backed token storage and secure session helpers. |
| `:core:sync` | Local outbox/inbox and sync contracts. |
| `:core:notifications` | Notification channel/deep-link boundary. |
| `:core:tool-api` / `:core:tool-runtime` | Versioned local tool contracts and guarded execution path. |
| `:core:permissions` | Permission gateway; OS permission requests go through the UI. |
| `:core:testing` | Test-only fakes, never used by production code. |
| `:feature:chat` | Conversation UI and repository over `ChatCompletionProvider`. |
| `:feature:planner` | Proposal/Task/Reminder UI and local Planner tools. |
| `:feature:calendar` | Local-first Smart Calendar UI/data. |
| `:feature:scanner` | Scanner UI and local scanner tools. |
| `:feature:mytasks`, `:feature:addtask` | Task list and task creation surfaces. |
| `:feature:settings`, `:feature:extensions` | Account/device/privacy and integration surfaces. |

Dependency direction: `:app -> :feature:* -> :core:*`; core never depends on a
feature or `:app`; features never depend on each other directly.

## Build and test

```bash
cd android
gradlew.bat :core:network:testDebugUnitTest :feature:chat:testDebugUnitTest
gradlew.bat :feature:voice-companion:testDebugUnitTest :feature:voice-companion:assembleDebug
gradlew.bat :app:testDebugUnitTest :app:compileDebugKotlin :app:assembleDebug
```

Fetch pinned voice assets first (models are never committed):

```bash
scripts/voice-assets/fetch-voice-assets.sh --scope full
# Windows:
powershell -ExecutionPolicy Bypass -File scripts/voice-assets/fetch-voice-assets.ps1 -Scope full
```

No Picovoice AccessKey or wake-word secret is required in `local.properties`.

Build configuration is read from `local.properties` (ignored by Git):

- `sdk.dir`
- `hamsafarBackendBaseUrl` (backend origin; empty means no backend transport is constructed)
- `hamsafarDevAuthEnabled` (`true` enables debug-only development session bootstrap; always disabled in release)

Never place AI provider keys or provider base URLs in `local.properties`, Gradle,
Kotlin, resources, or docs. Legacy `hamsafarAi*` entries are unused by the
current build and should be removed locally; any previously exposed key should be
rotated.

## Boundaries

- Backend owns Central Agent orchestration, policy, persistence, and AI
  credentials.
- Android owns UI, local persistence, OS permissions, and local tool execution.
- Local tools execute only through `:core:tool-runtime` after manifest/schema,
  permission, policy, and confirmation checks.
- Tokens live only in `:core:security`; they are never logged or placed in
  DataStore.
- Physical-device and release-build validation are not automated by the unit
  test commands above.
