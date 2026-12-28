# WP-10 Expert tools — execution record

Status: in_progress. Accepted WP-05 and WP-08 prerequisites. [Preview/developer matrix](../research/PREVIEW-DEVELOPER-MATRIX.md), [R-12](../research/closures/R-12.md). Follow FIL-DIR-005/006/007. No production privileged access, installer or external code authority.

| Slice | Scope |
|---|---|
| 10-A | Binary inspection: bounded read-only prefix first; range/diff/edit only after safe version/stage contract. |
| 10-B | SQLite inspection: bounded header and snapshot safety; no untrusted SQL or live WAL copy claim. |
| 10-C | APK read-only metadata and signer/split evidence; no silent install or visibility expansion. |
| 10-D | Local Git bounded inspection; no hooks, filters, commands, credentials or unadmitted libraries. |
| 10-E | Explicit dry-run automation policy and quotas; no root/ADB escalation or background mutation. |
| 10-F | Bounded software review and residual capability/admission/device gates. |


09-F / 10-A 2026-12-28. Exact cba7687 Foundation 52261616480/job161616679629 and 65aadd9 Foundation 52262391889/job161619694718 both passed 681/681 in 78 reports, lint, signed standard zero-permission APKs and isolated Connect candidates, planning passed. Accept WP-09 only at bounded software scope on 65aadd9, see docs/project/WP09-SOFTWARE-REVIEW.md; live provider, execution, deletion/restore and device gates remain. Start WP-10 under existing WP-05/08 edges; no change to product registers. Add explicit read-only HEX inspector via existing file properties and scoped SAF preview/epoch checks. Bounded prefix 1024 bytes plus one truncation probe, 16-byte rows, unsigned uppercase hex/ASCII printable only, reusable bounded buffer wiped, no path traversal, random seek, writes or full-file version claim. Existing worker, EN/TR, horizontal scroll/monospace. Three focused host regressions cover format, bounds/eligibility and cancel/invalid progress/close failure. Expected 684 tests, required changed-source CI plus five targeted planning negative controls (59 expected). No new permission, dependency, unrelated experiment or physical test. Next exact CI, then bounded SQLite header/format inspection or other useful expert feature; no live database execution or privileged adapter without admission.
