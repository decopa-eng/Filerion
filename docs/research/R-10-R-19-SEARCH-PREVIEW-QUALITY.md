# R-10..R-15 / R-18 / R-19 — discovery pass 1

Date: 2026-12-26. SRC-101..117, FIND-050..058. Initial documentary evidence; all eight topics in progress, none accepted.

## Search log and negative evidence
Surface: public web search, official Android and SQLite docs, Tesseract documentation, historical GitHub issue snippets. Search queries: "SQLite FTS5 unicode61 tokenizer trigram unicode case folding Turkish official SQLite"; "Android MediaStore generation version incremental scan official Android"; "Android FileObserver events stop watching garbage collection official Android"; "Android PdfRenderer untrusted PDF isolated process seekable file descriptor official Android"; "Android BitmapFactory inSampleSize large bitmaps memory official Android"; "Android accessibility Compose semantics automated accessibility checks large screens adaptive layouts official"; "Android macrobenchmark baseline profiles compilation modes physical device official"; "Android ML Kit text recognition v2 bundled unbundled size offline official"; "site:developer.android.com PackageInstaller Session multi package user action install Android"; "site:developer.android.com Android app backup Auto Backup exclude sensitive data device transfer"; "site:sqlite.org wal file persistent state database copy"; "site:github.com/MaterialFiles issue data loss move files Android file manager". Direct official pages for MediaStore, FileObserver, adaptive UI, accessibility testing, Baseline Profiles, SQLite backup and Tesseract language data opened. SQLite mirrors deduplicated; moving branch source excerpts not counted as pinned evidence. Auto Backup query yielded no useful retained source in this batch; dedicated research still needed. No actual data-loss incident established by issue results; two historical reports are regression leads only.

## R-10 / R-19 — index and optional intelligence
Maintain raw provider identity separate from normalized query keys; exact filename lookup, Turkish locale-aware query and approximate search are different contracts. Host experiment [SQLite probe](experiments/SQLITE-FTS-PROBE.md) demonstrates Unicode61/trigram limitations, not Android compatibility. Scope index by profile, volume, grant, provider/version and visibility; reconcile removals and permission changes, expire unauthorized metadata and thumbnails, never claim completeness without scope. Use watchers as hints and rescan after invalidation. Duplicate candidates require content verification and source revalidation before deletion; hardlink and allocated-size accounting remains open. OCR leads: ML Kit bundled/unbundled and Tesseract fast/best; compare Turkish/English recognition, actual package/model bytes, PSS, energy, latency, offline availability, exact license/provenance. No model selected, no automatic deletion from OCR or similarity.

## R-11 / R-13 — previews and backup
PDF on untrusted input: isolated worker, scoped descriptors, bounded seekable staging, page and memory ceilings, cancellation/cleanup. Decode thumbnails at target pixel size; prevent decompression/resource spikes. SQLite WAL may contain committed state not in main file; raw database copy cannot be universally called consistent. Prefer supported snapshot mechanisms where authorized; otherwise report uncertainty and preserve original, use read-only staged inspection. Document, media and editor alternatives, metadata loss, snapshot orchestration, retention and automation remain open.

## R-12 / R-18 — developer tools and failure research
PackageInstaller sessions support split sets but enforce compatible package/version/signature and may require user action. Show pending approval, failure and success distinctly. No OS restrictions bypass, root actions or install attempted. Historical Material Files issues 1062 and 892 suggest multi-profile and restricted-folder test cases, not confirmed defects or current access advice. Next: official APK signature/visibility, Shizuku/ADB and Git candidates, pinned upstream issue resolutions, advisories, upgrade and uninstall paths.

## R-14 / R-15 — adaptive UX and measurement
Adaptive layout by window class/posture/font scale; preserve selection on resize, explicit pane identity, keyboard navigation and screen reader semantics. Automated checks supplement actual assistive-service tests. Measure release-like builds with cold/warm startup, scroll, indexing, copy, archive/preview and background workloads, compilation/profile state, physical device tier, thermal/battery/storage conditions, raw samples and percentiles. Baseline Profiles candidate, not guaranteed speedup; no numeric production target claimed. Compare Compose and alternatives during R-21. Brand unchanged.

Next: second passes, complete candidate/version/license matrices and unresolved test plans; R-20 only after discovery exits. No production code, imported dependency or Android runtime result.

## R-10 second pass and discovery exit
See [R-10 closure](closures/R-10.md) and [host search/accounting probe](experiments/SEARCH-ACCOUNTING-PROBE.md). Research accepted only for R-10; all other topics in this initial record remain open. No Android implementation or artifact approval.

## R-14 second pass
See [R-14 closure](closures/R-14.md), [contrast probe](experiments/PALETTE-CONTRAST.md) and [cross-cutting gap pass](CROSS-CUTTING-CONTRACTS.md). Research acceptance only. R-11 metadata and FLR-16 streaming, settings and contract findings remain open.

## R-11/R-12 discovery exits
SRC-269..285, FIND-114..119, [preview/developer matrix](PREVIEW-DEVELOPER-MATRIX.md), [SQLite probe](experiments/READONLY-DB-PROBE.md). Research accepted only; R-11/R-12 implementation and exact dependencies remain open.

## R-13/R-15 discovery exits
SRC-286..295, FIND-120..124; [backup contract](BACKUP-SYNC-AUTOMATION-CONTRACT.md), [performance contract](PERFORMANCE-MEASUREMENT-CONTRACT.md), [host model](experiments/SYNC-METRIC-PROBE.md). Research only, runtime and exact toolchain open.

## R-19 discovery exit
[Local intelligence contract](LOCAL-INTELLIGENCE-CONTRACT.md), [closure](closures/R-19.md), [admission model](experiments/MODEL-ADMISSION-PROBE.md). Optional OCR only after privacy/resource verification; no inference.
