# Unresolved configuration and decisions (do not invent)

This file is a quick index of remaining BLOCKED/TBD items; canonical status is
in `docs/architecture/DECISION_REGISTER.md` and
`docs/architecture/CONFLICTS_AND_BLOCKERS.md`.

Resolved since the original scaffold:

- Android namespace/applicationId `app.hamsafar.android` and Gradle/AGP/Kotlin/
  Compose/Room versions (B-08) are finalized in `android/gradle/libs.versions.toml`;
  module build files exist.
- Backend Arvan adapter, agent composition, identity/session layer, and Android
  authenticated backend transport are implemented.
- Android direct-Arvan debug path has been retired; chat uses the authenticated
  backend Central Agent API.

Still blocked/TBD in production or final policy:

- PostgreSQL hosting plan/endpoint/TLS/connection limits/PITR and production
  migration execution (B-01); live PostgreSQL closeout evidence.
- Redis persistence and durable worker infrastructure (B-02); agent runs
  currently rely on FastAPI `BackgroundTasks`.
- Object storage plan/bucket lifecycle (B-03).
- Arvan production model confirmation, tool-calling/limits/streaming verification
  (B-04); the current adapter runs text/tool-call completion and backend run
  events, while Android chat polls run snapshots rather than consuming
  incremental token streaming.
- Hosting/platform resource limits (B-05), Google OAuth production credentials
  (B-06), SMS/OTP provider and threat model (B-07).
- Final authentication/token policy (B-12); current server sessions and Android
  Keystore storage are provisional.
- Android on-device capability matrix (F.12 #6), retention numbers,
  recurrence/quiet-hours defaults, Calendar import/exact-alarm policy,
  SQLCipher/crash/analytics/signing/RPO-RTO (F.12 #7–10).
