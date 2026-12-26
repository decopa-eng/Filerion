# R-03 — Desktop and adjacent tools, discovery pass 1

Date: 2026-12-26. Status: in progress. Evidence SRC-064..080. Search scope: official tool manuals and upstream repositories for Dolphin, Nautilus, Thunar, Midnight Commander, Double Commander, rclone, rsync, Syncthing, restic, Borg, LocalSend and ADB Explorer. Thunar Debian unstable manual is a substitute, Borg master docs are development documentation; pin stable versions before final comparison. No tool run or benchmark.

| Group | Design lead | Safety condition |
|---|---|---|
| Desktop explorers | Dual panes, selection, typed path/URI, batch rename, configurable command bar, archive VFS and inline viewers | Explicit selection and previews; bound archive traversal |
| Double Commander | Directory diff and operation viewer | No silent synchronization or overwrite; revalidate plan |
| rclone / rsync | Copy vs sync, checksum manifests, partial transfer, dry-run | Remote hash compatibility and source durability; dry-run can become stale |
| Syncthing | Conflict copies and retention | Versioning is not independent backup; avoid cascading deletion |
| restic / Borg | Snapshot browsing, selective restore, integrity checks | Verify staged restore; partial/corrupt output is failure |
| LocalSend | Session negotiation and peer transfer | Discovery is not trusted pairing; scoped tokens |
| ADB Explorer | Desktop debugging workflow | Not a bypass of Android access limits |

New candidate requirements: safe configurable command palette; compare before sync; explicit copy/sync intent; stale-plan invalidation; checksum manifest import/export; independent restore verification; peer identity verification. Map to existing features rather than inflate scope. FIND-037..041. Next: pinned release/source and license review, compare alternatives and record negative evidence. No adoption.

## Pass 2 and discovery exit
See [R-03 closure](closures/R-03.md): added FreeFileSync and Krusader comparison, Double Commander target-tab lead and three pinned license texts. SRC-191..198; FIND-085/086. Research accepted only; no code reuse, benchmark or product acceptance.
