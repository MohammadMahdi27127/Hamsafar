"""Live PostgreSQL 18 parity against the canonical Data Dictionary contract."""
from __future__ import annotations

import os
import re
from pathlib import Path

import pytest
from alembic import command
from alembic.config import Config
from sqlalchemy import create_engine, text
from sqlalchemy.engine import make_url

ROOT = Path(__file__).resolve().parents[2]
DICTIONARY = ROOT.parent / "docs" / "architecture" / "contracts" / "DATA_DICTIONARY.md"
# Documented additive extensions beyond the canonical 36-table section 47
# contract. These never replace the core tables and are validated separately
# (Phase 5 worker infrastructure + Phase 6 Gmail integration).
PHASE5_EXTENSION_TABLES = {
    "memory_profiles",
    "periodic_schedules",
    "background_jobs",
    "job_attempts",
    "job_dead_letters",
}
PHASE6_EXTENSION_TABLES = {
    "gmail_connections",
    "gmail_sync_state",
}
PHASE7_EXTENSION_TABLES = {
    "sms_monitoring_rules",
    "sms_monitoring_history",
    "sms_extraction_feedback",
    # Search & Research extension tables (migration 0012_research_engine)
    "research_jobs",
    "research_sources",
    "research_evidence",
    # OTP challenges table (migration 0013_otp_challenges)
    "otp_challenges",
}
ALLOWED_EXTENSION_TABLES = (
    PHASE5_EXTENSION_TABLES | PHASE6_EXTENSION_TABLES | PHASE7_EXTENSION_TABLES
)
TYPE_MAP = {
    "UUID": "uuid",
    "TEXT": "text",
    "TEXT[]": "text[]",
    "TIMESTAMPTZ": "timestamp with time zone",
    "BIGINT": "bigint",
    "SMALLINT": "smallint",
    "INTEGER": "integer",
    "BOOLEAN": "boolean",
    "BYTEA": "bytea",
    "JSONB": "jsonb",
}
TYPE_RE = r"UUID|VARCHAR\(\d+\)|TEXT\[\]|TEXT|TIMESTAMPTZ|BIGINT|SMALLINT|INTEGER|BOOLEAN|NUMERIC\(\d+,\d+\)|CHAR\(\d+\)|BYTEA|JSONB"


def _format_type(token: str) -> str:
    if token in TYPE_MAP:
        return TYPE_MAP[token]
    if token.startswith("VARCHAR("):
        return "character varying" + token[len("VARCHAR"):]
    if token.startswith("CHAR("):
        return "character" + token[len("CHAR"):]
    if token.startswith("NUMERIC("):
        return "numeric" + token[len("NUMERIC"):]
    raise AssertionError(f"unmapped dictionary type {token}")


def _parse_dictionary() -> dict[str, dict]:
    tables: dict[str, dict] = {}
    current: str | None = None
    for raw in DICTIONARY.read_text(encoding="utf-8").splitlines():
        if raw.startswith("### "):
            current = raw[4:].split()[0].strip()
            tables[current] = {"columns": {}, "pk": []}
            continue
        if current is None or not raw.startswith("`"):
            continue
        for segment in raw.split("·"):
            match = re.match(r"`([^`]+)`", segment.strip())
            if not match:
                continue
            definition = match.group(1).strip()
            typed = re.match(rf"^([a-z0-9_]+(?:,\s*[a-z0-9_]+)*)\s+({TYPE_RE})(?:\s+(.*))?$", definition)
            parsed: list[tuple[str, str, str]] = []
            if typed:
                names = [n.strip() for n in typed.group(1).split(",")]
                type_token = typed.group(2)
                rest = typed.group(3) or ""
                for name in names:
                    parsed.append((name, type_token, rest))
            else:
                markers = re.match(r"^([a-z0-9_]+(?:,\s*[a-z0-9_]+)*)\s+(NN|Y)(?!\s*,)(.*)$", definition)
                if markers:
                    names = [n.strip() for n in markers.group(1).split(",")]
                    rest = (markers.group(2) + markers.group(3)).strip()
                    for name in names:
                        parsed.append((name, "TIMESTAMPTZ", rest))
                else:
                    saw_fields = True
                    mixed = []
                    for part in definition.split(","):
                        field = re.match(r"^\s*([a-z0-9_]+)\s+(NN|Y)\b(.*)$", part)
                        if not field:
                            saw_fields = False
                            break
                        mixed.append((field.group(1), "TIMESTAMPTZ", (field.group(2) + field.group(3)).strip()))
                    if not saw_fields:
                        continue
                    parsed = mixed
            for name, type_token, rest in parsed:
                if name in tables[current]["columns"]:
                    continue
                nullable = bool(re.search(r"\bY\b", rest)) and not re.search(r"\bNN\b", rest)
                tables[current]["columns"][name] = {
                    "type": _format_type(type_token),
                    "nullable": nullable,
                    "pk": bool(re.search(r"\bPK\b", rest)),
                }
                if re.search(r"\bPK\b", rest):
                    tables[current]["pk"].append(name)
    return tables


