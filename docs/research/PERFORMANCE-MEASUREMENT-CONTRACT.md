# Performance measurement contract — research proposal

SRC-011/109/110/276/289..292/295. No product performance data. Preserve safety/verification in baseline and candidate; faster unsafe path is not comparable.

| Metric | Measurement definition / provisional target for R-20 review |
|---|---|
| Startup | Cold process and warm separate; initial frame vs fully drawn/interactive; physical reference tiers; proposed cold P50 <=1s, P95 <=2s for agreed local home fixture |
| UI | Touch-to-visible response proposed P95 <=100ms; separately frame overrun against actual refresh deadline and scroll jank; not equivalent to frame CPU time |
| Memory | All FILERION processes including isolated workers; controlled idle/peak PSS samples with RSS/USS/swap and memory pressure context; proposed idle <=50 MiB, not comparable across uncontrolled snapshots/devices |
| CPU | Report process CPU seconds / elapsed seconds x100 (one core=100%) and normalized machine share separately; proposed idle <=0.5% one-core equivalent needs measurement feasibility |
| I/O | Sustained verified copy throughput in MiB/s, same volume/provider/fixture/security/durability semantics, cold/warm cache separate; proposed >=85% matched reference, not raw peak disk speed |
| Scale | 100k listing fixture, paged first result and full enumeration measured separately; 100 GiB candidate only on suitable volumes; no OOM/ANR or silent corruption observed |
| Package | Signed per-ABI APK, compressed device download, universal APK/AAB and installed data separately; proposed base <=15 MiB/full <=40 MiB, define exact scope and feasibility at R-20 |
| Power/thermal | Same device, ambient and battery/charging state, network and screen; thermal status/headroom if supported, energy per workload where measurable; no universal temperature conversion |
| Native | Measure JVM baseline before Rust/C/C++ admission; verify each native direct/transitive ELF and APK alignment and actual 4/16 KiB runtime |

Method: release-like nondebuggable benchmark variant, fixed device/OS/API/build commit, compilation/profile state (with/without Baseline Profile separate), dataset seed/hash, permissions, background load, free space and thermal conditions. Compare same-device paired baseline/candidate with randomized order, warmup and sufficient repetitions; provisional >=30 measured iterations for startup, >=100 when feasible for tail confidence, disclose sample count and nearest-rank method; no silent outlier deletion. Keep failures/ANR/OOM separately and include aborted runs in qualification status. For PSS capture at matched workload checkpoints, not high-frequency UI loop; no single uncontrolled snapshot comparison. Use Macrobenchmark for startup/UI, Microbenchmark for isolated routines, traces and platform memory tools; exact library versions pending. CPU idle test proposed five minutes after settling with no active transfers, report sample duration and all related processes. Thermal throttling means record state or repeat under matched conditions, not discard inconvenient result. No emulator claim as physical performance. Device tiers/access and exact limits remain open; G5/G8 require actual measurements. WP-13 reviews Foundation and refines budgets; no optimization result claimed.
