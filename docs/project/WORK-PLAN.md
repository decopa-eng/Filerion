# Master work plan — rev 3.0 (2026-12-27)

Objective: deliver an original premium Android advanced file manager with safety and privacy, measured efficiency and predictable failure behavior. Do not optimize feature count at the expense of usefulness. Canonical tasks: [work-packages.json](work-packages.json). Scope baseline: [features](../product/features.json). Research: [protocol](../research/PROTOCOL.md), [topics](../research/topics.json).

| ID | Phase | Dependency | Exit deliverable |
|---|---|---|---|
| WP-00 | Governance & baseline | none | Indexes, directives, draft inventory, research protocol, initial sources and verified commit |
| WP-01 | Discovery & research | WP-00 | R-01–R-19 and R-21; platform evidence, competitor comparison, library shortlist and gap register |
| WP-02 | Feasibility spikes & research synthesis | WP-01 | Synthetic proof-of-concepts for high-risk claims; R-20; revised plan, feature IDs, dependency DAG, risks and budget; evidence-based technical acceptance; escalate only unresolved owner decisions |
| WP-03 | Foundation | WP-02 accepted | Architecture contracts, security threat model, design tokens/assets, SDK/CI decisions, test harness |
| WP-13 | Post-Foundation review & mandatory replan | WP-03 accepted | G9; actual Foundation evidence, gaps, updated requirements/risks/budgets/DAG, revised plan rev 3.0+, accepted decision |
| WP-04 | UniversalFS + SafeCore | WP-13 accepted | Provider contract, journal, fail-closed mutations, fault-injection evidence before destructive UI |
| WP-05 | Core Explorer | WP-04 | Read/navigation/search basics, permission flows, tabs/panes, copy/move UX; regression |
| WP-06 | Professional Explorer & DeepScan | WP-05 | Archives, batch tools, preview/edit, exact duplicates, safe analysis/cleanup |
| WP-07 | Connect | WP-04, WP-05 | Network adapters and discovery, transfer/server, authentication, interoperability |
| WP-08 | Vault & data protection | WP-04 | Key lifecycle, portable restore, backup and fault tests |
| WP-09 | Cloud & Sync | WP-07, WP-08 | Provider semantics, OAuth, conflict/deletion protections and restore |
| WP-10 | Expert tools | WP-05, WP-08 | APK/Git/HEX/SQLite/automation/root as approved and feasible |
| WP-11 | Integrated optimization & qualification | all approved implementation WPs | Physical device matrix, security, data integrity, accessibility, migrations, signing and release evidence |
| WP-12 | Maintenance & evolution | WP-11 accepted | Documented update/migration, dependency refresh, regression and renewed research |

## Mandatory post-research replan (WP-02 / R-20)
1. Reconcile all FLR and CORE entries against sourced findings and owner directives; add granular REQ IDs and retain rejected/deferred requirements with rationale.
2. Search independently for omissions, contradictions, platform limits, inaccessible sources, alternatives and failed experiments; repeat targeted search for unresolved critical gaps. Re-evaluate feature value, feasibility, security/data loss, accessibility, APK/RAM/CPU/power, license, maintenance and dependency risk.
3. Rank MUST/SHOULD/COULD/DEFER/REJECT with dependency DAG and risk-based acceptance tests. Separate capability targets from guarantees. Set concrete device/OS/build/workload measurement definitions and baselines. Validate high-risk design via isolated synthetic spikes before adoption.
4. Revise work plan to rev 2.0+, preserve prior revision in Git history and changelog; map research -> findings -> requirements -> decisions -> tests -> phases; list routine technical choices (SDK, package ID, optional integrations) and unresolved owner decisions (original licensing, distribution, costs).
5. Run consistency review and targeted recheck until no unresolved critical planning defect, or document explicit blocker. Publish the technical decision packet and accept routine decisions under FIL-DIR-002 when evidence is sufficient; escalate only unresolved consequential choices. Do not start production coding before research and applicable architecture prerequisites; defer affected scope if blocked. No invented completeness or independent review.

## Mandatory post-Foundation replan (WP-13 / G9)
This is a second, separate gate required by FIL-DIR-003. WP-02/R-20 remains the first research-driven replan. WP-13 follows accepted WP-03 and blocks WP-04 and all downstream implementation, qualification and maintenance. IDs are immutable; WP-13 executes between WP-03 and WP-04, not after WP-12.