def _fixture_url() -> str:
    raw = os.environ.get("HAMSAFAR_TEST_POSTGRES_URL")
    if not raw:
        if os.environ.get("HAMSAFAR_REQUIRE_POSTGRES"):
            pytest.fail("HAMSAFAR_TEST_POSTGRES_URL is required in this job")
        pytest.skip("set HAMSAFAR_TEST_POSTGRES_URL to a throwaway PostgreSQL 18 server")
    return raw


@pytest.fixture(scope="module")
def live_db():
    base = make_url(_fixture_url())
    sync_base = base.set(drivername="postgresql+psycopg2")
    db_name = "hamsafar_parity_" + os.urandom(5).hex()
    admin = create_engine(sync_base, isolation_level="AUTOCOMMIT")
    with admin.connect() as conn:
        conn.execute(text(f'CREATE DATABASE "{db_name}"'))
    sync_url = sync_base.set(database=db_name)
    async_url = sync_base.set(drivername="postgresql+asyncpg", database=db_name)
    previous = os.environ.get("ALEMBIC_DATABASE_URL")
    os.environ["ALEMBIC_DATABASE_URL"] = async_url.render_as_string(hide_password=False)
    cfg = Config("alembic.ini")
    cfg.set_main_option("script_location", "migrations")
    try:
        command.upgrade(cfg, "head")
        yield sync_url
    finally:
        if previous is None:
            os.environ.pop("ALEMBIC_DATABASE_URL", None)
        else:
            os.environ["ALEMBIC_DATABASE_URL"] = previous
        with admin.connect() as conn:
            conn.execute(text(f'DROP DATABASE IF EXISTS "{db_name}" WITH (FORCE)'))
        admin.dispose()


def test_canonical_36_tables_columns_types_nullability_pk(live_db):
    canonical = _parse_dictionary()
    assert len(canonical) == 36
    engine = create_engine(live_db)
    try:
        with engine.connect() as conn:
            version = conn.execute(text("SHOW server_version")).scalar_one()
            assert str(version).split(".")[0] == "18"
            actual_tables = set(conn.execute(text(
                "SELECT tablename FROM pg_tables WHERE schemaname = 'public' "
                "AND tablename <> 'alembic_version'"
            )).scalars())
            assert actual_tables == set(canonical) | ALLOWED_EXTENSION_TABLES

            actual_columns: dict[str, dict[str, dict]] = {}
            rows = conn.execute(text(
                "SELECT c.table_name, c.column_name, format_type(a.atttypid, a.atttypmod), "
                "c.is_nullable FROM information_schema.columns c "
                "JOIN pg_attribute a ON a.attrelid = ("
                "  quote_ident(c.table_schema) || '.' || quote_ident(c.table_name)"
                ")::regclass AND a.attname = c.column_name "
                "WHERE c.table_schema = 'public'"
            )).all()
            for table, column, sql_type, nullable in rows:
                actual_columns.setdefault(table, {})[column] = {
                    "type": sql_type,
                    "nullable": nullable == "YES",
                }

            for table, spec in canonical.items():
                assert table in actual_columns, f"missing table {table}"
                expected_cols = set(spec["columns"])
                actual_cols = set(actual_columns[table])
                allowed_extra = (
                    {"version"} if table == "task_recurrence_rules" else set()
                )
                assert expected_cols <= actual_cols, (
                    f"{table}: missing={expected_cols - actual_cols}"
                )
                assert actual_cols - expected_cols == allowed_extra, (
                    f"{table}: unexpected extra columns "
                    f"{(actual_cols - expected_cols) - allowed_extra}"
                )
                for column, col_spec in spec["columns"].items():
                    actual = actual_columns[table][column]
                    assert actual["type"] == col_spec["type"], (
                        f"{table}.{column}: expected {col_spec['type']}, got {actual['type']}"
                    )
                    assert actual["nullable"] == col_spec["nullable"], (
                        f"{table}.{column}: expected nullable={col_spec['nullable']}, "
                        f"got {actual['nullable']}"
                    )

            for table, spec in canonical.items():
                pk_cols = list(conn.execute(text(
                    "SELECT a.attname FROM pg_index i "
                    "JOIN pg_attribute a ON a.attrelid = i.indrelid AND a.attnum = ANY(i.indkey) "
                    "WHERE i.indrelid = (:table)::regclass AND i.indisprimary "
                    "ORDER BY array_position(i.indkey, a.attnum)"
                ), {"table": table}).scalars())
                assert pk_cols == spec["pk"], f"{table}: expected PK {spec['pk']}, got {pk_cols}"
    finally:
        engine.dispose()


