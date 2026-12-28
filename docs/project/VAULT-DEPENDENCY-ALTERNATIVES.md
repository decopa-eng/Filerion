# WP-08 dependency route decision — 2026-12-28

Status: proposed source-built candidate investigation; not a production adoption or license clearance. No change to FIL-DIR-002 or the current strict publisher signature acceptance.

## Evidence and decision
- Exact Tink Android 1.24.0 candidate passes isolated functional and R8 diagnostics; no product import. The two publisher observations 52230953851 and 52231489453 yield zero strictly accepted binary/source signature pairs. The three retained scoped keys have exact primary fingerprints but the retained keyring armor lacks usable UID certifications for GPG import. Do not repeat these observations or weaken verification. AndroidX historical signatures are cryptographically valid but expired; JSR305 remains unresolved.
- Prefer an independently verifiable, fully certified publisher key or official artifact-specific attestation if available. Do not use unsigned keyserver identity, fake time, or an unreviewed binary.
- If that route is unavailable, evaluate a source-built Tink candidate at exact upstream commit e0367100a393d8d08bdd9a24a3c33d9d3fa1001b rather than replace the maintained streaming AEAD with a homemade construction. Build only on disposable free CI after toolchain and source/dependency review. Do not execute the release/signing targets, use upstream test keys, or publish a package.

## Concrete upstream build leads
- [Pinned BUILD.bazel](https://github.com/tink-crypto/tink-java/blob/e0367100a393d8d08bdd9a24a3c33d9d3fa1001b/BUILD.bazel), blob 07f550d41674cd12fc38324cd48d7f80ac320582: `gen_maven_jar_rules(name = "tink-android")`, shaded protobuf. Inspect macro-generated unsigned binary target before executing; separate release-bundle target requires signing material and is excluded.
- [Pinned streaming BUILD](https://github.com/tink-crypto/tink-java/blob/e0367100a393d8d08bdd9a24a3c33d9d3fa1001b/src/main/java/com/google/crypto/tink/streamingaead/BUILD.bazel), blob 2d15556681a8076ca2367df593c2aeb9890c4ad1: `streaming_aead_config2026-android`. Evaluate actual transitive build closure; do not assume a narrow API excludes licenses or dependencies.
- [Pinned MODULE.bazel](https://github.com/tink-crypto/tink-java/blob/e0367100a393d8d08bdd9a24a3c33d9d3fa1001b/MODULE.bazel), blob 37c19c893559c99d13c296a44169ebf96cfcd8c8: Protobuf 33.6, rules_java 8.16.1, rules_jvm_external 7.0 and additional Bazel modules. `.bazelversion` blob 47da986f86fdaed33e15cdc6431a1abf742e8398 pins 9.1.0.
- Existing published source mapping includes 627 direct Tink matches, 266 generated namespace markers/schema paths, three Android variants and one version template. Source reproduction and all exact transitive notices remain required; source build is not a bypass of copyright or publisher/toolchain security.

## Acceptance and limits
1. Confirm exact unsigned build target and toolchain integrity, transitive source and build artifact pins, license obligations and advisory closure. Reject unresolved executable dependencies and unreviewed remote execution. No secrets, private data, external publishing or paid runner.
2. Only if feasible, build the exact source candidate in isolated CI, record output and graph, test compatible format and targeted Android integration, compare R8 package. No requirement of identical archive timestamps; explain differences rather than claiming bitwise equivalence.
3. Admit only after exact source and distribution obligations and independent verification are complete. If neither route is admissible, keep Vault file crypto gated, retain independent read-only inspection, and proceed with other separable product work. Do not substitute a new custom streaming format. Physical tests remain final-stage.
