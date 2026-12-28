# WP-11 — remaining qualification and release boundaries, 2026-12-28

Status: **in progress; no phase acceptance, release or product-test promotion**. Same-agent evidence review. Application source `b3334b23d829bdc82cf94932f12be0471ef89539`; current graph probe `2756e57df8ab1e4cf18c983a0b16ca9f6e375df6`. The accepted work-package scopes are not the complete proposed product.

## Verified software evidence

- [Final standard Android build](../quality/QUALIFICATION-BUILD-52274602448.json): 696/696 host tests, 83 reports, no failures/errors/skips, lint, signed 4,218,432-byte debug APK, zero declared permissions. Isolated Connect candidate has only INTERNET and ACCESS_LOCAL_NETWORK; not the standard application.
- [Runtime graph](../quality/STANDARD-RUNTIME-52276982708.json): two resolved artifacts, exact previous graph and independently retrieved JAR hashes/lengths, 0/2 OSV coordinate matches.
- [Build/test graphs](../quality/STANDARD-BUILD-52282668084.json): 111 buildscript, 68 lint, 4 test-runtime Maven coordinates; 126 unique across all scopes, 124 fresh OSV queries + two same-day runtime observations, no matched coordinates. Full nodes/edges retained. Does not establish complete execution classpaths, actual bundled binaries, distribution/JDK/SDK advisories, provenance or licensing clearance.
- [Paired package measurement](../quality/STANDARD-PACKAGE-52271444858.json): 4,218,220 to 887,207 bytes on prior exact source 485e403; 78.97% measured size decrease, diagnostic not adopted. Current source differs; no equivalence, runtime or RAM/CPU claim.
- [Recovery review](WP04-SOFTWARE-REVIEW.md), [Vault review](WP08-SOFTWARE-REVIEW.md), [Sync review](WP09-SOFTWARE-REVIEW.md) and [Expert review](WP10-SOFTWARE-REVIEW.md): bounded software and host evidence only, not product release gates.

## Critical open findings: 18/18 retained

| Area | Critical IDs | Current safety boundary |
|---|---|---|
| Generic overwrite/move/delete, remote mutation, alias/descriptor races | FIND-001, FIND-034, FIND-043, FIND-064, FIND-068, FIND-091, FIND-096, FIND-104, FIND-131 | Keep generic destructive capability disabled. Explicit new-document export only within verified staging and provider contract; no universal atomicity or crash durability claim. |
| Vault recovery and rollback | FIND-004, FIND-108 | Production Vault remains gated; isolated crypto/restore evidence is not device Keystore, provider format admission or freshness evidence. |
| Cloud sync removal and incomplete coverage | FIND-009, FIND-121, FIND-132 | Keep executor, deletion and scheduling disabled. Offline preview and retained unknown rows only. |
| Archive extraction | FIND-044 | Retain scoped bounded staging policy; never treat metadata-only inspection as extraction safety or authorize overwrite. |
| SQLite snapshot and backup retention | FIND-053, FIND-120 | Header inspection only for SQLite; no live snapshot consistency claim or automatic deletion of last recoverable backup. |
| Journal and durability | FIND-060 | Retain uncertain checkpoints and require explicit review; host atomic record and digest evidence is not external provider durability. |

Machine registers remain authoritative: 143 findings, 135 open and 8 resolved_planning; all 18 critical open. No invented resolution. The 455 proposed product test IDs remain not_run; the 696 observed JVM tests are different evidence. Some proposed capabilities are not implemented; do not run their physical tests or mark them passed for a narrower build.

## Remaining execution order

| Gate | Required minimum evidence | Current disposition |
|---|---|---|
| 11-C toolchain and distribution inputs | Actual selected build/tool binaries and their applicable advisories; independently trusted artifact provenance and license/notice inventory for intended distribution, no trust-on-first-use claim | Maven scope scan complete; Gradle distribution/JDK/SDK advisories and publisher/license clearance open. Do not repeat same-day Maven scan without change. |
| 11-D standard device qualification | Exact signed candidate and device/API identity. Use synthetic files and explicit authorized folder only. Verify launch/navigation/search and permission revoke, scoped reads/previews, explicit new-document export/readback/cancel and recovery on actual provider, UI back/rotation, EN/TR and TalkBack/large font/RTL as applicable. Retain failures and exact fixture identities. | Not run; actual device access and test APK delivery path not yet established. No destructive operations or real user data. |
| 11-D optimization qualification | Compare same-source standard vs shrink candidate only on actual matched device/workload; startup and UI, PSS, CPU, verified I/O and relevant power measurements per [contract](../research/PERFORMANCE-MEASUREMENT-CONTRACT.md). Do not use 100k directory target as if current 512-entry cap were full enumeration. | Not run. R8 unadopted; defer native/optional-provider tests until relevant capability exists. |
| 11-E owner distribution decisions | TST-119/REQ-119 and TST-241/REQ-241: original license, intended channel, signing custody/continuity, applicable registration, reproducibility/notice and authorized costs/device access. | Both not_run; owner decisions remain open, no account or key creation. |
| 11-F integrated review | Exact updated software evidence and actual relevant physical/release evidence or explicit blocker; preserve affected feature risk gates. | WP-11 in_progress. WP-12 depends on WP-11; no bypass. |

No additional full host suite or duplicate APK size experiment is needed for this evidence-only review. Next useful software work: targeted release-input/provenance and tool-binary evidence, then establish reproducible exact candidate delivery and owner-approved device test path. Do not publish APK or change distribution decisions by inference.

11-C 2026-12-28. Official Gradle distribution advisories reviewed separately from clean 126 Maven coordinates. Baseline 9.5.1 affected; free OSS 9.9.4 pinned from official checksum, outside KGP 2.4.20 documented full support through 9.7.0. See docs/quality/GRADLE-DISTRIBUTION-SECURITY.md. Add isolated changed-toolchain diagnostic on exact b3334b2 source with unchanged AGP/KGP, copied canonical harness (three version literals verified), existing 696 tests and Connect boundary; observe actual JDK and SDK tool inputs. 40th reviewed free public-main read-only Ubuntu workflow, 20-minute cap. No production source/pin/dependency/permission change, no upload/install/release. Exact candidate CI pending. No unrelated experiments or unchanged baseline repeat. If failure, diagnose actual incompatibility before any further upgrade. No JDK/SDK clearance or toolchain adoption yet.
