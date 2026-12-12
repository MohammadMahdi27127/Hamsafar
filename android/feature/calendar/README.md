# feature/calendar — Google Calendar client (Phase 6)

Pure-Kotlin, backend-mediated client (no package declaration while B-08
is unresolved; no Gradle build exists yet — sources are
compiler-unverified, same status as feature/planner).

- `CalendarModels.kt` — connection/calendar/record wire models. Token
  material never exists on the device: OAuth tokens are issued to,
  envelope-encrypted by, and used only by the backend.
- `CalendarRepository.kt` — calls the backend calendar API through
  `HamsafarApiTransport`: list connections, begin connect (returns the
  authorization URL), complete connect (code+state), explicit write
  opt-in (`beginEnableWrite` reauthorization), calendar selection,
  sync trigger, disconnect/revoke, sync-record listing and explicit
  conflict/deletion resolution.
- `CalendarJson.kt` — minimal self-contained JSON codec (no
  serialization dependency until B-08 versions are decided).

Remaining B-08 dependencies before this can run on device:
namespace/applicationId (package declarations), Room/KSP not needed
here, the browser/Custom-Tab flow that returns the OAuth code to the
app, and the B-06 Google OAuth project registration (client id,
exact redirect URI). None of these are invented in code — the
repository only posts code+state to the backend callback, so any
redirect scheme the architect registers can feed it.
