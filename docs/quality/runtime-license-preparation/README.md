# Runtime license preparation — not a delivery or release clearance

2026-12-29. Scope: selected historical Kotlin stdlib 2.4.20 and Annotations 13.0 development inputs only. This directory is a **draft source-license text collection**, not a complete third-party notices bundle, an application license, a delivered APK, a current resolved graph, or publisher authentication. No project license is assigned. No source code is imported.

## Exact upstream texts

The files below are copied unchanged from the Kotlin v2.4.20 source revision `890ac1d94fdb80eb85f0eeb5be5e4352df987b2f`. Source blob identities are recorded; the three Apache texts are identical and one copy is kept. The version-specific [upstream license inventory](https://github.com/JetBrains/kotlin/blob/890ac1d94fdb80eb85f0eeb5be5e4352df987b2f/license/README.md) has blob `839aea38a8d77d1afdd07376823917ddce25b925`.

| Prepared text | Exact source path(s) | Upstream Git blob |
| --- | --- | --- |
| [Apache-2.0.txt](Apache-2.0.txt) | [license/LICENSE.txt](https://github.com/JetBrains/kotlin/blob/890ac1d94fdb80eb85f0eeb5be5e4352df987b2f/license/LICENSE.txt); [license/third_party/gwt_license.txt](https://github.com/JetBrains/kotlin/blob/890ac1d94fdb80eb85f0eeb5be5e4352df987b2f/license/third_party/gwt_license.txt); [license/third_party/guava_license.txt](https://github.com/JetBrains/kotlin/blob/890ac1d94fdb80eb85f0eeb5be5e4352df987b2f/license/third_party/guava_license.txt) | `d645695673349e3947e8e5ae42332d0ac3164cd7` |
| [BSD-3-Clause-ThreeTenBP.txt](BSD-3-Clause-ThreeTenBP.txt) | [license/third_party/threetenbp_license.txt](https://github.com/JetBrains/kotlin/blob/890ac1d94fdb80eb85f0eeb5be5e4352df987b2f/license/third_party/threetenbp_license.txt) | `bbed3563e938dd26bdc2daeb5f5cccdd0f03eb61` |
| [Boost-1.0.txt](Boost-1.0.txt) | [license/third_party/boost_LICENSE.txt](https://github.com/JetBrains/kotlin/blob/890ac1d94fdb80eb85f0eeb5be5e4352df987b2f/license/third_party/boost_LICENSE.txt) | `127a5bc39ba030c7cb99cc0aedc4f280ffe27310` |

## Attribution and scope leads

The upstream inventory explicitly lists these common/JVM stdlib paths and origins. This is source-level evidence, **not a determination that every listed file survived the actual APK packaging**.

| Source scope | Origin recorded upstream | Terms indicated |
| --- | --- | --- |
| libraries/stdlib/src/kotlin/collections | GWT, Google Inc., 2007–08 | Apache-2.0 |
| libraries/stdlib/src/kotlin/time | Stephen Colebourne and Michael Nascimento Santos, 2007–present | BSD-3-Clause |
| libraries/stdlib/jvm/src/kotlin/util/UnsignedJVM.kt | Guava UnsignedLongs, The Guava Authors, 2011 | Apache-2.0 |
| libraries/stdlib/jvm/src/kotlin/util/MathJVM.kt | Boost special math functions, Eric Ford and Hubert Holin, 2001 | BSL-1.0 |

The inventory separately lists JS, Native, Wasm, compiler and test paths; do not automatically classify them as Android JVM runtime content. The compiler-only NOTICE is not represented here as an stdlib notice. The Apache text is also a preparation copy for the declared Apache-2.0 Annotations 13.0 coordinate, not an authenticated Annotations-specific attribution or license file. The original Maven POMs have since been observed by the targeted CI recorded below. The prior immutable archived POM remains corroborating evidence only.

## Remaining delivery requirements

- Reconcile the exact publisher/source artifacts and any applicable copyright and NOTICE texts (including any additional component-specific terms). Do not invent an Annotations copyright or assume the entire Kotlin repository is packaged. Preserve applicable source attribution and binary-distribution notices. BSD-3-Clause binary redistribution calls for the copyright, conditions and disclaimer in accompanying materials; Boost's object-code exception must be evaluated for the actual delivery, not assumed for source distributions.
- Determine which source components are applicable to the exact selected binaries and final APK, and complete the current graph and toolchain provenance/licensing review. The source-level list above is a conservative lead, not a complete SPDX expression for the exact JAR or APK.
- Assemble and check the final recipient-facing notice package and verify its inclusion in the actual owner-approved delivery channel. No APK or recipient-facing bundle was distributed. Do not confuse a prepared text with evidence that a recipient received it.

See [version-specific evidence](../RUNTIME-LICENSE-EVIDENCE-2026-12-29.md) and [exact CI](../PACKAGED-NOTICE-COMPARISON-BUILD-52404479835.json). TST-119/TST-241, publisher trust, licensing clearance, actual device acceptance and release remain open.

## Exact artifact follow-up

A narrowly scoped [runtime source evidence probe](../../../scripts/probe_runtime_license_sources.py) observes the two exact Central JAR/POM/source triples after historical binary digest verification. The direct POM and source retrieval succeeded (see the next section). No license clearance or source-to-binary equivalence is inferred.

## 2026-12-29 — direct Central artifact evidence

[Exact passive CI evidence](../RUNTIME-LICENSE-SOURCES-52408343297.json) resolves the previous direct POM/source retrieval blocker. Both downloaded JARs match historical fingerprints and both POMs declare Apache 2.0. Source archive fingerprints are recorded. The Kotlin MathJVM.kt and UnsignedJVM.kt entries match their exact upstream source blobs; collections/time classes and both facades occur in the observed JAR. Annotations has 16 selected Java sources with Apache and copyright header leads. These observations strengthen the draft source attribution, but do not establish full source audit, independent publisher verification, build equivalence, or exact APK inclusion. The additional Kotlin source-level license leads remain applicable review items despite the POM declaration. No distribution or app license decision. No Android build repeated.

The existing passive workflow targets the narrower [pinned-source attribution probe](../../../scripts/probe_runtime_attribution.py). The Kotlin-only corrected retry succeeded; no binary or POM re-download was required.

## Annotations 13.0 source attribution (observed partial run)

The exact source archive yielded the following distinct leading copyright lines, covering all 16 observed Java files. These are transcribed without changing the wording; the counts and example paths are in the [partial CI record](../RUNTIME-ATTRIBUTION-PARTIAL-52409640340.json). The overall workflow failed on Kotlin, so this is not a combined successful license audit.

- Copyright 2000-2009 JetBrains s.r.o. (4 files)
- Copyright 2000-2012 JetBrains s.r.o. (4 files)
- Copyright 2000-2013 JetBrains s.r.o. (2 files)
- Copyright 2006 Sascha Weinreuter (6 files)

Kotlin-only bounded prefix retry succeeded: [exact evidence](../RUNTIME-ATTRIBUTION-KOTLIN-52410532458.json). All observed lines and the four pinned upstream origins are consolidated in the [draft third-party notices](DRAFT-THIRD-PARTY-NOTICES.md). This is not release or license clearance.

## Bounded attribution completion

Across both exact archives, 432 Java/Kotlin entries were inspected and 19 distinct copyright lines observed. Kotlin had 10 prefix-only entries and 3 without selected leading lines. Counts of files per copyright line can overlap. The three prepared license texts were rechecked against their upstream Git blob IDs. Further repeated scans are not needed for this draft; full applicability, notice completeness and authorized delivery remain open.
