# Product test evidence triage — 2026-12-28

All 455 stable IDs indexed in [machine cross-reference](PRODUCT-TEST-EVIDENCE-TRIAGE.json). No product status promotion. [696/696 exact build](DEVELOPMENT-BUILD-52289232767.json); 83 reports during CI, individual XML not retained. Selected JUnit bodies inspected on `b3334b23d829bdc82cf94932f12be0471ef89539`.

| Classification | IDs |
|---|---:|
| device_scenario_partial | 12 |
| direct_partial_host | 83 |
| full_scope_feature_gated | 19 |
| unmatched_direct_evidence | 305 |
| physical_measurement | 7 |
| owner_decision | 2 |
| planning_evidence_review | 27 |
| Total | 455 |

Direct partial host = narrow relevant assertions only. Full scope feature gated = documented unimplemented/unadmitted full scenario, not a failure or lack of negative tests. Unmatched does not imply missing functionality or a need for new tests. Phase context is navigation. Physical and owner gates unchanged. All 455 not_run; no new test run or application change.

## Reviewed assertion groups

- **NewDocumentExportTest** — Synthetic nonempty target remains unchanged; corrupt or interrupted publication remains unresolved and cannot be replayed; target fingerprint retained. Residual: Actual SAF identity, conditional mutation, provider durability and source-removal scenarios not established. [Exact source](https://github.com/decopa-eng/Filerion/blob/b3334b23d829bdc82cf94932f12be0471ef89539/app/src/test/java/com/decopa/filerion/core/NewDocumentExportTest.kt).
- **EntryViewTest** — Literal current-listing search, Turkish case, stable opaque identity, sort/filter and snapshot isolation. Residual: No full advanced query, persistent index, provider paging, rendered accessibility or revoke integration. [Exact source](https://github.com/decopa-eng/Filerion/blob/b3334b23d829bdc82cf94932f12be0471ef89539/app/src/test/java/com/decopa/filerion/core/EntryViewTest.kt).
- **DuplicateScanTest** — Exact SHA-256 content grouping, length/progress validation and cancellation with synthetic streams. Residual: No stable external version, hardlink alias or SHA-512 claim, actual provider cancellation, resume or cleanup. [Exact source](https://github.com/decopa-eng/Filerion/blob/b3334b23d829bdc82cf94932f12be0471ef89539/app/src/test/java/com/decopa/filerion/core/DuplicateScanTest.kt).
- **StorageAnalysisTest** — Loaded logical bytes, unknown/partial state, exact sums and bounded ranking on synthetic metadata. Residual: No allocated/free-space or alias reclamation, recursive traversal, provider revoke or cleanup execution. [Exact source](https://github.com/decopa-eng/Filerion/blob/b3334b23d829bdc82cf94932f12be0471ef89539/app/src/test/java/com/decopa/filerion/core/StorageAnalysisTest.kt).
- **PeerReadGrantTest** — One-shot token, bound session/snapshot/peer, replay rejection and stop revocation in host contract. Residual: No production network admission, actual peer pairing/Android routing, full transport or journal acceptance. [Exact source](https://github.com/decopa-eng/Filerion/blob/b3334b23d829bdc82cf94932f12be0471ef89539/app/src/test/java/com/decopa/filerion/core/PeerReadGrantTest.kt).
- **FolderPickerPolicyTest** — Cancelled, denied or invalid picker result cannot admit a new root. Residual: Pure decision; no OS grant or provider execution. [Exact source](https://github.com/decopa-eng/Filerion/blob/b3334b23d829bdc82cf94932f12be0471ef89539/app/src/test/java/com/decopa/filerion/core/FolderPickerPolicyTest.kt).
- **ExplorerSelectionTest** — Exact reference-bound selection, stale snapshot rejection and visible subset inversion. Residual: No range anchor, view callbacks or mutation. [Exact source](https://github.com/decopa-eng/Filerion/blob/b3334b23d829bdc82cf94932f12be0471ef89539/app/src/test/java/com/decopa/filerion/core/ExplorerSelectionTest.kt).
- **ExplorerTabsTest** — Independent in-memory tab contexts, replacement invalidates old tab ID. Residual: No persistent workspace, process recreation or OS grant checks. [Exact source](https://github.com/decopa-eng/Filerion/blob/b3334b23d829bdc82cf94932f12be0471ef89539/app/src/test/java/com/decopa/filerion/core/ExplorerTabsTest.kt).
- **ExplorerPanesTest** — Stale pane observation rejected; 600dp responsive boundary. Residual: No rendered layout, focus, rotation or transfer commit. [Exact source](https://github.com/decopa-eng/Filerion/blob/b3334b23d829bdc82cf94932f12be0471ef89539/app/src/test/java/com/decopa/filerion/core/ExplorerPanesTest.kt).
- **RecoveryInventoryTest** — Protected uncertain/private stages, stale or changed-byte/symlink rejection, interrupted cancellation recovery. Residual: Private workspace only; no external provider trash or durability. [Exact source](https://github.com/decopa-eng/Filerion/blob/b3334b23d829bdc82cf94932f12be0471ef89539/app/src/test/java/com/decopa/filerion/core/RecoveryInventoryTest.kt).
- **StageEvidenceTest** — Atomic evidence persists on host reopen; digest/length, missing/symlink and uncertain publication guards. Residual: No power loss, external provider version or actual resume. [Exact source](https://github.com/decopa-eng/Filerion/blob/b3334b23d829bdc82cf94932f12be0471ef89539/app/src/test/java/com/decopa/filerion/core/StageEvidenceTest.kt).
- **ZipMetadataIndexTest** — Rejects unsafe names/collisions, unsupported methods, encryption, ZIP64, symlinks; preserves receipt-bound metadata bytes. Residual: Classic ZIP metadata only; no extraction or publication. [Exact source](https://github.com/decopa-eng/Filerion/blob/b3334b23d829bdc82cf94932f12be0471ef89539/app/src/test/java/com/decopa/filerion/core/ZipMetadataIndexTest.kt).
- **TextDraftPolicyTest** — Preserves UTF-8 BOM/EOL and original model; rejects malformed input and excess characters. Residual: No other encodings, undo/redo or file writes. [Exact source](https://github.com/decopa-eng/Filerion/blob/b3334b23d829bdc82cf94932f12be0471ef89539/app/src/test/java/com/decopa/filerion/core/TextDraftPolicyTest.kt).
- **DraftExportTest** — Source-name aliases rejected; exact edited staged bytes; cancel does not commit. Residual: No in-place write, provider export or external version proof. [Exact source](https://github.com/decopa-eng/Filerion/blob/b3334b23d829bdc82cf94932f12be0471ef89539/app/src/test/java/com/decopa/filerion/core/DraftExportTest.kt).
- **BatchCopyPolicyTest** — Advisory name conflict, same-authority alias, incomplete destination and budget controls. Residual: No rename execution, reservation or exclusive create. [Exact source](https://github.com/decopa-eng/Filerion/blob/b3334b23d829bdc82cf94932f12be0471ef89539/app/src/test/java/com/decopa/filerion/core/BatchCopyPolicyTest.kt).
