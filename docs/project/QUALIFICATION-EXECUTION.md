# WP-11 Integrated optimization & qualification — execution record

Status: in_progress. All seven implementation prerequisites accepted only at their documented bounded software scopes. [WP-10 review](WP10-SOFTWARE-REVIEW.md), [package-size baseline](../quality/PACKAGE-SIZE-BASELINE.md), [measurement contract](../research/PERFORMANCE-MEASUREMENT-CONTRACT.md). FIL-DIR-005/006/007: software-first, necessary verification only, free runner. No release or device access implied.

| Slice | Acceptance / next work |
|---|---|
| 11-A | Paired same-source, same-toolchain debug diagnostic package shrink measurement, compressed total and ZIP categories; preserve identity, manifest, signature and lint. No production adoption without runtime evidence. |
| 11-B | Audit actual hot paths and bounded UI/I/O allocations; optimize only material findings; preserve regression and safety semantics. Host measurements labeled host-only. |
| 11-C | Current shipped dependency/permission/security evidence, migration and recovery checks, exact risk disposition. Distinguish blocked optional providers from shipped code. |
| 11-D | Accessibility and actual device/provider/field acceptance; startup, CPU/PSS/I/O, power and ABI as applicable under measurement contract. Not run without access. |
| 11-E | Release readiness and owner decisions (original licensing/distribution/signing); no release claim or publication without authority. |
| 11-F | Explicit integrated evidence review; software and physical gates separate, unresolved product capabilities and release risks retained. WP-12 cannot bypass WP-11. |

Next action: isolated paired package measurement on the same verified source, with no production Gradle changes, uploads, new dependency or permission. Retain baseline if shrink fails or offers no useful benefit. Do not rerun unchanged 693-test suite just for this documentation transition. Actual runtime and physical qualification not_run; no release authorized.
