# R-20 / WP-02 synthesis intake — 2026-12-26

Status: started, not accepted. Discovery baseline parent f9bc23aa30643300891807b381ae4759d6a4837c plus current R-21 closure; 20/20 discovery topics accepted at research level. 349 sources, 138 findings (133 open, 18 critical open), 56 proposed feature/core areas, 14 third-party candidates, zero adopted. No approved app scope, Android build or release. Rev 1.2 remains canonical until rev 2.0+ is reviewed and published.

## Mandatory feasibility backlog (all pending unless separate evidence exists)
| Priority | Work | Gate |
|---|---|---|
| P0 | TC-A and isolated alternatives: trusted artifact resolution, exact wrapper/checksum, Kotlin/Compose/KSP matching, SDK/JDK, debug + minified isolated build, lint and dependency graph; full Python registry/regression test on exact checkout | G0/G2/G8; no WP-02 acceptance while core build infeasible |
| P0 | UniversalFS/SafeCore contracts: typed identity, unknown/partial lookup, source-version, retention, conditional mutation, lost ACK, actual provider/FS concurrency and fault injection | G2/G3/G4; destructive path disabled until evidence |
| P0 | Vault threat model, staged authenticated export, rollback uncertainty, portable recovery, nonce/key lifecycle and backup integrity | G3/G4; no production vault/adoption until tested |
| P0 | Archive bounded parser/staging and exact dependency/version security/license; preserve sources and old targets | G3/G4/G8; unsafe variants deferred |
| P1 | Provider-specific cloud/network capabilities, authenticated scope, reset/replay and partial results | G3/G4/G6; no live accounts without authorization |
| P1 | Android profile/grant/storage lifecycle, large-list resource and accessibility prototype | G2/G5/G6; physical tests later, no inferred support |
| P1 | Traceability: every feature and finding to atomic requirement/test, priority, phase, residual risk, candidate acceptance/defer/reject, explicit owner decision register | R-20 rev 2.0+, no invented passes |

## Critical open findings carried forward
| ID | Feature | Research | Description |
|---|---|---|---|
| FIND-001 | FLR-03 | R-05 | Source deletion requires more than matching hash; durability and source identity must be confirmed. |
| FIND-004 | FLR-17 | R-09 | Vault device key loss needs independent tested recovery and nonce/metadata design. |
| FIND-009 | FLR-37 | R-13 | Sync deletion propagation and external concurrent edits require revalidation and mass-deletion guards. |
| FIND-034 | FLR-03 | R-05 | Foreign copy replacement and cross-provider move must preserve old target and source until verified commit. |
| FIND-043 | FLR-03 | R-05 | Nonatomic move failure can leave ambiguous source and target state. |
| FIND-044 | FLR-10 | R-06 | Archive extraction can escape destination or overwrite existing objects through names and links. |
| FIND-053 | FLR-36 | R-13 | Copying the main SQLite database alone may omit committed WAL transactions. |
| FIND-060 | FLR-22 | R-05 | A successful journal transaction does not establish durability of an unrelated file or remote mutation. |
| FIND-064 | FLR-03 | R-05 | Source identity revalidation can race with deletion; target verification can race with external mutation. |
| FIND-068 | FLR-03 | R-05 | A path and open descriptor can refer to different objects after rename/replacement. |
| FIND-091 | FLR-03 | R-05 | Provider descriptor can be nonseekable and write mode need not truncate existing content. |
| FIND-096 | FLR-03 | R-05 | No-replace rename or protocol replay protection does not prove universal transactional move. |
| FIND-104 | FLR-03 | R-08 | HTTP success status can conceal partial or failed remote mutation. |
| FIND-108 | FLR-17 | R-09 | Authenticated ciphertext can be valid yet stale; AEAD alone cannot establish freshness or detect whole-object rollback. |
| FIND-120 | FLR-36 | R-13 | Retention pruning can remove the only recoverable version; sync history is not independent backup. |
| FIND-121 | FLR-37 | R-13 | Mass deletion limits cannot be evaluated from partial listing or stale scope. |
| FIND-131 | FLR-03 | R-18 | Same object can be exposed through different path/provider representations; skip or cancel must not mutate either side. |
| FIND-132 | FLR-37 | R-18 | Incremental directory results cannot authorize recursive completion or deletion. |

## Next synthesis actions
Produce stable REQ/TST IDs, status and traceability for all 56 areas and 138 findings, not just direct source links. Review duplicates/contradictions and negative evidence; rank MUST/SHOULD/COULD/DEFER/REJECT; phase ownership and resource budgets; verify license and scope blockers. Keep 5 resolved planning findings separate from runtime acceptance. Build/toolchain feasibility is currently blocked by environment (no configured Android SDK/Gradle; DNS failure; exact Maven unresolved); host-only tests are not a substitute. Owner original license, distribution/signing, costs, physical device access remain open; no paid infrastructure or release. WP-03 pending, WP-13 after accepted Foundation, WP-04 blocked. Plan rev 2.0+ not yet delivered. Same-agent review only. 

