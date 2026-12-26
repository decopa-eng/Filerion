# Master work plan — rev 2.0 DRAFT (2026-12-26)

Not accepted; rev 1.2 remains canonical. WP-02/R-20 in progress, baseline 818d0d88d4b8049cc6de82cff134c44fb37bc50b. Owner directives and brand preserved. 56 areas, 112 feature slices, 138 finding controls, 250 planned tests, 18 explicit critical fault tests. Initial traceability, not complete atomic decomposition or runtime acceptance.

| Area | Priority | Phase | Logical component |
|---|---|---|---|
| FLR-01 File Explorer | MUST | WP-05 | explorer |
| FLR-02 Storage Providers | MUST | WP-04 | storage |
| FLR-03 SafeTransfer | MUST | WP-04 | safecore |
| FLR-04 Task Manager | MUST | WP-04 | tasks |
| FLR-05 Recovery | MUST | WP-04 | safecore |
| FLR-06 SmartSearch | MUST | WP-05 | search |
| FLR-07 Workspace | SHOULD | WP-05 | explorer |
| FLR-08 Batch Operations | SHOULD | WP-06 | tools |
| FLR-09 Collections | SHOULD | WP-05 | explorer |
| FLR-10 Archive Manager | SHOULD | WP-06 | archives |
| FLR-11 Network Explorer | SHOULD | WP-07 | network |
| FLR-12 Network Discovery | SHOULD | WP-07 | network |
| FLR-13 Cloud Manager | SHOULD | WP-09 | cloud |
| FLR-14 Wireless Transfer | COULD | WP-07 | network |
| FLR-15 File Server | COULD | WP-07 | network |
| FLR-16 Remote Streaming | COULD | WP-07 | network |
| FLR-17 Secure Vault | SHOULD | WP-08 | vault |
| FLR-18 Identity & Permissions | MUST | WP-03 | policy |
| FLR-19 Integrity Inspector | SHOULD | WP-06 | tools |
| FLR-20 Privacy Manager | MUST | WP-03 | policy |
| FLR-21 Credential Manager | MUST | WP-03 | policy |
| FLR-22 Operation Journal | MUST | WP-04 | journal |
| FLR-23 Storage Analyzer | SHOULD | WP-06 | search |
| FLR-24 Duplicate Finder | SHOULD | WP-06 | search |
| FLR-25 Similarity Engine | COULD | WP-06 | intelligence |
| FLR-26 Smart Cleaner | SHOULD | WP-06 | tools |
| FLR-27 Cache Manager | MUST | WP-03 | resources |
| FLR-28 Image Viewer | SHOULD | WP-06 | preview |
| FLR-29 Media Player | SHOULD | WP-06 | preview |
| FLR-30 Document Viewer | SHOULD | WP-06 | preview |
| FLR-31 Text & Code Editor | SHOULD | WP-06 | tools |
| FLR-32 Binary Inspector | COULD | WP-10 | expert |
| FLR-33 Database Viewer | COULD | WP-10 | expert |
| FLR-34 Metadata Editor | COULD | WP-06 | tools |
| FLR-35 APK Manager | COULD | WP-10 | expert |
| FLR-36 Backup Engine | SHOULD | WP-08 | backup |
| FLR-37 Sync Engine | SHOULD | WP-09 | sync |
| FLR-38 Automation Engine | COULD | WP-10 | expert |
| FLR-39 Root Explorer | DEFER | WP-10 | expert |
| FLR-40 Git Explorer | COULD | WP-10 | expert |
| CORE-01 Design System | MUST | WP-03 | design |
| CORE-02 Navigation | MUST | WP-03 | navigation |
| CORE-03 Storage Contracts | MUST | WP-03 | contracts |
| CORE-04 Operation Contracts | MUST | WP-03 | contracts |
| CORE-05 Security Policy | MUST | WP-03 | policy |
| CORE-06 Permission Manager | MUST | WP-03 | policy |
| CORE-07 Resource Manager | MUST | WP-03 | resources |
| CORE-08 Task Scheduler | MUST | WP-03 | tasks |
| CORE-09 Database Infrastructure | MUST | WP-03 | journal |
| CORE-10 Settings & Preferences | MUST | WP-03 | settings |
| CORE-11 Logging & Diagnostics | MUST | WP-03 | diagnostics |
| CORE-12 Error Management | MUST | WP-03 | contracts |
| CORE-13 Localization | MUST | WP-03 | design |
| CORE-14 Capability Registry | MUST | WP-03 | contracts |
| CORE-15 Migration Framework | MUST | WP-03 | settings |
| CORE-16 Testing Infrastructure | MUST | WP-03 | quality |

Delivery priorities: {"MUST":27,"SHOULD":18,"COULD":10,"DEFER":1}. Risk controls mandatory for any affected capability including optional/deferred. No feature ID deleted. Deferred: raw USB drivers, unqualified filesystems, NFS/SCP/DLNA, encrypted 7z writing, full Office editing, privileged bridge, generative AI, Android TV, unqualified native codecs. RAR writing not planned. Recommend defer plaintext FTP (previous optional candidate); reject SMB1, silent downgrade, hidden telemetry, arbitrary downloaded code, unauthorized access or automatic destructive AI. Optional OCR, similarity and network server after privacy/resource feasibility. Proposed technical choices only.

25 logical components with acyclic compile DAG in [architecture draft](architecture-draft.json); versioned ports, private state, one mutation authority, no direct UI-to-adapter destructive call. WP-03 defines contracts/test harness, WP-13 reviews actual Foundation, WP-04 and downstream blocked until WP-13 accepted. Work-package DAG unchanged. Cross-phase controls may require earlier planning and later runtime qualification; review exact phase split before acceptance.

