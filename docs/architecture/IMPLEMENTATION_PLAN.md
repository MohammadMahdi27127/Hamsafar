# IMPLEMENTATION PLAN - Phase Zero

## File Structure Proposal (Preliminary Architecture Proposal Only)

```
docs/architecture/
├── DECISION_REGISTER.md          # Decision classifications (LOCKED/PROVISIONAL/BLOCKED)
├── CONTRACT_TRACEABILITY.md      # C-01 to C-12 traceability matrix
├── CONFLICTS_AND_BLOCKERS.md     # ARCH-CONFLICT-### and B-### listings
└── IMPLEMENTATION_PLAN.md        # This file: file order and artifact creation sequence

# The following directories and files are PROPOSED architecture only;
# NO files, code, or scaffolds are created in Fase Zero.
# See F.9 prohibitions: "No Feature implementation", "No scaffold creation",
# "No dependency installation beyond core requirements", "No architecture changes
# without architect approval".

# C-09 is SOLELY for Scanner contract. Memory, preference, or other domains
# must NOT be classified under C-09. No new Memory contract or ID is made up
# in this phase.
```

## Artifact Creation Order (Fase Zero - Four Documents Only)

### Phase Zero Deliverables (Four Documents Only)

1. **DECISION_REGISTER.md** - Decision classifications (17 LOCKED, 6 PROVISIONAL, 12 BLOCKED)
   - Created: L-01 through L-17; L-18 through L-21 removed as duplicates
   - Canonical IDs used consistently across all files

2. **CONTRACT_TRACEABILITY.md** - C-01 to C-12 traceability matrix
   - Created: R-01 through R-12; only valid Contract IDs C-01 to C-12
   - C-09 exclusively for Scanner; C-19, C-21 excluded
   - TBD where no evidence; no speculative technical details

3. **CONFLICTS_AND_BLOCKERS.md** - Conflicts and blockers listing
   - Created: 5 ARCH-CONFLICT-###, 12 B-###
   - C-19, C-21 removed from all conflict references
   - Blocker rules enforced; F.10/F.12 coordination

4. **IMPLEMENTATION_PLAN.md** - File structure and order proposal
   - Created: Four-document system only
   - C-09 usage restricted to Scanner
   - No Memory files classified under C-09

### Output Verification

All four Phase Zero artifacts created (documents only, no code or scaffolds):
- `docs/architecture/DECISION_REGISTER.md`
- `docs/architecture/CONTRACT_TRACEABILITY.md`
- `docs/architecture/CONFLICTS_AND_BLOCKERS.md`
- `docs/architecture/IMPLEMENTATION_PLAN.md`

### Pre-Fase 1 Prerequisites (Informational Only; No Action in Fase Zero)

These items are listed for awareness but NO action is taken in Fase Zero:

1. Resolve B-01: PostgreSQL DBaaS actual plan confirmation (TBD in C-11)
2. Resolve B-02: Redis actual plan testing (TBD in C-12)
3. Resolve B-03: MinIO/Object Storage actual configuration (TBD in C-12)
4. Confirm C-01: PostgreSQL DDL and ERD final (LOCKED; already complete)
5. Confirm C-10: Auth/session/device contract (LOCKED; pending B-06)
6. Confirm C-03: Tool Manifest and JSON Schema (LOCKED; pending B-04)

**Note**: Items 1-6 are documented in traceability matrices but NO contracts are finalized,
no schemas generated, no code written, and no infrastructure configured in Fase Zero.

### Phase Boundaries (Exact Alignment with F.10 and F.12)