## Synthesis draft
[Rev 2.0 draft](../project/WORK-PLAN-REV2-DRAFT.md), [requirements](../product/requirements.json), [tests](../quality/tests.json), [finding map](../project/finding-traceability.json), [architecture](../project/architecture-draft.json). 250 draft requirements/tests (112 feature slices plus 138 risk controls), all tests not_run. Review granularity, exact fixtures, cross-phase ownership and build evidence before acceptance.

## RUN-001 and artifact preflight handoff
Exact-checkout Python/Node validation succeeded; see [planning CI](../quality/PLANNING-CI.md). Current registers: 351 sources, 138 findings (131 open, 18 critical open, 7 resolved planning). Earlier figures above are the discovery baseline. TC-A [preflight](experiments/TOOLCHAIN-PREFLIGHT.md) configured, execution not observed yet; actual Android build and dependency qualification remain required. All 250 TST records not_run. No change to either replan gate.

## RUN-002 / RUN-003 follow-up
TC-A partial preflight failed solely on missing installed SDK37; five official Maven POM coordinates, JDK21, Build Tools36 and Gradle distribution/wrapper checksums verified as scoped in [RUN-002](experiments/TOOLCHAIN-PREFLIGHT.md). RUN-003 exact planning checkout passed. 353 sources, 138 findings, 131 open, 18 critical. Next isolate SDK package availability/license state and trusted dependency/build feasibility; no product build or adoption. All 250 tests not_run.

## SDK blocker corrected
RUN-009/012 pass: exact SDK37.0 rev2 present, Java17/D8 smoke passed. 361 sources, 139 findings (8 resolved planning, 131 open, 18 critical), 251 REQ/TST. Full AGP/Kotlin/Compose/lint/R8 and trusted dependency graph remain required. No product tests.

## Current intake — RUN-031 / RUN-033
Historical missing-SDK and no-isolated-build statements above superseded by RUN-012/016/018/031. SDK37.0, isolated compile/lint/R8, static native alignment and strict offline replay passed. 381 sources, 143 findings (135 open, 18 critical), 279 REQ/TST, zero product tests run. Seven selected buildscript patches passed isolated experiment; 19 residual OSV coordinates outside reported graphs remain unresolved, not an accepted dependency profile. [Residual origin probe](experiments/RESIDUAL-ORIGIN-PROBE.md) and subsequent class-scope, independent provenance/license and runtime evidence required. Rev 2.0 draft; WP-03/WP-13 pending.

RUN-034 origin result: 37/37 observed SHA-256 matches, no direct Gradle member basename; remaining class-source and independent trust gates open. RUN-035 planning failure due to missing reciprocal source evidence corrected in records; 383 sources, 279 requirements/tests. Exact checkout regression rerun pending. No WP-02 acceptance.

RUN-036 exact planning CI passed (15 Python, 24 Node negative cases). Bounded JVM class-source observation configured in the isolated patched fixture; no adoption, gate change or product tests. 383 sources, 279 REQ/TST.

RUN-038 actual JVM observation identifies one exact residual Guava version loaded during group 2/3, outside reported main graphs. This is stronger evidence of build exposure, not proof of exploitation. Supported patch and task/worker origin, independent artifact trust, license and runtime remain required. RUN-039 free-runner policy check passed; 385 sources, 279 planned tests; no replan acceptance.

FLR-05/06/07 scope refinement: REQ/TST-280..291, 291 proposed requirements/tests, all not_run. RUN-044 planning CI passed on parent; RUN-043 lint experiment in progress at observation. No production coding or WP-02 acceptance.

RUN-043 scoped Lint mitigation success, RUN-045 planning CI success. 389 sources, 291 requirements/tests, no product execution. Vendor declaration comparison pending; UTP/runtime/independent trust and licensing remain open.

RUN-046 partial vendor POM failure recorded; OSV summary serialization defect corrected (old numeric values discarded), missing candidate index check added. RUN-047 planning CI passed; 391 sources, 291 planned tests. No adoption or gate acceptance.

RUN-048 corrected metadata success; 30/32 POM coverage, two absent index versions and both Guava advisory matches confirmed. RUN-049 planning CI success. 393 sources, 291 planned tests; full residual configuration scope trial pending, no adoption or gate acceptance.

FLR-08/09/10 scope refinement: REQ/TST-292..303, 303 proposed requirements/tests, all not_run. RUN-051 planning CI passed on parent; RUN-050 residual scope experiment in progress at observation. No adoption or WP-02 acceptance.

FLR-11/12/13 scope refinement: REQ/TST-304..315, 315 proposed requirements/tests, all not_run. RUN-052 planning CI passed on parent; RUN-050 residual scope experiment in progress at observation. No adoption or WP-02 acceptance.

