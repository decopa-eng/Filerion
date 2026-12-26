# FLR-01 scope decomposition — draft

Baseline 6945c80427f0e2fdcdf409c0e5d8ec1e4fe7bcf7. Prior REQ-001/002 and risk controls retained. The two broad feature slices do not independently specify every capability in the existing FLR-01 scope. Added 12 individually addressable draft behaviors and negative cases, no new feature ID or delivery commitment. All not_run; actual provider and device fixtures to qualify later.

| Requirement / test | Scope |
|---|---|
| REQ-252 / TST-252 | Address bar and breadcrumb |
| REQ-253 / TST-253 | Folder layout preferences |
| REQ-254 / TST-254 | Natural ordering |
| REQ-255 / TST-255 | Range selection |
| REQ-256 / TST-256 | Inverse selection |
| REQ-257 / TST-257 | Type selection |
| REQ-258 / TST-258 | Internal clipboard |
| REQ-259 / TST-259 | Create from template |
| REQ-260 / TST-260 | Shortcuts |
| REQ-261 / TST-261 | Protected/read-only folders |
| REQ-262 / TST-262 | Properties |
| REQ-263 / TST-263 | Open with and external sharing |

Existing navigation, CRUD and safe sharing requirements still need implementation and actual fault tests. Do not interpret coverage count as full product acceptance; remaining 55 areas need systematic granularity review. Context references are area/topic associations, not direct proofs. No production code or gate change.
