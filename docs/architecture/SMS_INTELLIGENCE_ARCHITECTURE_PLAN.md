# SMS Intelligence Architecture Plan (Phase 8)

## Status
- **Planning stage**: Architecture and contracts (Stage 2)
- **Feature**: Complete SMS Intelligence, Smart Monitoring Rules, Learning Memory, Notifications, Planner and Google Calendar Integration
- **Privacy invariant**: Raw SMS content (body, sender address, phone number) NEVER leaves the Android device

## 1. Core Architecture Decisions

### 1.1 Privacy boundary (Part 3 of spec)
- Raw SMS body: local-only, stored in Room `sms_messages` with TTL (retention-limited)
- Sender address: stored locally, sanitized in all derived records
- No backend API accepts raw SMS text — no `sms.process` worker job exists
- No remote AI provider (Arvan/OpenAI) ever receives SMS content
- All extraction happens on-device via deterministic local intelligence
- Only sanitized structured proposals reach Planner after explicit user approval

### 1.2 SMS module structure (Android)
```
android/feature/sms/
├── build.gradle.kts         (created)
├── src/main/AndroidManifest.xml  (created — RECEIVE_SMS, READ_SMS, POST_NOTIFICATIONS, receiver)
├── src/main/kotlin/app/hamsafar/android/feature/sms/
│   ├── SmsModels.kt          (created — domain models: SmsRuleSpec, SmsRuleStatus, conditions, actions)
│   ├── SmsLocalStore.kt      (created — domain interface + record types)
│   ├── SmsSensitiveFilter.kt (created — OTP/sensitive EN/FA detection)
│   ├── SmsRoomStore.kt       (pending — Room adapter implementing SmsLocalStore)
│   ├── SmsIngestReceiver.kt  (created — BroadcastReceiver; delegates to Worker)
│   ├── SmsProcessingWorker.kt (created — needs refinement; coroutine worker)
│   ├── SmsRuleCodec.kt       (pending — JSON serialization/validation of rule specs)
│   ├── SmsExtraction.kt      (pending — deterministic EN/FA extraction: discounts, dates, amounts)
│   ├── SmsRuleEngine.kt      (pending — full evaluation pipeline)
│   ├── SmsSenderResolver.kt  (pending — sender normalization)
│   ├── SmsNotifier.kt        (pending — notification channels + posting)
│   ├── SmsPermissions.kt     (pending — permission gateway integration)
│   ├── SmsTools.kt           (pending — Central Agent tool implementations)
│   ├── SmsDashboardScreen.kt (pending — Compose UI)
│   └── SmsRuleDetailsScreen.kt (pending)
└── src/test/kotlin/          (pending — unit tests)
```

### 1.3 Room schema (core/database)
- New `SmsRoom.kt` (created): 7 tables — `sms_messages`, `sms_rules`, `sms_rule_executions`, `sms_matches`, `sms_notification_deliveries`, `sms_pending_proposals`, `sms_feedback`
- `HamsafarDatabase` version bumped 7 → 8
- Migration `MIGRATION_7_8_SMS` (created in SmsRoom.kt)
- Entities registered in `PlannerRoom.kt` @Database (done)

### 1.4 Central Agent integration (backend, Stage 5)
The Central Agent (single AI brain) manages rule lifecycle through structured tool calls. Tools operate on **rule specifications only** — never raw SMS:

- `create_sms_monitoring_rule` → validates structured rule spec → returns pending-approval record
- `list_sms_monitoring_rules` / `get_sms_monitoring_rule`
- `update_sms_monitoring_rule` / `pause_sms_monitoring_rule` / `resume_sms_monitoring_rule` / `delete_sms_monitoring_rule`
- `get_sms_monitoring_history` / `get_sms_monitoring_statistics`
- `submit_sms_extraction_feedback` / `create_sms_planner_proposal`

Rule activation flow: user instruction → Central Agent interprets → structured rule spec → user explicit approval → rule saved locally on Android device → local engine executes.

