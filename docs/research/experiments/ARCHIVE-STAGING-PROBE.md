# ZIP staging host probe — 2026-12-26

SRC-227, FIND-098/099/101. Original Python stdlib model; run `python docs/research/experiments/ARCHIVE-STAGING-PROBE.py`. Executed twice in Linux, same JSON output. Git blob bd9a6dd30f871dfe66ea8a0d1077e49c070f804a; SHA-256 218302eb48030c1f7a6f20149192f59b11c70c32abb6590a3460a9e4e353eaf6.

```json
{"absolute": "name", "aggregate": "output", "backslash": "name", "cancel": "cancel", "case": "collision", "crc": "badzip", "drive": "name", "duplicate": "collision", "entries": "entries", "output": "output", "parent": "name", "prefix": "collision", "symlink": "type", "truncated": "badzip", "unicode": "collision", "valid": "accepted"}
```

16 distinct cases, 32 executions. Valid input returns six bytes; 15 others rejected with expected classification; fresh stage removed after every case, outside sentinel unchanged. Small ZIP_STORED fixtures only, 128-byte aggregate output threshold. Not a compressed bomb test, parser allocation bound or production safe extractor: ZipFile materializes directory metadata before check, collision check is quadratic, directory entries intentionally rejected in this restricted fixture, target-specific naming and race protection incomplete. No hardlink/TAR, nested archives, passwords, process interruption, disk-full, publication, Android or actual selected library test. Cleanup is normal context-manager exit, not crash recovery. No hostile third-party input or user data. Follow-up: bounded parser worker and real format-specific regressions in WP-02/06/11.
