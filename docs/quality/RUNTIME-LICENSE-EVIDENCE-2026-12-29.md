# WP11-C — selected runtime license evidence and distribution preparation

Review date: 2026-12-29 (owner local date). Status: **partial evidence, no distribution clearance**. Same-agent review, not independent legal or publisher verification. Scope is only the two historical runtime coordinates, not the entire toolchain or a newly resolved runtime graph.

## Exact observed binaries

Source [packaged notice comparison](PACKAGED-NOTICE-COMPARISON-BUILD-52404479835.json), CI 52404479835, source `fb419ee5b347891294ff60632006941cb6e40419`. The two historical JAR fingerprints and generated checksum entries match. Neither JAR nor either ephemeral APK contains a matching conventional notice entry in the bounded filename inventory. Both comparisons explicitly report no_source_entries_to_compare. This is not a general absence of license material, nor a passing notice match.

| Coordinate | Observed JAR SHA-256 | License evidence |
| --- | --- | --- |
| org.jetbrains.kotlin:kotlin-stdlib:2.4.20 | `2226de463d309d4a5500a481320b3dea515a6981dcae1def531fbc158884e25f` | Apache-2.0 declaration; exact artifact licensing/notice completeness open |
| org.jetbrains:annotations:13.0 | `ace2a10dc8e2d5fd34925ecac03e4988b2c0f851650c94b8cef49ba1bd111478` | Apache-2.0 declaration; exact artifact licensing/notice completeness open |

## Sources and limitations

- Kotlin v2.4.20 resolved via GitHub to `890ac1d94fdb80eb85f0eeb5be5e4352df987b2f`. Read upstream [license/LICENSE.txt](https://github.com/JetBrains/kotlin/blob/890ac1d94fdb80eb85f0eeb5be5e4352df987b2f/license/LICENSE.txt), blob `d645695673349e3947e8e5ae42332d0ac3164cd7`, Apache License 2.0. Read [license/NOTICE.txt](https://github.com/JetBrains/kotlin/blob/890ac1d94fdb80eb85f0eeb5be5e4352df987b2f/license/NOTICE.txt), blob `80dbbefa483f605b7e69a1458f9f66b277b61988`: explicitly describes compiler distribution, not established as the stdlib notice. Do not relabel it as a stdlib notice. Read [stdlib build configuration](https://github.com/JetBrains/kotlin/blob/890ac1d94fdb80eb85f0eeb5be5e4352df987b2f/libraries/stdlib/build.gradle.kts), blob `4041597e9c8b1aa35efd3a61d760025e715d0741`: identifies stdlib publishing configuration, not proof of complete artifact attribution. [Exact coordinate secondary listing](https://mvnrepository.com/artifact/org.jetbrains.kotlin/kotlin-stdlib/2.4.20) corroborates Apache-2.0.
- JetBrains Annotations 13.0: read [AOSP immutable archived POM](https://android.googlesource.com/platform/prebuilts/tools/+/b7fcb9f48f5bc62f89295f00f8e5e2ed4c675c15/common/m2/repository/org/jetbrains/annotations/13.0/annotations-13.0.pom), blob `ab9b560f5c1ba2a8279640f2c1cb2428e336fa28`. Exact coordinate and Apache 2.0 declaration observed; SCM points to intellij-community, not proven exact source revision. This mirror is evidence of declared terms, not authentication of the actual Maven publisher or JAR. Attempts to read LICENSE at 13.0 and v13.0 refs in JetBrains/java-annotations returned 404; no substitute latest tag asserted. [Exact coordinate secondary listing](https://mvnrepository.com/artifact/org.jetbrains/annotations/13.0) corroborates declaration.
- Direct exact Maven Central POM URL reads for both coordinates and version-specific Central portal pages were unavailable in the web tool. No publisher POM bytes, artifact signature, trust chain or source archive obtained. No assertion that historical hash equality authenticates either publisher.
- [ASF Apache License 2.0](https://www.apache.org/licenses/LICENSE-2.0), section 4, reviewed. For applicable redistributed components provide the license text to recipients; identify modifications when applicable, preserve relevant source attribution when distributing derivative source, and carry applicable upstream NOTICE attribution in an allowed readable location when required. These are technical preparation requirements, not a binding legal opinion or a decision about the project's own license.

## Required next actions (no repeat of empty inventory scans)

1. Acquire and verify exact Maven POM/source artifacts and applicable per-component notices/copyrights, including stdlib-specific material; resolve publisher provenance separately. Record exact digests and version linkage, including any additional terms.
2. Prepare a third-party license/attribution bundle for the intended authorized delivery channel, preserving exact applicable upstream texts. Do not infer that the compiler NOTICE applies to the stdlib, invent copyright years, or treat a URL alone as a delivered license copy. The bundle can be separate from the APK if the applicable terms and intended delivery support it; ensure recipients actually receive it.
3. Reconcile a current selected graph at the distribution gate, including any newly selected artifacts. Toolchain/SDK licensing and publisher/advisory review are separate. Owner's own license/channel/signing decisions TST-119/TST-241 remain open.
4. Verify the exact approved candidate and delivered bundle, then device/physical qualification. No APK retained, no release, account/key creation or distribution authorization.

No application or build harness changed in this pass. Reuse exact successful CI; do not manually rerun the same Android build for this evidence-only update.

## 2026-12-29 follow-up — source-level license preparation

The immutable Kotlin release license inventory adds common/JVM stdlib GWT, Guava, ThreeTenBP and Boost attribution leads. See [prepared license texts and limitations](runtime-license-preparation/README.md). Artifact-level Apache-2.0 declarations must not be interpreted as exhaustive per-file terms. Direct original POM access remains blocked. Prior evidence-only planning run 52405833420 succeeded; no application changes or repeat Android run.

## 2026-12-29 — direct Central artifact evidence

[Exact passive CI evidence](RUNTIME-LICENSE-SOURCES-52408343297.json) resolves the previous direct POM/source retrieval blocker. Both downloaded JARs match historical fingerprints and both POMs declare Apache 2.0. Source archive fingerprints are recorded. The Kotlin MathJVM.kt and UnsignedJVM.kt entries match their exact upstream source blobs; collections/time classes and both facades occur in the observed JAR. Annotations has 16 selected Java sources with Apache and copyright header leads. These observations strengthen the draft source attribution, but do not establish full source audit, independent publisher verification, build equivalence, or exact APK inclusion. The additional Kotlin source-level license leads remain applicable review items despite the POM declaration. No distribution or app license decision. No Android build repeated.

2026-12-29 — WP11-C: planning 52408595732 at 9806b51 passed. The earlier source probe established identity and counted header leads but did not retain exact attribution lines. Reuse existing reviewed free public-main workflow for the next specific gap: fetch only the two previously pinned source archives (exact size/SHA-256 required before parsing), inspect bounded leading Java/Kotlin comments for copyright/SPDX lines and count coverage; separately identify additional marker leads. No POM or binary download, build, execution, extraction, app change, new runner/workflow, test method or upload. Reject unreviewed attribution lines; no complete license audit, source-to-binary equivalence, publisher or distribution clearance. Previous exact probe remains reproducible in its historical commit; current workflow now targets attribution only. CI pending. All 455 product statuses unchanged.
