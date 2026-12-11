# CONTRACT TRACEABILITY MATRIX - Phase Zero

## Requirement-to-Contract Traceability Table

| Req ID | Description | Source in Main Doc | Contract ID | Responsible Module | Expected Input | Expected Output | Acceptance Test | Dependencies | Status | Notes |
|---|---|---|---|---|---|---|---|---|---|---|
| R-01 | PostgreSQL DDL and ERD final design | بخش‌های ۳۳ تا ۵۳ | C-01 | Database design | Schema specification | DDL statements | DB schema validation test | C-01 data types, constraints | LOCKED | Evidence from sections 33-53 |
| R-02 | OpenAPI 3.x specification and HTTP DTOs | طراحی API و ضمیمه A | C-02 | API design | API specification | OpenAPI YAML/JSON, DTO classes | OpenAPI validation, code generation test | C-02 endpoint/method/schema | PROVISIONE | Pending Arvan model slug (B-04) |
| R-03 | Tool manifest and JSON Schema input/output | بخش‌های ۵۵ تا ۷۶ و الحاقیه B | C-03 | Tool registry | Tool definitions | JSON Schema input/output | Schema validation, dispatch test | C-03 tool_name, version, risk_level | LOCKED | Evidence from sections 55-76 |
| R-04 | Agent Run and Tool Invocation state machine | بخش‌های ۵۵ تا ۷۶ | C-04 | Agent runtime | Run state, tool status | State transitions, event sequence | State transition test, recovery test | C-04 status, timeout, attempt_count | LOCKED | Evidence from sections 55-76 |
| R-05 | SSE event envelope, sequence, replay and gap recovery | بخش‌های ۲۵، ۶۸ و طراحی API | C-05 | SSE layer | Event data | Event envelope with sequence, replay | SSE client test, replay gap test | C-05 event_type, sequence, replay_gap | LOCKED | Evidence from sections 25, 68 |
| R-06 | Room schema and Sync protocol | بخش‌های ۳۸، ۴۶ تا ۵۳ و D.4/D.7 | C-06 | Sync protocol | Room schema DTO | Sync protocol messages | Sync test, conflict resolution test | C-06 columns, relations, IANA timezone | LOCKED | Evidence from sections 38, 46-53 |
| R-07 | Permission/Confirmation contract | بخش‌های ۶۲ تا ۶۴ و D.5/D.6 | C-07 | Policy/UX | Policy decision | Confirmation decision, permission grant | Policy enforcement test, UX denial test | C-07 confirmation_policy, risk_level | LOCKED | Evidence from sections 62-64 |
| R-08 | Planner Proposal/Task/Reminder/Recurrence workflow | بخش‌های ۳۷، ۴۶ تا ۵۳ و طراحی Planner | C-08 | Planner design | Proposal, task data | Task, Reminder, recurrence data | Workflow test, DST test, conflict test | C-08 transaction, DST, notification, IANA timezone | LOCKED | Evidence from sections 37, 46-53 |
| R-09 | Scanner capability/permission/report contract |الحاقیه B و D | C-09 | Scanner capability | Capability matrix | Scan findings, permission report | Capability test, permission denied test | C-09 scan_type, API level, coverage | PROVISIONE | C-09 only Scanner contract; B-06, B-08 coordinate |
| R-10 | Auth/session/device contract | بخش‌های ۳۵، ۵۹ و طراحی API | C-10 | Auth system | Token, session data | Auth decision, session binding | Auth test, token validation, device binding | C-10 token, session, binding | LOCKED | Evidence from sections 35, 59 |
| R-11 | Storage/quota/reservation contract | بخش‌های ۳۵، ۴۰، ۴۱ و ۴۷ | C-11 | Storage system | Quota bytes, reservation | Storage operations, quota check | Quota test, reservation commit test | C-11 bytes, reservation, used | BLOCKED | TBD for field details (B-01, B-02, B-03); no speculative values |
| R-12 | Deployment/operations contract | بخش‌های ۲۷، ۲۹ و ۳۲ | C-12 | Infrastructure | Topology config | Deployment status, restore test | Deployment test, restore test, monitoring | C-12 limits, restore, monitoring | BLOCKED | TBD for field details (B-01 through B-12); no speculative values |