def test_contract_unique_indexes_fks_and_defaults(live_db):
    engine = create_engine(live_db)
    try:
        with engine.connect() as conn:
            unique_pairs = {
                ("devices", "user_id", "installation_id"),
                ("user_preferences", "user_id", "preference_key"),
                ("conversation_messages", "conversation_id", "sequence_no"),
                ("agent_run_events", "run_id", "sequence_no"),
                ("message_attachments", "message_id", "storage_object_id"),
                ("task_recurrence_rules", "task_id"),
                ("calendar_sync_state", "connection_id", "calendar_id"),
                ("sync_operations", "user_id", "device_id", "operation_id"),
                ("sync_changes", "user_id", "change_seq"),
                ("idempotency_records", "user_id", "operation_scope", "idempotency_key"),
                ("storage_objects", "object_key"),
                ("pending_confirmations", "confirmation_token_hash"),
            }
            unique_indexes = []
            for table in set(p[0] for p in unique_pairs):
                rows = conn.execute(text(
                    "SELECT idx.relname, array_agg(a.attname ORDER BY k.ord) "
                    "FROM pg_index i "
                    "JOIN pg_class idx ON idx.oid = i.indexrelid "
                    "JOIN pg_class tbl ON tbl.oid = i.indrelid "
                    "JOIN LATERAL unnest(i.indkey) WITH ORDINALITY AS k(attnum, ord) ON true "
                    "JOIN pg_attribute a ON a.attrelid = tbl.oid AND a.attnum = k.attnum "
                    "WHERE tbl.relname = :table AND i.indisunique AND NOT i.indisprimary "
                    "GROUP BY idx.relname"
                ), {"table": table}).all()
                unique_indexes.extend((table, frozenset(cols)) for _, cols in rows)
            for expected in unique_pairs:
                assert (expected[0], frozenset(expected[1:])) in unique_indexes, (
                    f"missing unique index {expected}"
                )

            fk_rows = conn.execute(text(
                "SELECT child.relname, parent.relname, "
                "array_agg(ca.attname ORDER BY k.ord) AS local_cols, "
                "array_agg(pa.attname ORDER BY k.ord) AS remote_cols "
                "FROM pg_constraint c "
                "JOIN pg_class child ON child.oid = c.conrelid "
                "JOIN pg_class parent ON parent.oid = c.confrelid "
                "JOIN LATERAL unnest(c.conkey) WITH ORDINALITY AS k(attnum, ord) ON true "
                "JOIN pg_attribute ca ON ca.attrelid = c.conrelid AND ca.attnum = k.attnum "
                "JOIN LATERAL unnest(c.confkey) WITH ORDINALITY AS rk(attnum, ord) "
                "  ON rk.ord = k.ord "
                "JOIN pg_attribute pa ON pa.attrelid = c.confrelid AND pa.attnum = rk.attnum "
                "WHERE c.contype = 'f' AND child.relnamespace = 'public'::regnamespace "
                "GROUP BY c.oid, child.relname, parent.relname"
            )).all()
            by_child = {}
            for child, parent, local_cols, remote_cols in fk_rows:
                by_child.setdefault(child, set()).add((
                    parent, frozenset(local_cols), frozenset(remote_cols),
                ))

            composite_devices = ("devices", frozenset({"device_id", "user_id"}), frozenset({"id", "user_id"}))
            composite_conversations = (
                "conversations", frozenset({"conversation_id", "user_id"}), frozenset({"id", "user_id"}),
            )
            assert composite_devices in by_child["sessions"]
            assert composite_devices in by_child["conversations"]
            assert composite_conversations in by_child["conversation_messages"]
            assert composite_conversations in by_child["agent_runs"]
            assert (
                "storage_objects", frozenset({"storage_object_id", "user_id"}),
                frozenset({"id", "user_id"}),
            ) in by_child["message_attachments"]

            for child, fks in by_child.items():
                table_has_user_id = conn.execute(text(
                    "SELECT EXISTS (SELECT 1 FROM information_schema.columns "
                    "WHERE table_schema = 'public' AND table_name = :t AND column_name = 'user_id')"
                ), {"t": child}).scalar_one()
                if not table_has_user_id:
                    continue
                for parent, local_cols, remote_cols in fks:
                    if parent in {"users", "storage_objects"}:
                        continue
                    parent_has_ownership = conn.execute(text(
                        "SELECT EXISTS (SELECT 1 FROM information_schema.columns "
                        "WHERE table_schema='public' AND table_name=:t AND column_name='user_id') "
                        "AND EXISTS (SELECT 1 FROM information_schema.columns "
                        "WHERE table_schema='public' AND table_name=:t AND column_name='id')"
                    ), {"t": parent}).scalar_one()
                    if parent_has_ownership and "user_id" not in local_cols:
                        raise AssertionError(
                            f"{child}->{parent} FK {local_cols} is not ownership-scoped"
                        )

            defaults = {
                ("users", "timezone"): "'UTC'::character varying",
                ("tasks", "priority"): "3",
                ("storage_quotas", "used_bytes"): "0",
                ("storage_quotas", "reserved_bytes"): "0",
                ("calendar_connections", "write_enabled"): "false",
                ("task_recurrence_rules", "exceptions"): "'[]'::jsonb",
            }
            for (table, column), expected in defaults.items():
                actual = conn.execute(text(
                    "SELECT column_default FROM information_schema.columns "
                    "WHERE table_schema='public' AND table_name=:t AND column_name=:c"
                ), {"t": table, "c": column}).scalar_one()
                assert str(actual).replace(" ", "") == expected.replace(" ", ""), (
                    f"{table}.{column}: expected default {expected}, got {actual}"
                )
    finally:
        engine.dispose()