Use the [post-Foundation review record](POST-FOUNDATION-REPLAN.md). Pin the accepted Foundation commit and evidence; compare actual module boundaries, contracts, threat model, provider capability assumptions, design assets/accessibility, compatible toolchain/build/test results, dependency provenance, and measured budgets against the WP-02 baseline. Recheck missed needs, failure modes, licensing, reproducibility, migration and resource use; research newly discovered gaps and test realistic alternatives with synthetic fixtures. Fix Foundation defects in WP-03 and revalidate before accepting WP-13. Revise requirements, phase priorities, estimates, risk register, test matrix, dependency graph and plan to rev 3.0+ (or next higher revision); document deltas and rejected/deferred options, preserve stable IDs and approved brand. Record explicit G9 acceptance with reviewed evidence and residual risks, or blocker. Do not bypass a critical architecture/safety prerequisite by deferring it; defer only separable affected features and revalidate dependencies. Routine technical decisions are delegated; unresolved consequential choices follow FIL-DIR-002. Same-agent review is not independent assurance.

## Work cycle (every task)
Inspect HEAD/index/state -> define acceptance -> research/design -> implement or document -> run feasible tests -> review failures and unintended changes -> correct -> rerun -> record evidence and residual risks -> atomic commit -> reread committed result -> next task. For high-risk changes use adversarial scenarios, not just happy paths. Human/independent audit remains separate from same-agent self-review.

## Resource and scope control
Use public evidence and existing authorized tools; FIL-DIR-004 prioritizes free standard GitHub-hosted runners and permits a verified zero-cost fallback only when these are insufficient. No paid infrastructure, automatic billing, credential-dependent integration, physical device operation or publishing outside existing authorization. See [runner policy](../quality/FREE-RUNNER-POLICY.md). Candidate experiments use synthetic files, no personal files. Optimize throughout, not only WP-11. Research closure is bounded by topic coverage and evidence saturation, not an impossible guarantee to inspect every repository worldwide.

## Rev 1.1 — plan audit and autonomy (FIL-DIR-002)
- R-21 is a new toolchain/language study, executed before R-20 (IDs are stable, not chronological). Research spikes may run before synthesis using isolated synthetic fixtures. Research close requires a reviewed per-topic evidence/negative-evidence record, a feature coverage matrix and explicit exclusions, not repository count.
- Apply [open-source reuse policy](OPEN-SOURCE-POLICY.md), [technology strategy](TECHNOLOGY-STRATEGY.md), and [research protocol](../research/PROTOCOL.md). Select the best implementation per workload, default to Kotlin/Compose subject to validation, prefer standard libraries and audited upstreams. Do not force native rewrites.
- Maintain decision and dependency registers; verify license at exact revision, transitive dependencies, artifact origin and required notices/source obligations before adoption. Unknown/contradictory license blocks incorporation, not research.
- Include installation/update/rollback, localization, offline failure, malicious inputs, accessibility, OEM variance, user exit/export, and operational support in discovery; explicitly measure filesystem/network rather than assuming language speed.
- At every phase gate: validate IDs and dependency DAG, evidence links, status transitions, security and risk disposition; run executable tests when available, log blocked/not-run separately. Repeat focused review when a new material defect is found. No infinite loop or unverifiable 100% claim.
- WP-02 remains the mandatory full research-driven rev 2.0+ replan; rev 1.1 is a governance correction, not research completion.

## Rev 1.2 — second mandatory replan (FIL-DIR-003)
- Insert WP-13 immediately after WP-03 and before WP-04; preserve all prior package IDs and WP-02. The machine DAG and acceptance criteria enforce both gates. This is a planning change only; WP-03 and WP-13 are pending.

## Discovery handoff (2026-12-26)
WP-01 accepted for bounded discovery only; R-20/WP-02 started using [synthesis intake](../research/R-20-SYNTHESIS-INTAKE.md). Rev 1.2 retained until full rev 2.0+ synthesis and feasibility review; WP-03 and WP-13 pending. Core Android build feasibility remains open and blocks WP-02 acceptance. No production coding authorized by discovery acceptance.

## Rev 2.0 — bounded research synthesis accepted (FIL-DIR-005)
Previous discovery handoff and global research blockers above are historical. [Decision](RESEARCH-REPLAN-DECISION.md) supersedes them with phase-specific risk disposition. R-20/WP-02 accepted at planning scope; WP-03 pending exact checkout validation. Adopt the area/phase/priority table in [historical rev 2 draft](WORK-PLAN-REV2-DRAFT.md) and machine registries as execution baseline, not product acceptance or first-release promise. Follow [Foundation execution](FOUNDATION-EXECUTION.md). Mandatory WP-13 unchanged. No unqualified dependency, destructive capability or release.

## Rev 3.0 — accepted bounded Foundation and G9
See [review and explicit decision](POST-FOUNDATION-REPLAN.md). WP-03 accepted at pinned source 875e5cddb2d321b95f4df293d0d896347bddfdb0; WP-13 accepted for planning scope. Next WP-04 read-only provider contract/SAF and safe operation implementation, then WP-05 useful explorer. Preserve immutable IDs, DAG, critical fault protocols, existing acceptance controls, and all product test statuses. Defer only separable capability qualification; no destructive UI or release until relevant gates pass. Prefer a small original implementation, no speculative dependency or research cycles. Exact transition CI pending.