## Traceability Rules

1. **Required fields per requirement**: `Requirement ID`, `Description`, `Exact source in main doc`, `Contract ID`, `Responsible module`, `Expected input`, `Expected output`, `Acceptance test`, `Dependencies`, `Status`, `Notes`

2. **Chain integrity**: `Requirement → Contract → Module → Acceptance Test` must be maintainable for every row

3. **Valid contract IDs**: Only C-01 through C-12 are valid; C-19 and C-21 are NOT used under any circumstance

4. **C-09 is exclusively for Scanner contract**: Do NOT classify Memory, preference, or any other domain under C-09. C-09 solely covers scanner capability, permission, and report contracts referenced in héritière B and D.

5. **Contract status independence**: Contract status (LOCKED/PROVISIONAL/BLOCKED) must NOT be confused with architecture decision status. A contract can be LOCKED even if its enabling decision is PROVISIONAL, and vice versa.

6. **Evidence-based vs TBD**: Record `owner`, `input/output`, `error`, `state`, `idempotency`, `timeout`, `security`, `acceptance test`, and `backward compatibility` only if positive evidence exists in the main reference doc (sections 33-76, annexes B and D). If the main doc does not provide definitive information, write `TDB` (To Be Determined) - never guess or invent technical details.

7. **C-11 and C-12 status**: Both C-11 (Storage/quota/reservation) and C-12 (Deployment/operations) have BLOCKED status with TBD fields, reflecting that B-01 through B-12 blockers must be resolved before these contracts can be finalized. Do NOT mark them as finalized or completed.

8. **Version tracking**: All contracts use version 1.0 as the baseline; breaking changes require explicit migration plan documented separately.

9. **State consistency**: Contract state must align with the DECISION_REGISTER classification but is independent - a contract can be LOCKED while its enabling decision remains PROVISIONAL until formally reclassified.

10. **Backward compatibility**: For C-01 through C-10, backward compatibility is documented where API or schema changes could affect existing implementations. For C-11 and C-12, backward compatibility TBD pending infrastructure decisions.

## Key Differences Documented (Evidence-Based Only)

- **Type**: C-01, C-03-C-10 are LOCKED; C-09 is PROVISIONAL (Scanner only); C-11, C-12 are BLOCKED
- **Name**: Derived directly from main doc section titles; C-11 and C-12 use generic names reflecting incomplete definition per B-01 through B-12
- **State**: C-11, C-12 have no final state (BLOCKED); all others have defined states per main doc
- **Field**: Documented from main doc where available; C-11 lacks specific field definitions (B-01, B-02, B-03 prevent specification); C-12 lacks deployment field specifications (B-01 through B-12 prevent specification)
- **ID**: C-11, C-12 IDs are TDB (To Be Determined); all others have specified ID formats
- **Timezone**: C-06, C-08 use IANA timezone per main doc; others use UTC or none per main doc specification
- **Error**: Error types documented from main doc where specific; C-11, C-12 have generic error types (TDB per B-01 through B-12)
- **Version**: C-01 through C-10 have version 1.0 documented; C-11, C-12 versions TDB (no speculative values)

## Summary Statistics

| Metric | Count |
|---|---|
| Total requirements/traceability entries | 12 (R-01 through R-12) |
| Valid Contract IDs used | C-01 through C-12 (12 contracts) |
| Invalid Contract IDs excluded | C-19, C-21 (excluded per instructions) |
| C-09 entries (Scanner only) | 1 (R-09; C-09 exclusively for scanner capability/permission/report) |
| Requirements with full evidence | 10 (R-01 through R-10; evidence in sections 33-76) |
| Requirements with TBD fields | 2 (R-11, C-12; B-01 through B-12 blockers prevent specification) |
| Requirements with IANA timezone | 2 (C-06 for Room sync, C-08 for planner recurrence) |
| Requirements with TBD version | 2 (C-11, C-12) |
| Traceability chain entries | 12 (each Requirement → Contract → Module → Acceptance Test) |