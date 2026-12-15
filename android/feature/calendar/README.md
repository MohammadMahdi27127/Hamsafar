# feature/calendar — Google Calendar client (Phase 6) + Smart Calendar (local)

## Smart Calendar (local-first, offline)

The local Smart Calendar lives alongside the backend-mediated Google
client below (kept untouched as the Phase-9 sync extension point; no
Google OAuth/sync is implemented in the local path):

- `CalendarConversions.kt` — three-system (Persian default / Hijri
  Umalqura / Gregorian) conversion via Time4J + java.time. No
  hand-written conversion formulas. Time4J's epoch is 1972-01-01, so
  all bridges offset by 730 java epoch days (verified by tests
  against official anchors, e.g. 1403-01-01 = 2024-03-20).
- `LocalCalendarModels.kt` — canonical event model (epoch-ms timed /
  epoch-day all-day) + recurrence expansion (none/daily/weekly and
  yearly anniversaries per calendar system; nonexistent dates such
  as Esfand 30 in non-leap years are skipped, never clamped).
- `LocalCalendarRepository.kt` — Room personal events
  (`core:database` `calendar_events`, migration 6→7) + read-only
  Planner task projection by existing Task id (no second task system).
- `OccasionsCatalog.kt` — versioned Iranian occasions dataset
  (`ir-occasions-2026.1`), generated per range, never stored.
  Solar-fixed dates are `OFFICIAL_FIXED`; lunar official holidays are
  `OFFICIAL_LUNAR_ESTIMATED` (Umalqura; may differ ±1 day from the
  official announcement) and the UI/narrative must say so.
  Completeness is never claimed.
- `CalendarTools.kt` — provider-neutral `LocalToolExecutor`s
  (`calendar.get_today` … `calendar.delete_event`) over the
  repository only. Writes return `ConfirmationRequired` unless the
  payload carries `confirmed: true`. No ToolRuntime/chat wiring
  exists yet — none is faked.
- `SmartCalendarScreen.kt` — RTL Persian Compose UI: system
  selector, month (default)/week/day/agenda views, day panel with
  all three systems, event editor with recurrence + reminder offset,
  upcoming occasions. Reminders reuse the app's existing
  `Reminders` pipeline via host callbacks; task completion routes
  back through `PlannerRepository`.

Cloud sync (Phase 9) remains an extension point only: the Google
client below is backend-mediated and is not wired into the local
calendar.

---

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
