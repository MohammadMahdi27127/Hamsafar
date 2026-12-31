# feature/calendar — Google Calendar client (Phase 6) + Smart Calendar (local)

Both parts live in one Android library with a real Gradle build
(`build.gradle.kts`) and package declarations; the module compiles and is
unit-tested.

## Smart Calendar (local-first, offline)

The local Smart Calendar is independent of the backend-mediated Google
client:

- `CalendarConversions.kt` — three-system (Persian default / Hijri
  Umalqura / Gregorian) conversion via Time4J + java.time. No
  hand-written conversion formulas. Time4J's epoch is 1972-01-01, so
  all bridges offset by 730 java epoch days (verified by tests
  against official anchors, e.g. 1403-01-01 = 2024-03-20).
- `LocalCalendarModels.kt` / `LocalCalendarRepository.kt` — canonical
  event model + recurrence expansion over Room `calendar_events`
  (migration 6→7) with read-only Planner task projection by existing
  Task id (no second task system).
- `OccasionsCatalog.kt` / `GeneratedOccasions.kt` — versioned Iranian
  occasions dataset (`ir-occasions-2026.1`), generated per range, never
  stored. Solar-fixed dates are `OFFICIAL_FIXED`; lunar official
  holidays are `OFFICIAL_LUNAR_ESTIMATED` (Umalqura; may differ ±1 day
  from the official announcement) and the UI must say so. Completeness
  is never claimed.
- `CalendarTools.kt` — provider-neutral `LocalToolExecutor`s over the
  repository only. Writes are marked confirmation-required in the trusted
  manifest. The shared `DefaultToolRuntime` enforces that gate; a
  model-controlled payload field such as `confirmed` never authorizes a write.
- `SmartCalendarScreen.kt` + `PrayerTimes.kt` + `IranianHijriCalendar.kt`
  — RTL Persian Compose UI (system selector, month/week/day/agenda,
  day panel, event editor with recurrence + reminder offset, prayer
  times). Reminders reuse the app's `Reminders` pipeline via host
  callbacks; task completion routes through `PlannerRepository`.

## Google Calendar client (backend-mediated)

- `CalendarModels.kt` — connection/calendar/record/outcome wire models.
  Token material never exists on the device: OAuth tokens are issued
  to, envelope-encrypted by, and used only by the backend.
- `CalendarRepository.kt` — calls the backend Calendar API through
  `HamsafarApiTransport`: list connections, begin connect (returns the
  authorization URL), complete connect (code+state), explicit write
  opt-in (`beginEnableWrite` reauthorization), calendar selection, sync
  trigger, disconnect/revoke, sync-record listing and explicit
  conflict/deletion resolution.
- `CalendarJson.kt` — minimal self-contained JSON codec.
- `GoogleCalendarScreen.kt` — Compose UI reachable from the Calendar
  route in the app: accurate connection states (loading vs
  disconnected, connected/expired/revoked/error), OAuth start +
  browser launch, calendar listing with backend-derived selection,
  explicit write enablement, confirmed disconnect, manual sync with
  outcome summary, and conflict/failed-record resolution. The backend
  owns the registered redirect and token exchange; Android only opens
  the authorization URL and refreshes status afterwards. No refresh
  token or client secret is stored on Android.

Live OAuth validation still requires the Google Cloud OAuth project
(client id, consent screen, exact registered redirect URI) and a test
account; that is external configuration, not missing code.
