# Hamsafar — SSE Contract (C-05)

Sources: §68.1–68.2 (rank 4, canonical envelope + event names) + API design §2/§3 (rank 5, auth-before-stream + error codes). §5.2 variant envelope/names are mapped aliases only — see §7.

## 1. Endpoint

`GET /api/v1/agent/runs/{run_id}/events` — `text/event-stream`, authenticated (Bearer access token; same auth as REST). Ownership: run must belong to caller, else `404 NOT_FOUND` envelope (JSON, before stream starts).

## 2. Canonical event envelope (§68.1 — wire names prevail)

One JSON object per SSE `data:` block. SSE `id:` = `event_id` (opaque string, §68.1). SSE `event:` line = `type`.

```json
{
  "event_id": "opaque-event-id",
  "run_id": "uuid",
  "sequence": 17,
  "type": "tool.awaiting_confirmation",
  "created_at": "2026-12-11T08:00:00Z",
  "data": { "invocation_id": "uuid", "display_summary": "...", "expires_at": "2026-12-11T08:05:00Z" }
}
```

| Wire field (§68.1) | DB column (§47 `agent_run_events`) | Rule |
|---|---|---|
| `event_id` | `id` | opaque unique id; equals SSE `id:` |
| `run_id` | `run_id` | owning run; must match path |
| `sequence` | `sequence_no` | strictly increasing per run, assigned at durable write; gaps = undelivered/lost events (client must resume, §4) |
| `type` | `event_type` | closed set §3 |
| `created_at` | `created_at` | server RFC 3339 UTC |
| `data` | `payload` | redacted, versioned, minimal — never API keys, full prompts, hidden reasoning, full tool payloads, or unnecessary personal data (§68) |

Durable source of truth: `agent_run_events` rows. SSE is a projection of that log; events are written before they are streamed. Reconnect must never re-execute a tool — replay is events only (§68).

## 3. Canonical event types (§68.2, closed set)

`run.accepted`, `run.started`, `run.progress`, `assistant.delta`, `assistant.message.completed`, `agent.clarification.required`, `tool.proposed`, `tool.awaiting_confirmation`, `tool.dispatched`, `tool.awaiting_device`, `tool.started`, `tool.completed`, `tool.failed`, `run.completed`, `run.failed`, `run.cancelled`, `run.waiting_for_user`, `run.heartbeat`.

Payload minimums (canonical): `tool.proposed`/`tool.dispatched`/`tool.started` → {invocation_id, tool_name?, execution_target?, risk_level? as applicable}; `tool.awaiting_confirmation` → {invocation_id, display_summary, expires_at} (§68.1 example; confirmation_id joins via invocation); `tool.completed`/`tool.failed` → {invocation_id, status, error_code?}; `run.completed/failed/cancelled` are terminal — server closes the stream after a terminal event. `run.heartbeat` changes no domain state (§68). `run.waiting_for_user` is an event name only — it is NOT a run status (§58.1 canonical states govern; see STATE_MACHINES §1). Exact per-type payload sub-schemas: versioned in implementation against this contract; field additions are backward-compatible, removals are breaking.

## 4. Ordering, resume, Last-Event-ID (§68)

- Delivery order = `sequence` order per run. Client processes idempotently by `event_id` (dedupe set persisted locally, ANDROID_DATA_CONTRACT `local_agent_events`/`processed_server_events`).
- Resume: client reconnects with `Last-Event-ID: <event_id>` (or sequence cursor); server maps it to the stored sequence (§68) and replays all events with greater sequence, then continues live. Replay never re-executes tools.
- Retention expired / unknown position: §68 semantics = `replay_gap` + current-run snapshot. Wire form: HTTP `409` with error code `RUN_NOT_RESUMABLE` (API-design base code) and `details` indicating replay_gap; client then loads `GET /agent/runs/{run_id}` snapshot + message history. Never guess a position.
- Gap detection: if received `sequence` jumps by >1 without resume, client treats stream as broken → reconnect with last processed `Last-Event-ID`.

## 5. Errors and cancellation on-stream

- `run.cancelled` / `run.timed_out` / `run.failed` are terminal events; server closes the stream after a terminal event.
- Transport errors mid-stream: connection drop only; client resumes per §4. Validation/auth errors before stream start: standard JSON error envelope (§2 of OPENAPI.yaml), never an SSE frame.
- Cancellation is client-initiated via `POST /agent/runs/{id}/cancel`; the stream confirms with `run.cancelled` (not by silent close).

## 6. Explicit TBDs (do not invent)

| Item | Status |
|---|---|
| Heartbeat | Event type `run.heartbeat` is canonical (§68.2) and changes no domain state; heartbeat **interval** value **TBD** |
| Replay retention window for `agent_run_events` (how long `Last-Event-ID` resume works) | **TBD** — interacts with message `retention_until`; until decided, expired resume → `RUN_NOT_RESUMABLE` + snapshot (§4) is the contract behaviour |
| Max replay batch / backpressure on slow clients | **TBD** |
| `Retry-After` behaviour on reconnect storms | **TBD** (REST 429 rule applies; SSE-specific value not set) |

## 7. Alias mapping from API-design §5.2 (superseded names/envelope, not emitted)

Wire envelope (§68.1) supersedes §5.2 envelope field names: `event_type→type`, `sequence_no→sequence`, `payload→data`, `occurred_at→created_at` (DB columns keep §47 names; mapping in §2). Event-name aliases:

| §5.2 name | Canonical (§68.2) |
|---|---|
| agent.run_started | run.started |
| agent.message_delta | assistant.delta |
| agent.tool_call | tool.proposed |
| agent.tool_result | tool.completed / tool.failed |
| agent.confirmation_required | tool.awaiting_confirmation |
| agent.completed / agent.failed / agent.cancelled | run.completed / run.failed / run.cancelled |
