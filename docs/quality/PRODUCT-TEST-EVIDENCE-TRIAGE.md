# Product test evidence triage — 2026-12-28

All 455 stable IDs are individually indexed in [machine cross-reference](PRODUCT-TEST-EVIDENCE-TRIAGE.json). None is promoted to passed. The 696/696 canonical Gradle 9.9.4 host test result in [exact evidence](DEVELOPMENT-BUILD-52289232767.json) is aggregate: 83 reports existed during CI but individual XML files were not retained. Selected actual test assertions were inspected at pinned app source `b3334b23d829bdc82cf94932f12be0471ef89539`. No fabricated per-method execution claims.

| Classification | IDs |
|---|---:|
| device_scenario_partial | 21 |
| unmatched_direct_evidence | 357 |
| direct_partial_host | 41 |
| physical_measurement | 7 |
| owner_decision | 2 |
| planning_evidence_review | 27 |
| Total | 455 |

- Direct partial host means at least one narrow relevant assertion exists, not full product coverage. The five reviewed groups contain exact source paths/blob hashes and method names with limitations. Device scenario links are partial and can overlap host references. The classification column is exclusive.
- Planning and physical/owner categories indicate next evidence route, not pass/fail. Unmatched direct evidence is explicitly not proof of a missing implementation or missing test: review those individual requirements against source before creating any test. Phase-context links are navigation only.
- No new host suite, device run, dependency or product scope change. Preserve exact original 455 planned test IDs and their not_run state. Do not run unimplemented destructive/provider features. Continue remaining exact assertion-level matching by feature and high-risk scope; reuse verified tests and only add tests for actual gaps.

## Direct reviewed groups

- **NewDocumentExportTest** — Synthetic nonempty target remains unchanged; corrupt or interrupted publication remains unresolved and cannot be replayed; target fingerprint retained. Residual: Actual SAF identity, conditional mutation, provider durability and source-removal scenarios not established. [Exact source](https://github.com/decopa-eng/Filerion/blob/b3334b23d829bdc82cf94932f12be0471ef89539/app/src/test/java/com/decopa/filerion/core/NewDocumentExportTest.kt).
- **EntryViewTest** — Literal current-listing search, Turkish case, stable opaque identity, sort/filter and snapshot isolation. Residual: No full advanced query, persistent index, provider paging, rendered accessibility or revoke integration. [Exact source](https://github.com/decopa-eng/Filerion/blob/b3334b23d829bdc82cf94932f12be0471ef89539/app/src/test/java/com/decopa/filerion/core/EntryViewTest.kt).
- **DuplicateScanTest** — Exact SHA-256 content grouping, length/progress validation and cancellation with synthetic streams. Residual: No stable external version, hardlink alias or SHA-512 claim, actual provider cancellation, resume or cleanup. [Exact source](https://github.com/decopa-eng/Filerion/blob/b3334b23d829bdc82cf94932f12be0471ef89539/app/src/test/java/com/decopa/filerion/core/DuplicateScanTest.kt).
- **StorageAnalysisTest** — Loaded logical bytes, unknown/partial state, exact sums and bounded ranking on synthetic metadata. Residual: No allocated/free-space or alias reclamation, recursive traversal, provider revoke or cleanup execution. [Exact source](https://github.com/decopa-eng/Filerion/blob/b3334b23d829bdc82cf94932f12be0471ef89539/app/src/test/java/com/decopa/filerion/core/StorageAnalysisTest.kt).
- **PeerReadGrantTest** — One-shot token, bound session/snapshot/peer, replay rejection and stop revocation in host contract. Residual: No production network admission, actual peer pairing/Android routing, full transport or journal acceptance. [Exact source](https://github.com/decopa-eng/Filerion/blob/b3334b23d829bdc82cf94932f12be0471ef89539/app/src/test/java/com/decopa/filerion/core/PeerReadGrantTest.kt).