### 1.5 Learning Memory integration (Stage 6)
- User feedback on matches (`useful`/`not_relevant`/`wrong_sender`/etc.) → `sms_feedback` local records → synced to existing Learning Memory domain via existing memory lifecycle (explicit/inferred/correction/rejection)
- No separate memory system; no raw SMS stored as memory
- Corrections update rules + memory atomically (reconciliation on failure)

### 1.6 Notifications (Stage 7)
- Channels: `sms_monitoring_default`, `sms_monitoring_important`, `planner_reminders`, `proposal_approval`
- Dedup: persistent `sms_notification_deliveries` tracking
- Actions: open app, view match, create reminder (post-approval), dismiss
- Privacy: no raw SMS in notification content; lock-screen privacy setting

### 1.7 Planner integration (Stage 8)
- Matched extraction → `sms_pending_proposals` (status: pending)
- User approval → existing Planner proposal workflow → task/reminder creation
- No automatic task creation without approval
- Idempotent: same match cannot create duplicate proposals

### 1.8 Google Calendar (Stage 9)
- Approved events → existing Calendar domain (via backend)
- Current OAuth scope: `calendar.readonly` — write requires `calendar.events` scope
- Write path implemented but gated: shows "pending connection/write authorization" until HTTPS + write scope available
- No fake success states

## 2. Rule State Machine
```
proposed (Central Agent) → approved (user) → active
active ⇄ paused (user)
active/paused → deleted (user)
active → failed (non-recoverable error, e.g. permission revoked)
```

## 3. Processing State Machine (per message)
```
received → processing → processed (matched or not_matched)
received → skipped (sensitive_otp / no_permission / rule_deleted)
processing → failed (worker error, retried up to N times)
```

## 4. Notification Delivery State
```
pending → posted → dismissed/tapped/failed
```

## 5. Pending Proposal State
```
pending → approved → (Planner task created)
pending → rejected
pending → expired
```

## 6. Contract Updates Required (Stage 2)
- DATABASE_CONTRACT.md: add SMS tables section (local-only, no backend tables for raw SMS)
- DATA_DICTIONARY.md: add SMS table definitions
- OPENAPI.yaml: no new endpoints required (rule management via Central Agent tools; Planner proposals via existing endpoints)
- DECISION_REGISTER.md: SMS privacy boundary decision (P-SMS-01), rule lifecycle decision
- CONTRACT_TRACEABILITY.md: SMS requirements traceability
- CONFLICTS_AND_BLOCKERS.md: note Android SMS permission policy (Google Play restrictions)

## 7. Implementation Stages (Part 20 of spec)
1. ✅ Repository audit
2. 🔄 Architecture and contracts (this document)
3. ⬜ Android SMS foundation (module, permissions, ingestion, Room, durable processing)
4. ⬜ Local intelligence and monitoring rules (sender resolution, extraction, rule engine, sensitive filter)
5. ⬜ Central Agent integration (rule-management tools, validation, approval workflow)
6. ⬜ Learning Memory (corrections, feedback, preferences)
7. ⬜ Notifications (channels, delivery, dedup, actions, preferences)
8. ⬜ Planner and reminders (proposal/approval workflow, reminder creation)
9. ⬜ Google Calendar (secure write path, OAuth constraints)
10. ⬜ UI and privacy controls (Compose screens, settings, history, deletion, retention)
11. ⬜ Tests and hardening (unit, integration, security privacy tests)
12. ⬜ Build and documentation (APK, lint, docs, final report)

## 8. External Blockers (genuine, per spec Part 21)
- **B-Google-HTTPS**: Public HTTPS endpoint + OAuth client creation paused until server administrator provides endpoint — Calendar write path cannot be live-tested
- **B-Google-Write-Scope**: Calendar scope is `calendar.readonly`; `calendar.events` write scope not yet granted — Calendar event creation blocked
- **B-Google-Play-SMS**: Google Play SMS policy restricts RECEIVE_SMS/READ_SMS to default-handler apps; distribution outside Play Store (direct APK) unaffected

## 9. Definition of Done (Part 19)
All items in the spec's checklist must pass before this feature is marked complete. See spec Part 19 for the full list.
