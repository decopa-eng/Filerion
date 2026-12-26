# Backup, sync and automation contract — research proposal

SRC-075..078, 191/192/194, 239/241/247, 286..288, 293..295. No backup format or scheduler admitted.

| Area | Conservative contract | Required test |
|---|---|---|
| Backup | Immutable/versioned manifest of scoped objects, representation, verification and completeness; staged publish, previous verified generation retained | Interrupted backup, changed source, unavailable child, low space, corruption, key loss |
| Restore | Preview exact destination and conflict choices; stage/read back verified content; report partial or unsupported metadata explicitly | Wrong key, missing parts, old format, modified target, SQLite WAL, permission loss |
| Retention | Independent backup vs sync history; preview forget/prune with recovery verification and minimum retained generations | Incomplete snapshot, missing repository, prune interruption, expired policy, independent restore |
| Sync | Copy/update default candidate; mirror/two-way require explicit scope and opt-in; compare versions and content with confidence | Concurrent edits, clock skew, stale cursor, tombstone reset, conflict copies, rename ambiguity |
| Deletion guard | No inferred deletions from incomplete listings; exact scope, fresh plan, recovery evidence, conditional mutation and current authorization; both count and fraction cap | 128 Boolean model, unknown facts, zero denominator, mass deletion, moved root, grant revoke; actual provider tests pending |
| Automation | Versioned declarative rules, preview and bounded action set; unique scoped run ID; no arbitrary scripts; conditions and schedules advisory | Duplicate trigger, missed run, DST/time change, reboot, constraints, cancellation, recursion and retry limits |

Avoid last-write-wins on wall clock alone. Distinguish tombstone and confirmed deletion from missing due to scope/offline. Never let automatic sync deletion bypass SafeCore; exceeding a cap pauses for explicit review rather than automatically increasing limit. Retention pruning separate from synchronization and backup success. Use independent recovery destination when feasible; no claim of snapshot consistency for changing external files or app-private data. For database snapshots use supported API when authorized or mark incomplete. WorkManager candidate for deferrable periodic work, UIDT or permitted foreground path for appropriate user-initiated transfer, no precise schedule guarantee. Scope automation to current grants, policy, budget, network and battery, no auto-resume of destructive operation on boot. R-20 sets actual thresholds and format; WP-03/04/08/09/11 qualify. Restic and Syncthing are reference systems only, not dependencies.
