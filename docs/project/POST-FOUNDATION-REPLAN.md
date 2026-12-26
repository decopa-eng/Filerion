# WP-13 — Post-Foundation review and replan (G9), rev 3.0

Status: **accepted at bounded planning scope**, 2026-12-27. Reviewer: same development agent, not independent. Prior plan rev 2.0 commit 006e54f1aed0bb16383119afe4e892ef24557d2a. Accepted Foundation source 875e5cddb2d321b95f4df293d0d896347bddfdb0; [exact CI evidence](../quality/FOUNDATION-BUILD-52017265260.json), planning CI 52017265238. Debug APK 2817138 bytes; 30/30 host tests, lint and signature passed, no permissions. G9 does not qualify real files, device behavior, release or dependency adoption.

| Area | Observed vs planned | Decision / verification |
|---|---|---|
| Architecture | Kotlin platform Activity + pure core contracts and checkpoint store in one Gradle app module; logical 25-component DAG retained | Keep simple physical layout until boundary or scaling requires split. WP-04 enforce provider/SafeCore authority; no raw mutation from UI. |
| Correctness | ReadAccess, CopyProgress, ByteBudget and CopyCheckpointStore: 30 host cases; atomic checkpoint replacement and stale revision tests | No actual file effects. Before writes, bind persisted intent to source/destination, validate grants, handle concurrent writers and uncertain publication; qualify actual persistence/fault behavior. Do not reuse checkpoint success as file durability proof. |
| Toolchain/resources | TC-A debug build, exact SDK/Gradle pins, prior scoped OSV screen; APK 2.69 MiB | Keep working tuple; no speculative upgrades. Device PSS/CPU/I/O, release size and native qualification where applicable remain not_run; no invented targets or benchmark claims. |
| UX | Trust Blue and Turkish/English resources, sample navigation; Lint passed | Final approved logo asset integration, TalkBack/RTL, system back and physical UI remain unverified. Sample data not a real provider. |
| Provenance | Original source; test-only JUnit, existing experimental build-tool pins, prior same-origin checks | No optional library adopted. Qualify actual shipped dependencies/notices and publisher trust before release; no further generic research. |
| Risk | 143 findings, 135 open, 18 critical; all critical protocols tied to future feature scope, none WP-03 | Preserve each ID/status and protocol. No destructive UI, root, cloud or vault while prerequisites unresolved. |
| Delivery | 455 planned product tests remain not_run; 30 observed implementation unit tests separately recorded | No fake promotion. Map actual provider tests to exact requirements as implemented; keep implementation evidence distinct from full product qualification. |

## Revision 3.0 execution order
1. WP-04: original bounded read-only provider interface and explicit SAF tree authorization, typed listing/identity/errors, cancellation, no broad permissions. Prioritize actual file visibility. Validate with synthetic provider and host tests; Android grant/device tests explicitly separate. Then staged verified copy and journal reconciliation behind capability-specific safety tests. Never enable move/delete until required critical scenarios pass.
2. WP-05: usable explorer navigation/search and explicit permission flows, first useful read-only APK; destructive UI only once safe mutation contracts qualified. Do not require cloud/archive/vault to browse.
3. Later phases unchanged in DAG; optional/root/expert features deferred until their value and dependencies justify work. Device and release gates remain mandatory before release. Free standard runner only.

Plan rev 3.0 in WORK-PLAN.md supersedes earlier global blockers. No new requirement/test IDs added just to increase totals. Existing feature priorities preserved; first delivery scope read-only. Unresolved license/runtime/device risks assigned to affected capability/release gates, not waived. WP-04 follows this explicit committed acceptance. No independent review claimed. Transition CI pending; no WP-04 source included in this gate commit.
