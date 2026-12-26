# Storage, transfer and task scope decomposition — draft

Baseline b7efa8b94ac2d735c33b8712cdd0b35ddcd4d168. FLR-02/03/04 existing IDs and safety controls retained; add 12 individually addressable requirements for previously broad scope. No new feature IDs or implementation claims. Context refs are topic/area associations only. All tests not_run.

| Requirement/test | Area | Behavior |
|---|---|---|
| REQ-268/TST-268 | FLR-02 | Profile isolation |
| REQ-269/TST-269 | FLR-02 | Persisted SAF grants |
| REQ-270/TST-270 | FLR-02 | Virtual document representation |
| REQ-271/TST-271 | FLR-02 | Restricted tree selection |
| REQ-272/TST-272 | FLR-02 | Partial MediaStore scope |
| REQ-273/TST-273 | FLR-02 | Provider capability freshness |
| REQ-274/TST-274 | FLR-02 | Mounted versus raw USB |
| REQ-275/TST-275 | FLR-02 | Volume identity and ambiguous mount |
| REQ-276/TST-276 | FLR-03 | Directory self/descendant preflight |
| REQ-277/TST-277 | FLR-03 | Target naming and byte limits |
| REQ-278/TST-278 | FLR-04 | Bounded queue fairness |
| REQ-279/TST-279 | FLR-04 | Scoped notification control |

Provider qualification must bind actual API/profile/provider/volume/representation, not assume a generic filesystem. Cross-provider move remains copy-only when conditional exact-version deletion and protected durable target cannot be established. No unauthorized access or raw USB driver promise. Synthetic fixture descriptions require implementation, device/OS matrix and observed test results. This is scope refinement, not complete granularity review or phase acceptance.