P0 exact trusted Android build tuple, full Python validator, provider identity/conditional mutation, vault recovery/threat model and archive bounded parser. Local SDK/Gradle/Maven blocker remains; exact-checkout planning CI passed RUN-001, TC-A preflight RUN-002 completed with missing installed SDK37; other scoped checks passed. No WP-02 acceptance. P1 resource budgets, accessibility, remote/cloud state. 131 open findings (18 critical), 7 resolved planning only; 14 candidates zero adopted. No original license/channel/paid infrastructure/physical-test decision inferred. Use performance/security contracts; no measured product targets. Before canonical rev 2.0+: refine feature slices/overlapping controls, exact fixtures/OS/provider/format, full validator/regressions, provenance and actual build evidence, resolve or block affected scope. No product coding/release; second replan rev 3.0+ still required.

Exact-checkout evidence [RUN-001](../quality/PLANNING-CI.md) closes FIND-062/087 planning only. [TC-A preflight](../research/experiments/TOOLCHAIN-PREFLIGHT.md) is a preliminary artifact/environment check, not a build or dependency acceptance.

RUN-003 repeats exact planning checkout success. TC-A still blocked by missing SDK37 and unverified full dependency/build graph; no silent target/compile SDK downgrade, no final pin or phase acceptance.

## SDK37.0 correction
RUN-009/012 supersede earlier SDK absence inference; exact installed package and direct Java/D8 smoke passed. 251 REQ/TST (112 feature slices, 139 finding controls), FIND-139 resolved_planning; all TST not_run. Full Android plugin compile/lint/R8 and dependency provenance still block acceptance. No silent downgrade or Foundation start.

## Owner runner directive — FIL-DIR-004
Free standard GitHub-hosted runners first, verified zero-cost alternatives only if insufficient; no paid infrastructure or automatic billing. [Runner policy](../quality/FREE-RUNNER-POLICY.md) applies to research and all future phases. Existing authorization and both replan gates unchanged. Current planning evidence: RUN-037 succeeded; JVM class-source experiment in progress. Current 383 sources, 279 REQ/TST, 135 open findings including 18 critical. Historical draft counts above are baseline snapshots; no production tests run.

## Additional scope refinement
REQ/TST-280..291 refine Recovery, SmartSearch and Workspace (four slices each). 291 draft requirements/tests, all not_run; 148 feature slices and 143 finding controls. Explicit failure/partial state, privacy, identity, restore/retention and workspace intent controls. No gate acceptance. Earlier totals are historical.

REQ/TST-292..303 refine Batch Operations, Collections and Archive Manager (four slices each). 303 draft requirements/tests, all not_run; 160 feature slices and 143 finding controls. Conditional rename/recovery, private collection identities, bounded imports, archive verification and password lifecycle. Earlier totals historical; no gate acceptance.

REQ/TST-304..315 refine Network Explorer, Network Discovery and Cloud Manager (four slices each). 315 draft requirements/tests, all not_run; 172 feature slices and 143 finding controls. Peer verification, bounded remote listing and transfer, permission-scoped discovery, account isolation, conditional cloud commit and quota/representation controls. Earlier totals historical; no gate acceptance.

REQ/TST-316..327 refine Wireless Transfer, File Server and Remote Streaming (four slices each). 327 draft requirements/tests, all not_run; 184 feature slices and 143 finding controls. Explicit pairing and session security, bounded server requests, conditional writes, versioned range reads, scoped cache and optional protocol qualification. Earlier totals historical; no gate acceptance.

REQ/TST-328..339 refine Secure Vault, Identity & Permissions and Integrity Inspector (four slices each). 339 draft requirements/tests, all not_run; 196 feature slices and 143 finding controls. Authenticated transactions and portable recovery, bounded plaintext lifecycle, scope/profile authorization, digest evidence and manifest trust, comparison and verified split/merge. Earlier totals historical; no gate acceptance.

REQ/TST-340..363 refine Privacy Manager, Credential Manager, Operation Journal, Storage Analyzer, Duplicate Finder and Similarity Engine (four slices each). 363 draft requirements/tests, all not_run; 220 feature slices and 143 finding controls. Earlier totals historical; no gate acceptance.

REQ/TST-364..387 refine Smart Cleaner, Cache Manager, Image Viewer, Media Player, Document Viewer and Text & Code Editor (four slices each). 387 draft requirements/tests, all not_run; 244 feature slices and 143 finding controls. Earlier totals historical; no gate acceptance.

REQ/TST-388..411 refine Binary Inspector, Database Viewer, Metadata Editor, APK Manager, Backup Engine and Sync Engine (four slices each). 411 draft requirements/tests, all not_run; 268 feature slices and 143 finding controls. Earlier totals historical; no gate acceptance.

REQ/TST-412..423 refine Automation Engine, Root Explorer and Git Explorer (four slices each). 423 draft requirements/tests, all not_run; 280 feature slices and 143 finding controls. Root remains optional and gated by separate authorization/qualification, Git remote operations not admitted. Earlier totals historical; no gate acceptance.

REQ/TST-424..455 refine all 16 CORE areas (two additional slices each), Foundation contract conformance, authority/wiring, bounded resources, typed persistence and evidence controls. 455 draft requirements/tests, all not_run; 312 feature slices, 143 finding controls. All CORE areas now have four slices each; count alone does not prove completeness. Earlier totals historical; both replans and gates remain pending.
