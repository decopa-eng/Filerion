# Guava residual scope isolation — research only

Parent 0b437eb7ecfb2f0883986bdf8ba210504896b629. RUN-038 exact residual Guava 33.4.0-jre class loading (491 events) across combined task and offline groups. RUN-040 planning CI 51993491683 on parent passed 8/8 steps, 15 Python, 24 Node, 8 runner-policy rejected mutations, nine free workflows. FIND-143 stays open.

The [vendor advisory](https://github.com/google/guava/security/advisories/GHSA-xxph-c9ww-hj94) describes unbounded resource allocation during native Java deserialization; class loading is not evidence of attacker-controlled deserialization. No exploit reproduction planned.

Split graph/debug/lint/release/offline-release into separate Gradle invocations; JVM process grouping is the start invocation, not exact task attribution. Use a research-only [DependencyResolutionListener](https://docs.gradle.org/current/javadoc/org/gradle/api/artifacts/DependencyResolutionListener.html) registered in an init script to observe already resolved graphs, including detached configurations if callbacks are emitted. Report selected Guava coordinates, configuration path (sanitized), and direct incoming module edges; do not force unrelated configurations to resolve, change versions, or claim exhaustive worker/plugin coverage. Disable configuration cache for observation only. Positive control: known selected Guava 33.7.2-jre must appear. Preserve existing SDK, advisory, native, runtime graph, strict verification and byte-identical offline replay guards. Existing JVM observation limits apply with five invocation groups; persistent worker activity may cross groups. No raw paths or raw JVM logs published. Actual execution pending.

Prefer supported vendor patch when scope is known; no blanket constraints or global overrides. Independent publisher trust, licenses, runtime, method-level applicability and other residuals still open. No production code or adoption.

RUN-041 [result](GUAVA-SCOPE-RUN-041.json) recorded; next [Lint-scoped mitigation](LINT-GUAVA-PATCH-TRIAL.md). No UTP execution or finding closure.
