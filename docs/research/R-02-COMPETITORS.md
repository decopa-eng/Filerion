# R-02 — Android file manager discovery pass 1 (2026-12-26)

Status: in progress. Source descriptions and repository metadata E1; no APK installed or performance measured. Search surface: web, F-Droid catalog, SourceForge, GitHub repository metadata. Queries: Android file manager Fossify Ghost Commander Material Files Amaze source GitHub F-Droid; Ghost Commander Android file manager official source sourceforge dual panel; Fossify File Manager github source license; Twig file manager Android open source dual pane restic github F-Droid; Round Sync rclone Android github file manager; MiXplorer official features file manager solid explorer X-plore official features; Total Commander Android official features file manager. Solid Explorer not resolved by that combined query; dedicated follow-up needed. Deduplicate F-Droid localization/mirrors and vendor repeated listings. Reddit and comments are leads only, not proof.

| Candidate | Documented capabilities / design leads | Evidence | Disposition |
|---|---|---|---|
| Material Files | NIO2 provider architecture; Linux-aware links and permissions | SRC-003; pinned DEP-001 | Inspect source contracts; GPL family |
| Amaze | Archive/database/app tools, analysis, editor | SRC-004/005; pinned DEP-002 | Compare UX and modularity; GPL family |
| Fossify | Minimal interface, storage analysis, favorites | SRC-025/033; DEP-003 | Lightweight benchmark candidate; GPL family |
| Ghost Commander | Dual panels, network plugins, ZIP-as-folder | SRC-026 | SourceForge upstream; exact license and source revision pending |
| Twig | Dual panes, cross-root selection, restic snapshot access, Git, NFS, picker, remote diff | SRC-027/028; DEP-004 | New high-priority research candidate; GPL family |
| Round Sync | rclone remote support, SAF, scheduled tasks | SRC-029; DEP-005 | Compare resource/ABI costs and direct API alternative; GPL family |
| MiXplorer | Configurable actions, tabs, archives | SRC-030 | Vendor claims; no code reuse |
| Total Commander | Configurable commands, group selection, directory history | SRC-031 | Vendor claims; no code reuse |
| X-plore | Hierarchical tree, app manager, PC access | SRC-032 | Vendor claims; no code reuse; prior Git claim remains unverified |

Pinned default branch commits from GitHub REST metadata: Material Files master 93c333960aa897836ba3f215a19d0cb0de494db1; Amaze release/4.0 650d932e4de28b4472e94bcb9aac936b5703c999; Fossify main 80b4f729c806a988db91a154e4dd7707f848e6c0; Twig main bdacb9e2e2316b93f2145bb4a06e2e51b9bc65c5; Round Sync master 7281da71feb68f104fc94993a5187d43ea45f33f. All metadata reports GPL-3.0 family; no exact-file notice audit or adoption. A branch HEAD is not a release version or proof of quality. Keep license constraints in R-17.

New feature candidates for R-20: read-only backup snapshot browsing and selective restore (R-13), unified authorized picker across sources (R-04), cross-source directory diff and explicit metadata-loss report (R-05), saved root/branch selection and configurable command bar (R-14). Compare existing FLR-07/08/36/37/40 rather than inflate count. No claim that restic support, Git worktrees or NFS are required. F-Droid catalog also lists other leads (e.g. Fluffy, XFiles); verify upstream before selecting. Remaining original competitors: Solid Explorer, FX, CX, Files by Google, Samsung My Files, File Manager+, Root Explorer, ZArchiver, MT Manager; investigate primary descriptions and negative evidence, pin licenses and inspect code, then close feature matrix. FIND-006/024/025. No device test; no direct source code copied.

## Pass 2 — remaining competitors and pinned license evidence (2026-12-26)
Queries: Solid Explorer, FX, CX, Samsung My Files, Files by Google Safe folder, File Manager Plus, Root Explorer, ZArchiver and MT Manager features; official Play listings, Google support and developer-channel leads. All 16 initial competitors now have a documented lead, but earlier MiXplorer/X-plore details and MT attribution still require primary recheck. SRC-043..051.

| Candidate | Documented lead | Source | Limitation |
|---|---|---|---|
| Solid Explorer | Indexed search, dual-pane, batch rename, web server, duplicates | SRC-043 | No runtime verification |
| FX | Multi-window, folder usage, cloud/network | SRC-044 | No runtime verification |
| CX | Storage visualization, phone/tablet/TV | SRC-045 | No runtime verification |
| Files by Google | Safe folder limitations; backup/export risk | SRC-046 | Vendor help, not audit |
| Samsung My Files | USB/SD/cloud and pinned shortcuts | SRC-047 | OEM-dependent |
| File Manager+ | New-file category, USB/SD and TV | SRC-048 | Vendor claims |
| Root Explorer | Linux permission/ownership, database, scripts | SRC-049 | Root-specific claims |
| ZArchiver | Archive edit and direct opening | SRC-050 | Format/safety matrix pending |
| MT Manager | APK resource, SQLite and preview | SRC-051 | Developer-channel attribution pending; no source reuse |

Five pinned root license texts inspected (SRC-055..059). Twig pinned additional notice, dependency inventory and settings.gradle.kts inspected (SRC-052..054). GPL-3.0-only stated for whole project; upstream discloses unresolved UnRAR compatibility in full flavor, despite its own exception. Block full-flavor reuse; evaluate libre and exact upstream components separately. Module list is not evidence of dependency isolation. Do not reuse logos/names or assume license can be changed by removing dependencies. Other candidates' exact files, dependencies, security and licensing still open. Store review leads (not verified facts): accidental default editor selection, copy failure, restricted folders and archive organization; design a reset-open-with option and actionable failure recovery. R-02 remains in progress: source-level feature matrix, actual revision-specific behavior and gap review pending. No code copied or adopted.

## Pass 3 — pinned provider architecture inspection
SRC-081..085: examined Material Files foreign copy/move and registry helpers, Twig FileSystem and transfer checkpoints, and Amaze module declarations. Source-level findings inform R-04/R-05; no whole-app failure or license clearance asserted. See [provider safety](R-04-R-05-PROVIDER-SAFETY.md). R-02 still in progress.

## Pass 4 — R-02 discovery exit
[18-product documentary matrix](ANDROID-COMPETITOR-MATRIX.md), [closure](closures/R-02.md). Unknown cells retained, no runtime parity.