def test_contract_minimum_indexes(live_db):
    engine = create_engine(live_db)
    try:
        with engine.connect() as conn:
            expected_prefixes = {
                "message_attachments": [("message_id", "storage_object_id")],
                "sessions": [("refresh_token_hash",)],
                "user_preferences": [("user_id", "preference_key")],
                "agent_runs": [("user_id", "updated_at")],
                "conversations": [("user_id", "updated_at")],
                "planning_proposals": [("user_id", "updated_at")],
                "tasks": [("user_id", "status", "due_at")],
                "task_reminders": [("task_id", "remind_at")],
                "agent_memory_items": [("user_id", "status", "memory_type")],
                "storage_reservations": [("status", "expires_at")],
                "idempotency_records": [("status", "expires_at")],
                "pending_confirmations": [("status", "expires_at")],
                "audit_events": [("user_id", "occurred_at")],
                "usage_events": [("user_id", "occurred_at")],
            }
            for table, prefixes in expected_prefixes.items():
                rows = conn.execute(text(
                    "SELECT array_agg(a.attname ORDER BY k.ord) "
                    "FROM pg_index i "
                    "JOIN pg_class tbl ON tbl.oid = i.indrelid "
                    "JOIN LATERAL unnest(i.indkey) WITH ORDINALITY AS k(attnum, ord) ON true "
                    "JOIN pg_attribute a ON a.attrelid = tbl.oid AND a.attnum = k.attnum "
                    "WHERE tbl.relname = :table AND tbl.relnamespace = 'public'::regnamespace "
                    "GROUP BY i.indexrelid"
                ), {"table": table}).all()
                columns = [tuple(row[0]) for row in rows]
                for prefix in prefixes:
                    assert any(cols[:len(prefix)] == prefix for cols in columns), (
                        f"{table}: no index starting with {prefix}; have {columns}"
                    )
    finally:
        engine.dispose()


