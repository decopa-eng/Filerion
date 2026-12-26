# Host cloud cursor transaction probe — 2026-12-26

SRC-247, FIND-106. Original Python stdlib SQLite 3.46.1, Linux temporary files, WAL mode and synchronous FULL. Executed twice with identical result. Git blob de742d88368f691ac097bba606924d881e1180bc; SHA-256 67a63513e0326227f13482ae1221c3ca4db146da726506170af200e8a7ce4531.

Run: `python docs/research/experiments/CLOUD-CURSOR-PROBE.py`.

```json
{"phases": {"after_commit": "committed", "after_cursor": "rolled_back", "after_item": "rolled_back", "normal": "committed"}, "scope_isolation_cases": 4, "sqlite": "3.46.1", "stale_page_rejections": 6}
```

Four distinct process scenarios (three abrupt child exits and normal commit), four scope-isolation checks and six stale-page rejections per run. For uncommitted cases, both index and cursor rolled back; after commit both persisted. Replay against old cursor rejected after completion; another scope unchanged. No live cloud data or network. Scope names and page are synthetic; no actual token expiration, deletion, out-of-order network, concurrent writer, permission revoke, power loss, Android SQLite behavior or remote mutation atomicity established. Local transaction only; never infer remote commit from it.
