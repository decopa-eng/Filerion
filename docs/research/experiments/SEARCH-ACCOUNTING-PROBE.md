# Search and accounting host probe — 2026-12-26

Research-only, Python 3.13.5, SQLite 3.46.1, Linux 6.18.64, overlayfs. Temporary synthetic fixture. Executed twice with identical output; assertions enabled. SHA-256 of executed code: 730204c517924cd69ba811508912b298a83371bf0486d30e27d3ff150a034534; Git blob a797ed5975cbfa66e65701fc78c2625199d2e043.

Run: `python docs/research/experiments/SEARCH-ACCOUNTING-PROBE.py`.

```json
{"alias_removal_preserves_content": true, "exact_identity_cases": 2, "logical_path_bytes": 8413184, "logical_unique_bytes": 8404992, "paths": 4, "query_cases": 10, "reported_allocated_unique_bytes": 20480, "scope_purge_cases": 1, "sparse_logical_bytes": 8388608, "sparse_reported_allocated_bytes": 4096, "sqlite": "3.46.1", "unique_inodes": 3}
```

The literal parameterized substring query and tailored Turkish keys passed the 10 chosen queries, including quotes, wildcard characters, two-character query and a revoked-scope row excluded from results. Binary comparison retained two distinct normalized-equivalent names; a row was logically removed from the test index. This is not proof of secure erasure, complete Unicode collation, regex safety, platform permission enforcement or large-index performance. Four paths represented three unique inodes; one alias removal left content accessible; sparse 8 MiB logical file reported 4096 allocated bytes. This is not a measurement of actual freed blocks or a universal filesystem property. No Android test, real data, OCR, production code or dependency selection.
