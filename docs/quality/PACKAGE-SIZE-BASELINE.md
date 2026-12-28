# Package size baseline — 2026-12-28

Evidence preparation only, not WP-11 start or acceptance. All entries are existing successful standard signed DEBUG APK observations, zero declared permissions, same recorded TC-A toolchain family. No APK bytes retained by this review; exact hash and source in each linked record. Feature sets differ; the trend does not establish regressions, component attribution, comparable release size, RAM or runtime performance.

| Exact source evidence | APK bytes | MiB | Delta from previous listed point (bytes) | Host tests |
|---|---:|---:|---:|---:|
| [875e5cd](FOUNDATION-BUILD-52017265260.json) | 2817138 | 2.687 | — | 30 |
| [bd3b1b6](CONNECT-BUILD-52247847975.json) | 4043872 | 3.857 | 1226734 | 664 |
| [fa3c789](VAULT-BUILD-52254709151.json) | 4053536 | 3.866 | 9664 | 665 |
| [65aadd9](SYNC-BUILD-52262391889.json) | 4148244 | 3.956 | 94708 | 681 |
| [8238490](EXPERT-BUILD-52266715969.json) | 4202660 | 4.008 | 54416 | 691 |
| [4bd9b7a](EXPERT-BUILD-52267570504.json) | 4217340 | 4.022 | 14680 | 693 |

Foundation-to-latest measured compressed debug package growth: 1400202 bytes (49.70%). Latest isolated Connect debug candidate: 4217460 bytes, distinct application ID, two network permissions, not production distribution or comparable to full optional integration.

## Next useful measurement, after WP-10 acceptance
- First use an isolated same-source, same-toolchain **paired** package build (unminified baseline and R8/resource-shrunk candidate), disposable free runner, no new libraries or permissions. Compare compressed APK total and ZIP categories (DEX/resources/assets/native/other), validate same package/manifest boundaries, successful lint, and signature where an explicitly debug-signed diagnostic variant is used. No upload, installation, release signature, or changes to production build settings. Do not compare a debug baseline against an unrelated release APK and call the difference R8 savings.
- Retain all safety checks. Shrinking may alter reflection, resource lookups, Kotlin metadata and runtime behavior; successful build or host tests alone cannot qualify the optimized APK. Do not adopt candidate until relevant actual runtime verification and admission gates. If no useful benefit or toolchain failure, retain baseline; do not repeat unchanged experiments.
- Actual startup, PSS/CPU, verified transfer throughput, frame pacing, energy and physical 4/16 KiB qualification remain not_run. Follow [measurement contract](../research/PERFORMANCE-MEASUREMENT-CONTRACT.md), use actual device/workload evidence; 512-row listing scope is not 100k enumeration. No fabricated benchmark or speculative native rewrite.

Final WP-10 source [485e403](EXPERT-BUILD-52268494488.json) observed 4218220 bytes (4.023 MiB), +880 bytes from prior point. This is the next paired experiment baseline source, not evidence of shrink savings.
