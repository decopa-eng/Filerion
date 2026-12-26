# R-21 — compatible toolchain second pass (2026-12-26)

Status in progress. SRC-130..136; SRC-007..012 and SRC-011 16 KiB documentation remain applicable. Search surfaces: official Android documentation via public web; queries AGP stable December 2026 compatibility, AGP 9.5/9.6/10 release notes, built-in Kotlin, Android JDK, Compose Kotlin compiler/BOM and 16 KiB page size. Duplicate locale/mirror results excluded. AGP 9.4 and general overview direct opens failed; use search excerpts only. AGP 9.5 documentation has RC references and changing cached release metadata; no exact Maven artifact fetched. No stable-latest claim.

| Component | Documented candidate/constraint | Status |
|---|---|---|
| AGP 9.4.0 | Gradle 9.6.0; JDK 17; max API 37 | documented baseline candidate, not frozen |
| AGP 9.5 | same compatibility table in reviewed notes; experimental backup test | stable exact artifact not verified, not selected |
| AGP 10 | roadmap; migration to new public DSL/Variant API | no release confirmation, not selected |
| Kotlin | AGP 9 built-in Kotlin; exact KGP version and compiler pairing to resolve | default architecture candidate |
| Compose | compiler plugin matches Kotlin; BOM covers library versions, not compiler | exact stable BOM and compiler tuple open |
| SDK | Compose 1.12+ requires compileSdk 37/AGP 9 per documentation | target/min SDK separate, no freeze |
| NDK | AGP 9.4 default 28.2.13676358; r28+ alignment guidance | only if native justified; test all transitive .so |
| JDK | runtime minimum 17; explicit Gradle JVM/toolchain | candidate; no build |
| Rust/C++/Java | Rust or modern C++ only for measured advantage/required native capability; Java interop | no versions selected, no benchmark |

Use public supported APIs and configuration-cache-compatible build logic from start. Avoid dynamic versions, alpha overrides and undocumented coupling. Next: verify stable Google Maven/Gradle/Kotlin/KSP/Compose artifacts, checksum and dependency metadata, Rust/NDK compatibility, alternative workload benchmarks; run synthetic compile only at authorized spike stage. No implementation dependency adoption, SDK install, runner or build. FIND-067 remains open.
