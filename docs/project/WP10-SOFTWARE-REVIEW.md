# WP-10 Expert tools — bounded software review, 2026-12-28

ACCEPTED only at bounded software scope on exact `485e40389920d4d6fd70edd52a855a072ba6dd9b`: bounded read-only HEX, SQLite main-file header, APK archive layout, selected Git HEAD and metadata-only rule previews; no full binary/database/package/repository editing, signature validation, installer, automation execution, root/ADB, device or release qualification. Same-agent review, not independent assurance. Original feature/requirement/product-test registers are unchanged.

[Exact final Foundation evidence](../quality/EXPERT-BUILD-52268494488.json): 693/693 host tests in 83 reports, zero failures/errors/skips, lint and signed standard debug APK 4218220 bytes, zero permissions; isolated Connect candidate 4218344 bytes, exactly INTERNET and ACCESS_LOCAL_NETWORK. Planning 52268494580 passed. Device runtime and release not run.

| Slice | Verified bounded scope |
|---|---|
| 10-A | HEX prefix 1024 bytes plus truncation probe; read-only scoped SAF, [684 tests](../quality/EXPERT-BUILD-52263995126.json). |
| 10-B | SQLite header 100 bytes, conditional page count, WAL/rollback warnings; no SQL or database consistency claim. [687 tests](../quality/EXPERT-BUILD-52264887739.json). |
| 10-C | APK declared ZIP layout within 32 MiB/512-entry bounds, no manifest payload or signature verification. [689 tests](../quality/EXPERT-BUILD-52265864513.json). |
| 10-D | Explicit selected HEAD file, narrow ASCII branch/detached identifier observation, no ref resolution, Git commands or repository validation. [691 tests](../quality/EXPERT-BUILD-52266715969.json). |
| 10-E | Complete current folder metadata rule preview, 32 files/128 MiB, 160 UTF-16 unit display labels and stale-dialog guard; no mutation authority. [Original 693-test build](../quality/EXPERT-BUILD-52267570504.json) and final build above. |
| 10-F | Exact final Android compile/lint/regression and permission boundary verified. Remaining capabilities and acceptance gates explicitly open. |

## Residual product and qualification gates
- Binary random access, diff, editing; SQLite schema/data inspection, safe snapshot and WAL consistency; APK parsed identity/version/permissions, signer verification, split compatibility and install; Git repository status, history, diff and operations; persisted rules, scheduling and execution; root/ADB access remain unimplemented or gated. No claim of complete expert features.
- Device SAF/picker/dialog behavior, accessibility, runtime, measured resources and security qualification remain open. No new dependency admission, privileged capability, release or distribution.
- WP-11 starts under the unchanged seven-prerequisite DAG; WP-12 remains pending on WP-11. Existing Connect/Vault/cloud production gates remain, not waived by bounded software acceptance. No release until applicable unresolved high/critical risks and owner-only decisions resolved.
