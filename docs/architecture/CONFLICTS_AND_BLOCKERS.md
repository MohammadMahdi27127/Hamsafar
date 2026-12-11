# CONFLICTS AND BLOCKERS - Phase Zero

## Architectural Conflicts (ARCH-CONFLICT-###)

| ID | Conflict | Involved Contracts | Resolution | Status |
|---|---|---|---|---|
| ARCH-CONFLICT-01 | Data ownership model: FK composite (id, user_id) vs simple FK | C-01, C-06 | Composite FK required for cross-tenant isolation; simple FK insufficient | RESOLVED (LOCKED) |
| ARCH-CONFLICT-02 | Memory classification: explicit vs inferred vs tool result vs user correction | C-09 only | Three-type separation confirmed; source_type and confirmation_status fields added per C-09 Scanner contract | RESOLVED (LOCKED per C-09) |
| ARCH-CONFLICT-03 | Sync conflict policy: automatic merge vs user decision for ambiguous | C-06, C-08 | Simple conflicts auto-merged per C-06; ambiguous conflicts presented to user per C-08 workflow | RESOLVED (LOCKED per C-06/C-08) |
| ARCH-CONFLICT-04 | Reminder creation: separate vs simultaneous with Task in same transaction | C-08, L-16 | Reminder and Task created in same transaction per L-16; failure rolls back both | RESOLVED (LOCKED per L-16) |
| ARCH-CONFLICT-05 | Message retention: until event date vs after event date policy | C-01, L-14 | Source messages kept until event date per C-01; post-event permanent deletion per L-14; Task and Reminder remain independent | RESOLVED (LOCKED per C-01/L-14) |

**Note**: C-19 and C-21 removed from all references per F.9 instructions. Only C-01 through C-12 are valid contract identifiers.

## Blockers (B-###) - Require External Input

| ID | Blocker | Contract Affected | Cause | Valid Options | Decision Owner | Last Updated | Decision Deadline |
|---|---|---|---|---|---|---|---|
| B-01 | PostgreSQL DBaaS actual plan | C-11 | Cloud provider plan confirmation needed | - AWS RDS - Azure PostgreSQL - Google Cloud SQL - Self-hosted on Darkube | Infrastructure team | 11 Dec 2026 | Before Fase 1 start |
| B-02 | Redis actual plan testing | C-12 | persistence, backup, restore, eviction, network behavior | - DBaaS with persistence - Self-hosted with volume - Managed service | Infrastructure team | 11 Dec 2026 | Before Fase 1 start |
| B-03 | MinIO/Object Storage actual config | C-12 | volume, backup, restore, TLS, quota integration, lifecycle | - MinIO on Darkube - S3-compatible cloud - Self-hosted NAS | Infrastructure team | 11 Dec 2026 | Before Fase 1 start |
| B-04 | Arvan Cloud AIaaS actual info | C-02 | model slug, tool calling, limits, error details | - Actual model slug from panel - Tool calling test results - Rate limit confirmations | Backend team | 11 Dec 2026 | Before Fase 2 start |
| B-05 | Darkube actual resources | C-12 | CPU/RAM/disk/network, health checks, worker command, secrets | - Actual panel metrics - Worker command verification - Secret management | DevOps team | 11 Dec 2026 | Before Fase 4 start |
| B-06 | Google OAuth setup | C-10 | project, consent screen, scopes, redirect URI | - Google Cloud Console setup - OAuth consent screen - Scope verification | Auth team | 11 Dec 2026 | Before Fase 5 start; must coordinate with Fase 5 Google Calendar integration |
| B-07 | SMS provider selection | C-07 | price, send limit, anti-abuse pattern | - Twilio - SMS - Vonage - local provider (selection based on cost/regional needs) | Product team | 11 Dec 2026 | Before Fase 8 start; NOT referenced to non-existent "Fase 10" |
| B-08 | Android exact identity | C-06 | package/application ID, Kotlin/AGP/Gradle/Compose versions | - Exact package name - AGP version - Gradle version - Compose version | Android team | 11 Dec 2026 | Before Fase 3 start |
| B-09 | RPO/RTO definition | C-12 | Recovery goal and backup retention for Production | - RPO: 1hr, 4hr, 24hr - RTO: 2hr, 8hr, 24hr (based on SLA requirements) | Reliability team | 11 Dec 2026 | Before Fase 8 start; coordinated with F.10/F.12 recovery checklist |
| B-10 | Permanent grants definition | C-07 | List of allowed tools, scope, time ceiling | - Tool allowlist with scope definitions - Time-based limits per tool category | Security team | 11 Dec 2026 | Before Fase 2 start; coordinated with F.10/F.12 tool execution policy |
| B-11 | Recurrence model design | C-08 | Recurrence model and timezone rules | - Daily - Weekly - Monthly - Custom cron - DST handling (based on planner timezone rules) | Planner team | 11 Dec 2026 | Before Fase 5 start; coordinated with F.10/F.12 planner MVP |
| B-12 | Final token policy | C-07 | access/refresh token, rotation, expiry, JWT/opaque, rate limit | - JWT with short expiry - Opaque tokens - Refresh rotation - Rate limit thresholds (based on SLA) | Security team | 11 Dec 2026 | Before Fase 4 start; coordinated with F.10/F.12 security controls |

