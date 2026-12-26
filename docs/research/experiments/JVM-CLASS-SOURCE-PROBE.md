# JVM class-source probe — research only

Parent af2768c9ccfabe74d5e0f8431e6de63d13fb317b; RUN-031 and RUN-034. FIND-143, REQ/TST-267 remain open/not_run. RUN-036 planning CI passed 8/8 steps, 15 Python and 24 Node rejected mutations.

Extend the already isolated seven-constraint build with JDK21 HotSpot unified class-load logging via inherited JAVA_TOOL_OPTIONS. Separate per-invocation directories (graph, debug/lint/release, strict offline clean release). Observe process-log groups by invocation that started the JVM, not exact task timing: persistent workers may span invocations. No raw traces uploaded, no private data, no production build. Preserve existing selected graph/runtime, OSV, strict offline replay, native and SDK/license guards. The probe records exact SHA-256 residual matches even under renamed JARs, recognizable instrumented/original names, and class namespace families for Guava, Netty, Bouncy Castle, Commons Lang and HttpClient. Non-file/external locations are not proof of absence. Class-event counts are not unique classes or exploitability.

Bound the files, individual logs, unique sources and hashing work; fail on rotation, empty/malformed logs or unexpected existing JVM instrumentation. Paths outside authorized work/SDK/JDK roots are not hashed or printed. Nine synthetic cases specified; actual execution pending. A successful observation is partial: process inheritance and HotSpot coverage are not exhaustive (native tools, shaded classes, transformed bytes, alternative JVMs, unobserved workers and vulnerable methods need separate analysis). Even no exact matches cannot close FIND-143 or establish independent publisher trust, licenses or product runtime. No dependency adoption.

[Trace parser](../../../scripts/probe_jvm_class_sources.py), [isolated build](../../../scripts/probe_patched_build.py), [workflow](../../../.github/workflows/patched-build-trial.yml).

## RUN-038 observed result
[Full record](JVM-CLASS-SOURCE-RUN-038.json). 9 fixtures, 8 JVM logs, 174526 class-load events; exact advisory-matched Guava 33.4.0-jre loaded 491 events in groups 2/3. No specific task or vulnerable method attributed. Other residuals not proven absent. Same strict replay APK digest as RUN-031. FIND-143 remains open; prioritize separate configuration/worker/tool scope and supported mitigation.

RUN-040 planning CI passed. Follow-up [Guava scope isolation](GUAVA-SCOPE-ISOLATION.md) configured, execution pending.
