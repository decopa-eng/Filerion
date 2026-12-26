# JVM digest fixture — 2026-12-26

SRC-349; FIND-138. Linux x86_64, OpenJDK/javac 21.0.12.1, kotlinc-jvm 1.9.0. Compiled both original fixtures to JVM17 class files in a disposable temporary directory. Actual script `python docs/research/experiments/JVM-HASH-PROBE.py` executed once, two reversed process orders Java→Kotlin and Kotlin→Java, three chunk sizes, 3 warmup + 5 measured calls per size per process. Independent Python hashlib reference: 0ff4d6c068be24637e84ea9f481c3c29f7afcdef1e06e1f40a68e5de85dcbb5b. All 96 hashes match. 60 measured samples, 36 warmups; raw results in [JSON](JVM-HASH-PROBE-RESULT.json). Script Git blob ae3aff0daf405afefeffb70be74b994eeb036d5e, SHA-256 d306813aa9e0f9d43166565d2678b67152dc8fd33c93ea067d79e8a06ceacb0a.

| Process order | Language | Chunk (KiB) | Median ms |
|---|---|---:|---:|
| A | java | 4 | 5.961 |
| A | java | 64 | 6.493 |
| A | java | 256 | 7.048 |
| A | kotlin | 4 | 5.373 |
| A | kotlin | 64 | 6.459 |
| A | kotlin | 256 | 6.454 |
| B | kotlin | 4 | 6.103 |
| B | kotlin | 64 | 8.233 |
| B | kotlin | 256 | 6.932 |
| B | java | 4 | 7.624 |
| B | java | 64 | 6.153 |
| B | java | 256 | 8.276 |

Both use the same JCA SHA-256 engine on the same deterministic 8 MiB byte array. Timer includes digest instance construction, updates and digest finalization; excludes data allocation and hex rendering. Timing varied materially; no controlled thermal/CPU affinity/GC measurements; only five timed samples per cell per process, no P95 inference. No file I/O, Android API/ART, compiler candidate 2.4/2.5, Gradle, JNI/native, memory or energy test. No claim of language or chunk superiority. Keep JVM implementation candidate and measure actual workloads on Android under the existing performance contract; Java interoperability, native Rust/C/C++ admission only after demonstrated benefit or necessary capability. Host HexFormat is a fixture helper, not an Android API compatibility claim.
