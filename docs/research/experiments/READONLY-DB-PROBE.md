# Read-only database security probe — 2026-12-26

SRC-285 / FIND-114. Python standard library SQLite 3.46.1 on Linux, disposable temporary database; run `python docs/research/experiments/READONLY-DB-PROBE.py`. Executed twice, identical outputs. Git blob 6639daf1bd406e9df2bfe8a2679ac2fcca0e5502; SHA-256 06d58a39013b79a323372653917f614123fc6a3d716d42a4b07fbd9a1c8b7267.

```json
{"ordinary_read_allowed": true, "original_hash_unchanged": true, "readonly_view_called_function": true, "sqlite": "3.46.1", "untrusted_schema_blocked": true, "write_blocked": true}
```

A harmless application callback was invoked through a fixture view despite mode=ro. Setting trusted_schema=OFF and query_only=ON blocked that view and direct writes while ordinary table read succeeded; original database digest remained identical. Five observations each run, not independent production tests. No real user DB, Android SQLite/Room, arbitrary malicious schema, extensions, parser fuzzing, WAL snapshot, authorization boundary or complete sandbox tested. Do not infer read-only mode or these flags protect against all parser defects. Do not register privileged functions for untrusted inputs; use bounded isolated parser and exact driver-specific negative tests.
