# WP-04 software closure review — 2026-12-27

Reviewed baseline: 30b7d5c1880fa791d233aa8f49996f8912f0c126. Same-agent source and evidence review, not independent assurance.

| Exit element | Observed evidence | Disposition |
|---|---|---|
| Provider contract | SAF root/listing, opaque IDs and grant checks, scoped source validation, destination name and admission policy; CI through 243 host tests | Bounded SAF adapter implemented; generic exclusive creation not admitted |
| Journal | v1/v2/v3 canonical records, forced file contents and atomic replacement, historical digest/target fingerprint, restart reconciliation | Host evidence; device/power-loss durability not claimed |
| Copy to new file | Explicit system create picker, stage and readback, exact URI fingerprint, one-shot session, no blind retry | Code and host tests through 232; provider/UI runtime deferred |
| Recovery | Read-only bounded inventory, user-selected disposal, digest and checkpoint checks, protected uncertain records | 243 host tests; unresolved payloads retained; finite journal/entry capacity remains |
| Fault injection | Size/digest mismatch, source scope failure, cancellation, symlinks, stale snapshots, quota, journal corruption, uncertain publication | Host regression evidence; not equivalent to full product test register |
| Destructive mutation | No move/delete/replace/recursive mutation UI or automatic source removal | Explicitly disabled pending capability-specific evidence |
| Resource control | Bounded stream, workspace and worker; progress/throughput instrumentation | No device speed/RAM/power evidence; new CI pending |

Review defect: export of an already staged object used new-stage quota reservation, unnecessarily requiring three new entries and 512 bytes although only a checkpoint temporary record is created and the existing record grows to v3. Correct the external-publication admission to reserve one entry and 512 bytes total for the two peak journal records, subtracting the already charged existing canonical record. All other retained bytes remain charged and unknown entries rejected. Keep new-stage and private publication accounting unchanged. Four regression tests exercise exact bounds, unexpected entries and real private-stage synthetic export.

Closure decision: WP-04 remains in_progress until cumulative CI is observed and a bounded software acceptance decision is recorded against the machine DAG. Do not require unavailable hardware to close separable software work. Generic overwrite, move, delete and conditional version operations remain excluded from that bounded acceptance; their provider-specific gates stay open. WP-05 should prioritize functional explorer navigation, tabs/panes, selection and copy UX without enabling those operations. No physical acceptance, product test status promotion, release, or independent audit. Existing 455 planned product tests are distinct from the cumulative JVM test count.

Remaining actionable issues: make recovery entries easier to identify without exposing real file paths; plan bounded record retention before the finite journal/entry quota is exhausted; improve picker return behavior and accessibility; measure actual resource use before raising limits. No need to repeat successful host experiments without a concrete regression.

WP-04 quota-review supplemental verification: local Kotlin 1.9.0/JDK 21 compiled the exact Git-blob-verified WorkspaceQuota.kt and executed 1546/1546 checks against synthetic local files, covering every admissible journal size and exact byte/entry boundaries, invalid sizes, unexpected entries and original-stage overflow. Reproducer and evidence: docs/quality/probes/QuotaHarness.kt and docs/quality/QUOTA-LOCAL-20261227.json. Not canonical Android/JUnit or integration evidence. Direct Git checkout DNS unavailable. Main Android CI 52035659630/job160893183242 remained queued at observation; keep candidate on wp04/quota-review to avoid superseding it. No WP-04 acceptance/status promotion yet.