### Execution ordering — FIL-DIR-006
Prioritize implementation and available automated tests across the dependency DAG. Record final real-device and field qualification separately from software closure; do not defer safety prerequisites for an affected destructive capability or claim runtime/release acceptance. No change to immutable IDs or prior accepted gates.

## Bounded software acceptance — 2026-12-27

WP-04 accepted at exact source 8c0ff005de250cf6690e91627fa28b920af7059b: 258/258 host JVM tests passed, strict lint, signed debug APK and zero requested manifest permissions. Evidence: docs/quality/UNIVERSALFS-BUILD-52036312361.json. The previously defined 258-test quota gate passed; no need to add new prerequisites for already bounded software. The descendant picker correction (263 authored tests, CI 52036716998) is not part of this pinned acceptance; latest app source remains pending its own result. Do not broaden or integrate further production navigation changes until that result is reviewed.

Acceptance covers scoped read-only SAF enumeration/navigation and preview, explicit new-document copy, bounded verification and private staging/recovery, journal and fail-closed contracts plus host fault tests. The exact source and historical observed results are pinned, not a guarantee of arbitrary provider behavior. No generic overwrite, move, delete, recursive mutation, conditional source deletion, power-loss durability, runtime/device, product-test or release acceptance. The 455 planned product tests are unchanged. Those affected capabilities require their own evidence. This is same-agent review, not independent assurance.

WP-05 is now in_progress for bounded explorer development, with no destructive capability expansion. Initial feasibility probe passed 59/59 host assertions, outside the app and JUnit suite. See docs/project/CORE-EXPLORER-EXECUTION.md.

WP-05 closure review recorded in docs/project/WP05-SOFTWARE-REVIEW.md; bounded acceptance pinned to 314-test CI, WP-06 started. Independently of app production, WP-06 ZIP metadata feasibility probe compiled and ran in Linux/JDK 21 under -Xmx64m, 21/21 checks, exact source blob verified. No decompression or extraction; central envelope only, intentionally not local-header integrity, actual name/path or CRC verification. See docs/project/PROFESSIONAL-EXPLORER-EXECUTION.md and evidence. No application source or JUnit count change, no new dependency, no paid resource. Planning CI 52039927150 passed.

WP-06 bounded software acceptance pinned to be0a3180a5cf904b086ac96a0dc73c8a4cd52b96, CI 52044969519/job 160922287067 387/387 tests, build/lint, signed 3286064-byte APK, zero manifest permissions; planning 52044969473 passed. See docs/project/WP06-SOFTWARE-REVIEW.md and docs/quality/PROFESSIONAL-BUILD-52044969519.json. Deferred capabilities remain explicitly open, no feature or product-test promotion. WP-07 started under unchanged DAG. First 07-A HTTPS origin and portable resource URI contract, ten new JVM tests (397 expected), five additional negative planning cases; no socket/DNS/permission, authentication, remote transport or dependency adoption. See docs/project/CONNECT-EXECUTION.md. New CI required.

WP-07-D: exact feeea07 planning CI 52167506054 succeeded; isolated SMB Android job 161314582074 (run 52167506093 attempt 1) failed at hash-pinned artifact retrieval with HTTP 429 before compilation. No source compilation or runtime result; targeted same-job retry requested, no duplicate planning/gate/server/R8 runs or unverified mirror. WP-07 remains in_progress. Under unchanged DAG and FIL-DIR-006/007, start independent WP-08 while retry runs. 08-A implements bounded JCA small-key wrapping and two focused unit cases (623 expected); no key persistence, vault format admission, dependency adoption, permission change, source deletion or release. See docs/project/VAULT-EXECUTION.md. New app source requires canonical Foundation CI/build/lint and planning. Last observed 621/621 remains historical until new evidence. Android Keystore and physical acceptance deferred; authenticated replay intentionally not claimed prevented.

07-F 2026-12-28. Exact bd3b1b6 Foundation 52247847975/job161571961587 passed 664/664 in 72 reports, lint and signed standard zero-permission APK 4043872 bytes, signed isolated Connect APK 4043976 bytes with exactly INTERNET and ACCESS_LOCAL_NETWORK; planning 52247847988 passed. WP-07 accepted at bounded software scope only; see docs/project/WP07-SOFTWARE-REVIEW.md. Isolated SMB/SFTP/FTPS evidence remains historical candidate scope, no import/adoption or full feature/physical acceptance. Feature and product-test registers unchanged. WP-08 in_progress, WP-09/10 pending, DAG unchanged. Stop repeating Connect tests unless changed behavior warrants them. Evidence-only update, no new code, permission, release, or paid resources. Planning CI validates transition.