def test_phase6_gmail_extension_tables(live_db):
    """Phase 6 additive extension: ``gmail_connections`` / ``gmail_sync_state``.

    Validated separately from the canonical 36-table contract so an
    unexpected/undocumented table still fails
    ``test_canonical_36_tables_columns_types_nullability_pk`` while the
    intentional Gmail extensions are asserted explicitly here (schema, PK,
    types, nullability, defaults, and composite ownership FK).
    """
    engine = create_engine(live_db)
    try:
        with engine.connect() as conn:
            tables = set(conn.execute(text(
                "SELECT tablename FROM pg_tables WHERE schemaname = 'public'"
            )).scalars())
            assert PHASE6_EXTENSION_TABLES <= tables

            columns: dict[str, dict[str, tuple[str, bool]]] = {}
            rows = conn.execute(text(
                "SELECT c.table_name, c.column_name, format_type(a.atttypid, a.atttypmod), "
                "c.is_nullable FROM information_schema.columns c "
                "JOIN pg_attribute a ON a.attrelid = ("
                "  quote_ident(c.table_schema) || '.' || quote_ident(c.table_name)"
                ")::regclass AND a.attname = c.column_name "
                "WHERE c.table_schema = 'public' AND c.table_name IN "
                "('gmail_connections','gmail_sync_state')"
            )).all()
            for table, column, sql_type, nullable in rows:
                columns.setdefault(table, {})[column] = (sql_type, nullable == "YES")

            expected = {
                "gmail_connections": {
                    "id": ("uuid", False),
                    "user_id": ("uuid", False),
                    "provider": ("character varying(24)", False),
                    "status": ("character varying(16)", False),
                    "granted_scopes": ("text[]", False),
                    "write_enabled": ("boolean", False),
                    "history_id": ("character varying(255)", True),
                    "last_synced_at": ("timestamp with time zone", True),
                },
                "gmail_sync_state": {
                    "id": ("uuid", False),
                    "user_id": ("uuid", False),
                    "connection_id": ("uuid", False),
                    "calendar_id": ("character varying(255)", False),
                    "status": ("character varying(16)", False),
                    "last_error_code": ("character varying(80)", True),
                },
            }
            for table, spec in expected.items():
                for column, spec_value in spec.items():
                    assert columns[table][column] == spec_value, (
                        f"{table}.{column}: expected {spec_value}, got {columns[table].get(column)}"
                    )

            for table in PHASE6_EXTENSION_TABLES:
                pk_cols = list(conn.execute(text(
                    "SELECT a.attname FROM pg_index i "
                    "JOIN pg_attribute a ON a.attrelid = i.indrelid AND a.attnum = ANY(i.indkey) "
                    "WHERE i.indrelid = (:t)::regclass AND i.indisprimary"
                ), {"t": table}).scalars())
                assert pk_cols == ["id"], f"{table}: unexpected PK {pk_cols}"

            default = conn.execute(text(
                "SELECT column_default FROM information_schema.columns "
                "WHERE table_name='gmail_connections' AND column_name='write_enabled'"
            )).scalar_one()
            assert str(default).replace(" ", "") == "false"

            fk_rows = conn.execute(text(
                "SELECT child.relname, parent.relname, "
                "array_agg(ca.attname ORDER BY k.ord), array_agg(pa.attname ORDER BY k.ord) "
                "FROM pg_constraint c "
                "JOIN pg_class child ON child.oid = c.conrelid "
                "JOIN pg_class parent ON parent.oid = c.confrelid "
                "JOIN LATERAL unnest(c.conkey) WITH ORDINALITY AS k(attnum, ord) ON true "
                "JOIN pg_attribute ca ON ca.attrelid = c.conrelid AND ca.attnum = k.attnum "
                "JOIN LATERAL unnest(c.confkey) WITH ORDINALITY AS rk(attnum, ord) ON rk.ord = k.ord "
                "JOIN pg_attribute pa ON pa.attrelid = c.confrelid AND pa.attnum = rk.attnum "
                "WHERE c.contype='f' AND child.relname IN ('gmail_connections','gmail_sync_state') "
                "GROUP BY c.oid, child.relname, parent.relname"
            )).all()
            fks = {
                (child, parent, frozenset(local), frozenset(remote))
                for child, parent, local, remote in fk_rows
            }
            assert (
                "gmail_sync_state", "gmail_connections",
                frozenset({"user_id", "connection_id"}), frozenset({"user_id", "id"}),
            ) in fks
            assert (
                "gmail_connections", "users",
                frozenset({"user_id"}), frozenset({"id"}),
            ) in fks
    finally:
        engine.dispose()