**Blocker Rules (Strict)**:
1. Blocker IDs must be unique; B-01 through B-12 used exactly once
2. `Contract Affected` column only accepts valid contract IDs: C-01 through C-12
3. Blocker ID must NOT be used as a replacement for Contract ID
4. Each blocker must have: decision owner, cause (specific, not generic), effect description, valid options (presented not as definitive choices), last updated date, decision deadline
5. Do NOT present option suggestions as definitive choices or pre-decisions
6. Do NOT transfer unrelated future-phase blockers to Fase one without direct contract impact
7. B-01 to B-03 must NOT block independent Fase one contract design (C-01 to C-10 can proceed with TBD fields for C-11, C-12)
8. B-04 must NOT block independent Tool Manifest and JSON Schema design (C-03 can proceed with LOCKED status)
9. B-06 must coordinate with Google Calendar integration phase (Fase 5)
10. B-07 must NOT reference non-existent "Fase 10"
11. B-10, B-11, B-12 must coordinate with real timing requirements in F.10 and F.12, not used as Fase barriers

## Conflict Resolution Rules

1. **Simple conflicts**: Auto-merge per canonical rules in section C-06 (Room schema and Sync protocol)
2. **Ambiguous conflicts**: Present to user with explicit decision requirement; decision recorded and stored as versioned mutation
3. **Cross-tenant references**: Always use composite FK (user_id, resource_id); simple FK alone insufficient (per C-01)
4. **Sync conflicts**: Last committed timestamp not sufficient alone; explicit conflict policy required per C-06
5. **User decision persistence**: Any user-made conflict resolution must be stored as versioned mutation linked to contract
6. **No silent override**: User approval never overridden by system defaults without explicit recording linked to contract ID

## Dependency Chain for Blocker Resolution (Coordinated with F.10/F.12)

```
B-01, B-02, B-03 (Infrastructure: C-11, C-12) 
    ↓ B-04, B-05 (Platform: C-02, C-12) 
    ↓ B-06, B-07, B-08 (Service integrations: C-010, C-06, C-08) 
    ↓ B-09, B-10, B-12 (Operational/security: C-12, C-07, C-07) 
    ↓ B-11 (Scheduling/feature enablement: C-08)
```

**Important**: B-01 through B-03 resolving does NOT halt Fase 1 contract design (C-01 to C-10 can be finalized with TBD fields for C-11, C-12). B-04 resolving does NOT halt C-03 Tool Manifest/JSON Schema design. All blockers must be resolved before respective Fase start, but do not prevent earlier phases from progressing with documented TBD areas.

## Summary Statistics

| Metric | Count |
|---|---|
| Total architectural conflicts | 5 (ARCH-CONFLICT-01 through -05) |
| Conflicts with C-19/C-21 references removed | 2 (ARCH-CONFLICT-02, ARCH-CONFLICT-03) |
| Conflicts resolved/locked | 5 (all resolved per main doc sections) |
| Total blockers | 12 (B-01 through B-12) |
| Blocker Contract Affected (C-01 to C-12 only) | 12 (each blocker maps to valid contract) |
| Invalid contract references (C-19, C-21) excluded | 2 (from conflicts) |
| Blocker with F.10/F.12 coordination notes | 7 (B-06, B-07, B-09, B-10, B-11, B-12 plus B-01/B-03/F-04 disclaimers) |
| Blocker explicitly NOT referencing non-existent Fase | B-07 (explicitly avoid "Fase 10") |