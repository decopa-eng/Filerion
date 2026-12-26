# Master work plan — rev 1.1 (2026-12-26)

Objective: deliver an original premium Android advanced file manager with safety and privacy, measured efficiency and predictable failure behavior. Do not optimize feature count at the expense of usefulness. Canonical tasks: [work-packages.json](work-packages.json). Scope baseline: [features](../product/features.json). Research: [protocol](../research/PROTOCOL.md), [topics](../research/topics.json).

| ID | Phase | Dependency | Exit deliverable |
|---|---|---|---|
| WP-00 | Governance & baseline | none | Indexes, directives, draft inventory, research protocol, initial sources and verified commit |
| WP-01 | Discovery & research | WP-00 | R-01–R-19 and R-21; platform evidence, competitor comparison, library shortlist and gap register |
| WP-02 | Feasibility spikes & research synthesis | WP-01 | Synthetic proof-of-concepts for high-risk claims; R-20; revised plan, feature IDs, dependency DAG, risks and budget; evidence-based technical acceptance; escalate only unresolved owner decisions |
| WP-03 | Foundation | WP-02 accepted | Architecture contracts, security threat model, design tokens/assets, SDK/CI decisions, test harness |
| WP-04 | UniversalFS + SafeCore | WP-03 | Provider contract, journal, fail-closed mutations, fault-injection evidence before destructive UI |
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

## Work cycle (every task)
Inspect HEAD/index/state -> define acceptance -> research/design -> implement or document -> run feasible tests -> review failures and unintended changes -> correct -> rerun -> record evidence and residual risks -> atomic commit -> reread committed result -> next task. For high-risk changes use adversarial scenarios, not just happy paths. Human/independent audit remains separate from same-agent self-review.

## Resource and scope control
Use public evidence and existing authorized tools; no paid runner, credential-dependent integration, physical device operation or publishing without explicit authorization. Candidate experiments use synthetic files, no personal files. Optimize throughout, not only WP-11. Research closure is bounded by topic coverage and evidence saturation, not an impossible guarantee to inspect every repository worldwide.

## Rev 1.1 — plan audit and autonomy (FIL-DIR-002)
- R-21 is a new toolchain/language study, executed before R-20 (IDs are stable, not chronological). Research spikes may run before synthesis using isolated synthetic fixtures. Research close requires a reviewed per-topic evidence/negative-evidence record, a feature coverage matrix and explicit exclusions, not repository count.
- Apply [open-source reuse policy](OPEN-SOURCE-POLICY.md), [technology strategy](TECHNOLOGY-STRATEGY.md), and [research protocol](../research/PROTOCOL.md). Select the best implementation per workload, default to Kotlin/Compose subject to validation, prefer standard libraries and audited upstreams. Do not force native rewrites.
- Maintain decision and dependency registers; verify license at exact revision, transitive dependencies, artifact origin and required notices/source obligations before adoption. Unknown/contradictory license blocks incorporation, not research.
- Include installation/update/rollback, localization, offline failure, malicious inputs, accessibility, OEM variance, user exit/export, and operational support in discovery; explicitly measure filesystem/network rather than assuming language speed.
- At every phase gate: validate IDs and dependency DAG, evidence links, status transitions, security and risk disposition; run executable tests when available, log blocked/not-run separately. Repeat focused review when a new material defect is found. No infinite loop or unverifiable 100% claim.
- WP-02 remains the mandatory full research-driven rev 2.0+ replan; rev 1.1 is a governance correction, not research completion.
