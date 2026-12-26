# SafeCore host filesystem probe — 2026-12-26

SRC-141, FIND-068..070. Research-only, original Python script, disposable temporary directories. Python 3.13.5, Linux 6.18.64, /tmp overlayfs. No Android device or production files. Run `python docs/research/experiments/SAFECORE-FS-PROBE.py` without -O (assertions enabled). Executed final script twice; identical JSON output in both runs. Local script SHA-256: 0ba6102acb9f2b234e69ac668198786a08baadf7314e979b17500a125f83626d.

| Scenario | Observed |
|---|---|
| intent, partial, flushed, verified | abrupt child exit 73; source and intent intact; target absent |
| published, dir_synced | abrupt child exit 73; source and intent intact; target equals payload |
| enospc, eio | injected userspace exception; child exit 1; source intact; target absent |
| conflict | actual link FileExistsError; existing target and source intact |
| normal | exit 0; source intact; target equals payload |
| same_size_mtime_change | changed bytes with unchanged size and restored mtime |
| path_replacement_before_unlink | open descriptor read old object; unlink removed replacement name |
| hardlink_alias | distinct paths same inode |
| target_mutation_after_verification | digest changed after prior verification |

Raw output:
```json
{"conflict": 1, "dir_synced": 73, "eio": 1, "enospc": 1, "flushed": 73, "hardlink_alias": "observed", "intent": 73, "normal": 0, "partial": 73, "path_replacement_before_unlink": "observed", "published": 73, "same_size_mtime_change": "observed", "target_mutation_after_verification": "observed", "verified": 73}
```

14 scenarios per run, 28 scenario executions; not 28 distinct tests. Copy-only demonstration intentionally never removes original, never replays journal, never replaces existing target. It uses same-filesystem hardlink publication, which is not available on all providers or filesystems and aliases the staged inode. This is not a production transfer algorithm, recovery implementation, general no-replace method, memory benchmark or evidence that target stays immutable. Abrupt process exit retains kernel/storage cache; not simulated power loss. ENOSPC/EIO are deliberately raised rather than actual device errors. Deterministic namespace interleaving is not concurrent stress. Fixture source unlink in adversarial observation is only within disposable temp directory. No new dependency. Next: genuine provider contract tests, controlled concurrency, journal reconciliation, cross-filesystem behavior, permission and storage failure, device tests at applicable gate.