def test_phase7_sms_extension_tables(live_db):
    """Phase 7 additive extension: SMS Intelligence tables.

    Raw SMS bodies never reach PostgreSQL; these tables hold rule
    specifications, match/execution history metadata and extraction feedback.
    Schema, ownership-scoped composite FKs, the ``smsrulestatus`` enum and
    the required indexes are asserted explicitly, while any unexpected table
    still fails ``test_canonical_36_tables_columns_types_nullability_pk``.
    """
    engine = create_engine(live_db)
    try:
        with engine.connect() as conn:
            tables = set(conn.execute(text(
                "SELECT tablename FROM pg_tables WHERE schemaname = 'public'"
            )).scalars())
            assert PHASE7_EXTENSION_TABLES <= tables

            columns: dict[str, dict[str, tuple[str, bool]]] = {}
            rows = conn.execute(text(
                "SELECT c.table_name, c.column_name, format_type(a.atttypid, a.atttypmod), "
                "c.is_nullable FROM information_schema.columns c "
                "JOIN pg_attribute a ON a.attrelid = ("
                "  quote_ident(c.table_schema) || '.' || quote_ident(c.table_name)"
                ")::regclass AND a.attname = c.column_name "
                "WHERE c.table_schema = 'public' AND c.table_name IN "
                "('sms_monitoring_rules','sms_monitoring_history','sms_extraction_feedback')"
            )).all()
            for table, column, sql_type, nullable in rows:
                columns.setdefault(table, {})[column] = (sql_type, nullable == "YES")

            expected = {
                "sms_monitoring_rules": {
                    "id": ("uuid", False),
                    "user_id": ("uuid", False),
                    "name": ("character varying(255)", False),
                    "status": ("smsrulestatus", False),
                    "spec_json": ("text", False),
                    "version": ("integer", False),
                    "created_at": ("timestamp with time zone", False),
                    "updated_at": ("timestamp with time zone", False),
                    "last_execution_at": ("timestamp with time zone", True),
                    "match_count": ("integer", False),
                },
                "sms_monitoring_history": {
                    "id": ("uuid", False),
                    "user_id": ("uuid", False),
                    "rule_id": ("uuid", False),
                    "message_fingerprint": ("character varying(64)", False),
                    "received_at": ("timestamp with time zone", False),
                    "outcome": ("character varying(50)", False),
                    "matched_at": ("timestamp with time zone", True),
                    "extraction_summary": ("text", False),
                    "notification_sent": ("boolean", False),
                    "proposal_created": ("boolean", False),
                    "proposal_id": ("uuid", True),
                },
                "sms_extraction_feedback": {
                    "id": ("uuid", False),
                    "user_id": ("uuid", False),
                    "match_id": ("uuid", False),
                    "feedback_type": ("character varying(50)", False),
                    "feedback_note": ("text", True),
                    "created_at": ("timestamp with time zone", False),
                },
            }
            for table, spec in expected.items():
                assert set(columns[table]) == set(spec), (
                    f"{table}: columns {sorted(columns[table])} != {sorted(spec)}"
                )
                for column, spec_value in spec.items():
                    assert columns[table][column] == spec_value, (
                        f"{table}.{column}: expected {spec_value}, "
                        f"got {columns[table].get(column)}"
                    )

            for table in PHASE7_EXTENSION_TABLES:
                pk_cols = list(conn.execute(text(
                    "SELECT a.attname FROM pg_index i "
                    "JOIN pg_attribute a ON a.attrelid = i.indrelid AND a.attnum = ANY(i.indkey) "
                    "WHERE i.indrelid = (:t)::regclass AND i.indisprimary"
                ), {"t": table}).scalars())
                assert pk_cols == ["id"], f"{table}: unexpected PK {pk_cols}"

            enum_values = list(conn.execute(text(
                "SELECT e.enumlabel FROM pg_enum e "
                "JOIN pg_type t ON t.oid = e.enumtypid "
                "WHERE t.typname = 'smsrulestatus' ORDER BY e.enumsortorder"
            )).scalars())
            assert enum_values == [
                "proposed", "approved", "active", "paused", "failed", "deleted",
            ]

            index_rows = conn.execute(text(
                "SELECT tbl.relname, idx.relname FROM pg_index i "
                "JOIN pg_class idx ON idx.oid = i.indexrelid "
                "JOIN pg_class tbl ON tbl.oid = i.indrelid "
                "WHERE tbl.relnamespace = 'public'::regnamespace "
                "AND tbl.relname IN ('sms_monitoring_rules','sms_monitoring_history',"
                "'sms_extraction_feedback')"
            )).all()
            index_names = {(table, name) for table, name in index_rows}
            for required in (
                ("sms_monitoring_rules", "ix_sms_monitoring_rules_user_id"),
                ("sms_monitoring_rules", "ix_sms_monitoring_rules_user_status"),
                ("sms_monitoring_history", "ix_sms_monitoring_history_user_id"),
                ("sms_monitoring_history", "ix_sms_monitoring_history_rule_id"),
                ("sms_monitoring_history", "ix_sms_monitoring_history_message_fingerprint"),
                ("sms_extraction_feedback", "ix_sms_extraction_feedback_user_id"),
                ("sms_extraction_feedback", "ix_sms_extraction_feedback_match_id"),
            ):
                assert required in index_names, f"missing index {required}"

            fk_rows = conn.execute(text(
                "SELECT child.relname, parent.relname, "
                "array_agg(ca.attname ORDER BY k.ord), array_agg(pa.attname ORDER BY k.ord), "
                "c.confdeltype "
                "FROM pg_constraint c "
                "JOIN pg_class child ON child.oid = c.conrelid "
                "JOIN pg_class parent ON parent.oid = c.confrelid "
                "JOIN LATERAL unnest(c.conkey) WITH ORDINALITY AS k(attnum, ord) ON true "
                "JOIN pg_attribute ca ON ca.attrelid = c.conrelid AND ca.attnum = k.attnum "
                "JOIN LATERAL unnest(c.confkey) WITH ORDINALITY AS rk(attnum, ord) ON rk.ord = k.ord "
                "JOIN pg_attribute pa ON pa.attrelid = c.confrelid AND pa.attnum = rk.attnum "
                "WHERE c.contype='f' AND child.relname IN "
                "('sms_monitoring_rules','sms_monitoring_history','sms_extraction_feedback') "
                "GROUP BY c.oid, child.relname, parent.relname, c.confdeltype"
            )).all()
            fks = {
                (child, parent, frozenset(local), frozenset(remote), deltype)
                for child, parent, local, remote, deltype in fk_rows
            }
            assert (
                "sms_monitoring_rules", "users",
                frozenset({"user_id"}), frozenset({"id"}), "c",
            ) in fks
            assert (
                "sms_monitoring_history", "sms_monitoring_rules",
                frozenset({"user_id", "rule_id"}), frozenset({"user_id", "id"}), "c",
            ) in fks
            assert (
                "sms_extraction_feedback", "sms_monitoring_history",
                frozenset({"user_id", "match_id"}), frozenset({"user_id", "id"}), "c",
            ) in fks
    finally:
        engine.dispose()
