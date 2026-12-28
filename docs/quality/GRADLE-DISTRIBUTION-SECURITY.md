# Gradle distribution security disposition — 2026-12-28

Separate from 126-coordinate Maven review. Baseline Gradle 9.5.1 affected by official advisories:
- https://github.com/gradle/gradle/security/advisories/GHSA-xwqc-3h47-hg64 and https://github.com/gradle/gradle/security/advisories/GHSA-mvvg-497x-hmj8: local daemon and worker communication. Disposable hosted single-tenant CI mitigates shared-host exposure, not a binary patch.
- https://github.com/gradle/gradle/security/advisories/GHSA-j5m7-59rp-24f5: repository fallback on TLS failure; no dependency integrity claim based on distribution checksum.
- https://github.com/gradle/gradle/security/advisories/GHSA-586q-8676-p43g: precompiled script plugin accessors; ordinary Kotlin DSL scripts excluded by maintainer. Diagnostic copies only ordinary app/settings/properties and no precompiled build logic.
- https://newsletter.gradle.org/2026/12 reports 13 advisories with OSS fixes through 9.9.4/8.14.9. Individual applicability and residual security remain open.

Free candidate Gradle 9.9.4, independently pinned official binary SHA256 b2e9488498a2495d12f499d55c9a16fc48b1961ef051d384e13276e333de9f9b from https://gradle.org/release-checksums/ and https://docs.gradle.org/9.9.4/release-notes.html. No paid security subscription. KGP 2.4.20 fully supported only through Gradle 9.7.0 per https://kotlinlang.org/docs/whatsnew2420.html. One isolated compatibility diagnostic with unchanged AGP/KGP and exact app source. No production switch; on failure assess actual incompatibility before changing another variable.

Inventory selected actual runner JDK release, modules, Java executable and trust store, plus SDK build tool bytes. Not proof of previous-run identity, publisher or complete binary security. Review observed JDK against https://adoptium.net/news/2026/10/eclipse-temurin-17021-21013-2505-2701-available and https://adoptium.net/en-GB/news/2026/10/temurin-october-2026-emudhra; SDK https://developer.android.com/tools/releases/build-tools. No license acceptance.

Changed-toolchain verification is necessary: reuse canonical 696-test build/lint and isolated Connect manifest/signature checks on disposable copies, replacing exactly three Gradle version literals and checksum pin. No unrelated crypto, size or advisory repeat, no upload, install, release or adoption. Historical baseline retained; release use of affected toolchain blocked pending disposition.
