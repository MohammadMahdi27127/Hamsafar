# Migrations (Alembic)

Approved strategy: Alembic owns the schema. `Base.metadata.create_all`
is **test-only** and must never substitute for a migration.

- `env.py` — target metadata is `app.db.models` (all tables). URL from
  `ALEMBIC_DATABASE_URL`, else `DATABASE_URL` (Settings), else the
  `sqlalchemy.url` in `alembic.ini`.
- `versions/0001_initial_schema.py` — Phase 5 baseline covering the
  Phase 4 Agent Runtime tables (which had no migration before) plus
  Planner/Sync tables. Verified: upgrade → `alembic check` clean →
  downgrade base → upgrade, on SQLite; PostgreSQL is the production
  dialect (models use portable `Uuid`/`JSON`/`DateTime(tz)` types).
- Known follow-up for the architect's migration phase:
  `sync_changes.change_seq` is assigned per-user in application code
  (guarded by UQ(user_id, change_seq)); the canonical §47 IDENTITY
  column is not yet in the baseline.
