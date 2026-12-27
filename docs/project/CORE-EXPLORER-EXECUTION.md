# WP-05 — Core Explorer execution (2026-12-27)

Dependency: WP-04 bounded software accepted at 8c0ff005de250cf6690e91627fa28b920af7059b; WP-13/G9 unchanged. The descendant picker correction (263 authored tests, CI 52036716998) is not part of this pinned acceptance; latest app source remains pending its own result. Do not broaden or integrate further production navigation changes until that result is reviewed.

Goal: improve everyday browsing and file selection without changing provider or mutation safety contracts. FLR-01 and FLR-02; no feature-register acceptance yet. Keep Trust Blue branding and English/Turkish parity. No new dependency by default.

| Increment | Deliverable | Software acceptance |
|---|---|---|
| 05-A | In-memory tabs, independently retained opaque roots and trails; one active listing | Open/switch/close; no stale result publication; refresh and recheck grant on activation; initial maximum eight tabs |
| 05-B | Snapshot-bound multi-selection and visible count | Toggle, clear, visible-only select-all, inverse/range when useful; no cross-root or stale metadata selection; incomplete coverage clearly labelled |
| 05-C | Breadcrumb/history and natural ordering | Bounded trail, opaque IDs, locale-aware ordering, unknown metadata handled, no name-based path resolution |
| 05-D | Responsive two-panel presentation and keyboard/accessibility | Active-pane isolation, independent navigation, bounded workers and listing storage; host state tests and build/lint; physical/layout qualification later |
| 05-E | Copy UX and regression | Existing verified new-document copy only; explicit per-file effect, no implicit overwrite or copy-delete move; no destructive batch action |
| 05-F | Bounded phase review | Pin latest observed tests/build/lint, no unresolved software safety defect in admitted scope; record device and provider residuals separately |

Decision for initial tab design: tab IDs never reused during activity session; root/trail scoped per tab; only active listing kept, invalidate query epoch and selection on switch/refresh/pause/navigation; validate actual transient grant on worker before listing. Do not persist root grants or paths. Prototype uses opaque synthetic strings, not Android URIs. Maximum eight tabs and 512 loaded rows are initial conservative software limits, subject to usability/resource evidence. Partial listings never imply entire folder selection. A single worker remains the first implementation; do not adopt concurrency just to fill two panes.

Feasibility probe: docs/quality/probes/ExplorerSessionProbe.kt compiled with exact DirectoryListing and FolderTrail blobs, 59/59 assertions passed on local Kotlin/JDK. Evidence docs/quality/EXPLORER-SESSION-LOCAL-20261227.json. Review residual: synthetic model assumes immutable snapshots from existing bounded collector, trusted main-thread calls and no real grant state. Integration must preserve failure results and explicit status messaging; no production claim. First implementation increment 05-A after latest picker CI review; isolate state from Android views, then connect UI. Physical/device tests last, per FIL-DIR-006.