RUN-050 residual scope success; 18/19 selected, four Lint residuals and UTP selections identified. 395 sources, 315 planned tests. Expanded Lint-only trial pending; no adoption or gate acceptance.

FLR-14/15/16 scope refinement: REQ/TST-316..327, 327 proposed requirements/tests, all not_run. RUN-055 planning CI passed on parent; RUN-054 expanded Lint experiment in progress at observation. No adoption or WP-02 acceptance.

FLR-17/18/19 scope refinement: REQ/TST-328..339, 339 proposed requirements/tests, all not_run. RUN-056 planning CI passed on parent; RUN-054 expanded Lint experiment in progress at observation. No adoption or WP-02 acceptance.

RUN-054 expanded Lint trial passed; 18 residual selections remain in UTP. 397 sources, 339 planned tests. Netty family metadata screen prepared, no further force or WP-02 acceptance.

RUN-058 Netty metadata screening passed; RUN-059 exact planning CI passed. 399 sources, 339 planned tests. Passive UTP selected graph observation prepared, no UTP override or WP-02 acceptance.

FLR-20..25 refinement: REQ/TST-340..363, 363 proposed requirements/tests, all not_run. RUN-061 planning CI passed on parent; RUN-060 UTP graph experiment in progress at observation. No adoption or WP-02 acceptance.

RUN-060 UTP selected graph succeeded; 18 matches remain. 401 sources, 363 planned tests. Two-configuration Netty trial pending; no adoption or WP-02 acceptance.

RUN-063 Netty trial failed before selection (unknown configuration); lazy exact-scope retry prepared. RUN-064 planning CI passed; 403 sources, 363 planned tests. No adoption or WP-02 acceptance.

FLR-26..31 refinement: REQ/TST-364..387, 387 proposed requirements/tests, all not_run. RUN-066 planning CI passed on parent; RUN-065 lazy Netty experiment in progress at observation. No adoption or WP-02 acceptance.

RUN-065 scoped Netty trial passed; six selected UTP matches remain. 405 sources, 387 planned tests. Guava pair scoped trial pending; no adoption or WP-02 acceptance.

FLR-32..37 refinement: REQ/TST-388..411, 411 proposed requirements/tests, all not_run. RUN-069 planning CI passed on parent; RUN-068 Guava trial in progress at observation. No adoption or WP-02 acceptance.

RUN-068 failed exact graph guard despite four observed matches; RUN-065 remains accepted experiment baseline. 407 sources, 411 planned tests. Metadata investigation pending; no WP-02 acceptance.

RUN-071 throttled before metadata observation; bounded same-origin retry prepared. RUN-072 planning CI passed. 409 sources, 411 planned tests, no adoption or WP-02 acceptance.

RUN-073 metadata success, RUN-074 planning CI success. 411 sources, 411 planned tests. Actual candidate incoming-edge evidence pending; strict guard remains, no adoption or WP-02 acceptance.

FLR-38..40 refinement: REQ/TST-412..423, 423 proposed requirements/tests, all not_run. RUN-076 planning CI passed on parent; RUN-075 Guava edge evidence trial in progress at observation. No adoption, privileged device operation or WP-02 acceptance.

RUN-075 candidate edge evidence verified but strict comparator failed; RUN-077 planning CI passed. 413 sources, 423 planned tests. Netty-only baseline edge observation pending, no adoption or WP-02 acceptance.

RUN-078 baseline edge success; RUN-079 planning CI success. 415 sources, 423 planned tests. Exact evidence-bound candidate trial pending; no WP-02 acceptance.

CORE-01..16 refinement: REQ/TST-424..455, 455 proposed requirements/tests, all not_run. Foundation contracts and evidence checks expanded. RUN-081 exact planning CI passed on parent; RUN-080 exact Guava trial in progress at observation. No adoption or WP-02 acceptance.

RUN-080 exact Guava delta trial passed; four UTP advisory matches remain. 417 sources, 455 planned tests. Remaining scope indexed; no dependency adoption or WP-02 acceptance.

RUN-083 planning CI passed; 418 sources, 455 planned tests. Exact listener candidate experiment pending; no WP-02 acceptance.

RUN-084 listener trial passed, zero observed matches in 455 coordinates; RUN-085 planning CI passed. 420 sources, 455 planned tests. Candidate origin/license leads experiment pending; no WP-02 acceptance.

RUN-086 partial origin screen failed after 14 complete observations; RUN-087 planning CI passed. 422 sources, 455 planned tests. Bounded long-field representation retry pending; no WP-02 acceptance.

RUN-088 same-origin candidate consistency passed; RUN-089 planning CI passed. 424 sources, 455 planned tests. Parent POM and filename classification trial pending; no WP-02 acceptance.

RUN-090 parent POM chain screening passed, RUN-091 planning CI passed. 426 sources, 455 planned tests. Actual text candidate investigation pending; no WP-02 acceptance.
