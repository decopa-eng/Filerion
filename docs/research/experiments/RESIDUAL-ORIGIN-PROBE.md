# Residual artifact scope and origin probe — research only

Baseline f3ec3c8584d634fec0bcbf0d6c304f77f7f9eb7c; [RUN-031](PATCHED-BUILD-RUN-031.json), FIND-143/REQ-267/TST-267. 19 matched coordinates outside reported selected buildscript and release runtime graphs: 18 JAR-bearing, one metadata-only (Guava 33.3.1-jre). Netty 12, Guava 3, Bouncy Castle 2, Commons Lang 1, HttpClient 1. Not proof of non-execution or exploitability.

1. Compare each observed artifact SHA with fresh direct Maven Central retrieval. Match confirms byte consistency, not independent publisher trust. Check direct named JAR membership and byte identity in independently checksum-pinned Gradle 9.5.1 ZIP, without extraction/execution. Absence does not cover shaded or nested classes, SDK tools or dynamic classpaths.
2. Next observe resolvable task/plugin configurations and actual JVM class-source locations in isolated Gradle daemon/compiler/worker during debug/lint/R8/offline replay. Distinguish metadata, downloaded bytes, resolved scope, loaded class and vulnerable method applicability. Missing observation is not exhaustive proof.
3. Prefer compatible official patched tuple, not blind overrides. Independently verify publisher provenance, licenses/NOTICE and runtime before admission.

[Probe](../../../scripts/probe_residual_origins.py) and [workflow](../../../.github/workflows/residual-origin-probe.yml) configured. Nine synthetic cases: exact URL, matching/mismatching/absent member, invalid coordinate/name/hash, duplicate coordinate, traversal member. Actual execution pending. Fixed HTTPS origins, bounded per-file and aggregate download, no downloaded JAR execution, artifact upload, paid infrastructure or release. Fetch failure or mismatch retains blocker; no suppression or dependency adoption.

## RUN-034 — executed
[Result](RESIDUAL-ORIGIN-RUN-034.json) on 26408f68d8768c7b8cbd64f9979d0c0b2ebed141, job 160749714528, success. Nine synthetic cases, 37/37 exact fresh observed SHA-256 matches, 18 JAR artifacts, zero matching direct member basenames in verified distribution; 22,926,803 bytes retrieved. Scope is unchanged: no class-source, shaded/nested, license or independent trust clearance. FIND-143 remains open.

Next observation configured: [JVM class-source probe](JVM-CLASS-SOURCE-PROBE.md). RUN-036 planning regression passed; execution pending.