| Fase | Entry Conditions (from F.10/F.12) | Exit Conditions (from F.10/F.12) |
|---|---|---|
| 0 (Current) | All 4 artifacts completed; architect approval of Phase Zero decisions | All conflict/blocker status clear; architect signs off for Fase 1 |
| 1 | Contracts C-01 to C-10 confirmed (DDL/ERD, OpenAPI, Tool Schema, state machines) | DDL/ERD, OpenAPI, Tool Schema, state machines green; lint & contract tests pass |
| 2 | Backend Foundation built (Modular Monolith) | Build green; tests green; no Feature logic complete |
| 3 | Android Foundation built | Build on target device/emulator; migration & transport tests pass |
| 4 | Trust & Agent Runtime | Provider interface/mock; Arvan adapter post-protocol validation; Run lifecycle tests |
| 5 | Planner MVP | Proposal→approval→Task/Reminder transaction; timezone/DST; duplicate approval tests |
| 6 | Google Calendar | OAuth, token encryption, mapping, bidirectional sync; mock/contract tests |
| 7 | Scanner MVP | Permission flow, app/device/storage inventory, findings; capability tests |
| 8 | Storage & Workers | Upload reservation, elastic optional quota, object storage, worker jobs, retention tests |
| 9 | Hardening & Release | Privacy controls, observability, backup/restore, signing, staged rollout |
| 10 | Hardening & Release (continued) | Threat model, RPO/RTO, release checklist, human approval |
| Future | Messenger | Connector/integration independent (post product decision, API review) |

**Key**: Fase 0 entry requires only the four document artifacts and architect approval.
Fase boundaries and entry/exit conditions extracted exactly from F.10 and F.12.

### Key Constraints (From F.9 Prohibitions - Strictly Enforced)

- ❌ No Feature implementation in Fase 0
- ❌ No scaffold creation for Features
- ❌ No dependency installation beyond core requirements
- ❌ No executable migrations generation
- ❌ No real service connection (Arvan, Darkube, Google OAuth, SMS)
- ❌ No secret creation or deployment
- ❌ No deploy or push operations
- ❌ No architecture changes without architect approval
- ❌ No blocker filling with hidden assumptions
- ❌ No Feature or infrastructure creation of any kind
- ❌ No code, modules, or directories created outside `docs/architecture/`
- ❌ No database, migrations, or ORM models generated
- ❌ No API endpoints or routes created
- ❌ No Android modules, Gradle, or Compose files created
- ❌ No tool implementations or registries created

### Cross-File Coordination Controls (Verified After Revision)

1. ✅ All Decision IDs unique (L-01 through L-17; 17 total)
2. ✅ All Contract IDs in valid range (C-01 through C-12; 12 total; C-19, C-21 excluded)
3. ✅ All Blocker IDs unique (B-01 through B-12; 12 total)
4. ✅ All inter-file references valid and consistent
5. ✅ No decision LOCKED in one file and BLOCKED in another without exact difference explanation
6. ✅ No resolved conflict introduced as open in another file
7. ✅ Fase order and dependencies consistent across all docs (extracted from F.10/F.12)
8. ✅ Every requirement traced to Contract, Module, and Acceptance Test to extent main doc allows
9. ✅ No hidden assumptions or new decisions introduced
10. ✅ C-09 exclusively for Scanner; Memory files NOT under C-09

### Summary Statistics

| Metric | Value |
|---|---|
| Total Phase Zero artifacts | 4 (all documents, zero code/scaffolds) |
| LOCKED decisions | 17 (L-01 through L-17) |
| PROVISIONAL decisions | 6 (P-01 through P-06) |
| BLOCKED decisions | 12 (B-01 through B-12) |
| Unique Contract IDs | 12 (C-01 through C-12; C-19, C-21 excluded) |
| Invalid Contract IDs excluded | 2 (C-19, C-21) |
| Architectural conflicts | 5 (ARCH-CONFLICT-01 through -05) |
| Blocker IDs | 12 (B-01 through B-12) |
| Traceability entries | 12 (R-01 through R-12) |
| Files/directories created (actual) | 0 (zero; all are document proposals only) |
| Code/scaffolds created | 0 (strictly prohibited per F.9) |
| Features implemented | 0 (strictly prohibited per F.9) |

### Next Step

After architect approval of these four Phase Zero document artifacts (and verification of the above controls), proceed to Fase 1 with executable contract specifications. Fase 1 entry condition: "Contracts C-01 to C-10 confirmed" as documented in F.10/F.12.

**Critical**: No code, scaffolds, features, or infrastructure is created in Fase Zero. The Implementation Plan is a preliminary architecture proposal only, documenting file structure conventions and ordering for future phases.