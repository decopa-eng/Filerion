# Existing planning evidence reconciliation — 2026-12-29

Scope: [central audit issue 1](https://github.com/decopa-eng/Filerion/issues/1). Eight existing planning-regression IDs reviewed against their assertions and historical receipts; no new test execution, runtime qualification, independent assurance or product status promotion.

[Planning run 52329325003](https://github.com/decopa-eng/Filerion/actions/runs/52329325003), job 161843977524, exact checkout [29c3fe1871ec7845474a2d664b4e30506d39085f](https://github.com/decopa-eng/Filerion/commit/29c3fe1871ec7845474a2d664b4e30506d39085f), success. Logs: Python baseline + 15 rejected mutations, Node synthesis 64 rejected mutations, free runner policy 8 rejected mutations; 455 requirements/tests, 143 findings, 18 critical, zero product passes. These are distinct checks, not new product tests. Inspected [validator](https://github.com/decopa-eng/Filerion/blob/29c3fe1871ec7845474a2d664b4e30506d39085f/scripts/validate_project.py), [negative controls](https://github.com/decopa-eng/Filerion/blob/29c3fe1871ec7845474a2d664b4e30506d39085f/scripts/test_validate_project.py), [directives](https://github.com/decopa-eng/Filerion/blob/29c3fe1871ec7845474a2d664b4e30506d39085f/docs/project/DIRECTIVES.md), [reuse policy](https://github.com/decopa-eng/Filerion/blob/29c3fe1871ec7845474a2d664b4e30506d39085f/docs/project/OPEN-SOURCE-POLICY.md), [third-party register](https://github.com/decopa-eng/Filerion/blob/29c3fe1871ec7845474a2d664b4e30506d39085f/docs/project/third-party.json), [decision register](https://github.com/decopa-eng/Filerion/blob/29c3fe1871ec7845474a2d664b4e30506d39085f/docs/project/decisions.json).

SDK [feasibility record](../research/experiments/SDK-FEASIBILITY.md) RUN-009 [51983183141](https://github.com/decopa-eng/Filerion/actions/runs/51983183141) and RUN-012 [51983464119](https://github.com/decopa-eng/Filerion/actions/runs/51983464119), both observed successful. Exact SDK probe checkout 058f8a78ee24384108be2ab416325536f6752ff0; no product pass.

| ID | Existing evidence and limitation |
|---|---|
| TST-127 | FIL-DIR-002 supersedes no-copy and repeated routine approval assumptions. Document review only; no import or license clearance inferred. |
| TST-128 | Exact Python validator rejects unknown dependencies/cycles and enforces structured package prerequisites; successful baseline. No specific cycle mutation claimed. |
| TST-130 | Exact reuse policy and third-party/decision registers; observed negative controls for adoption flag, unknown license evidence, wrong license blob and blocked release adoption. No adoption or license clearance inferred. |
| TST-132 | FIL-DIR-003 and WP-13 ancestry checks; Python rejected direct WP-04 dependency on WP-03; Node rejected gate-bypass, missing-foundation-evidence, unaccepted-post-foundation and wrong-foundation-revision. Planning gate only. |
| TST-138 | Exact validator checks declared source, finding and discovery counts; observed 143 findings and 18 critical. Historical 19-to-20 correction not recreated; no separate stale-count mutation claimed. |
| TST-174 | Exact closure and prerequisite validation; Python rejected missing/nonexistent closure and unaccepted research prerequisite; Node rejected unaccepted-research. No runtime inference. |
| TST-199 | Exact feature/source links, nested license references, path confinement and status checks. Observed invalid status, outside review path, unknown source topic, missing reciprocal links, wrong license blob and unknown nested release source negative controls. Not every possible mutation. |
| TST-251 | SDK RUN-009 and RUN-012 succeeded; exact decimal SDK 37.0 revision 2, installed/available identity agreement, Java17 compile and D8 min API29 smoke. No AGP/Kotlin/R8/device or product acceptance; not every fixture negative rerun. |

## Remaining planning-review groups

- Candidate-specific licensing/security (7): TST-125, TST-137, TST-142, TST-183, TST-184, TST-185, TST-242.
- Toolchain/provenance (10): TST-129, TST-131, TST-141, TST-190, TST-224, TST-247, TST-248, TST-249, TST-266, TST-267.
- Variant-specific native inventory (1): TST-264.
- Platform Activity lifecycle/focus (1): TST-265.
TST-265 is the additional ID required to reconcile the 27-ID arithmetic; platform Activity criterion aligned in the existing crosswalk, actual lifecycle/focus remains not_run. Candidate and toolchain reviews stay tied to applicable exact revisions; native inventory is not a blanket claim.

All 27 classifications and all 455 product statuses remain unchanged. Do not rerun historical experiments solely for these records; only changed conditions or missing relevant evidence justify further tests.
