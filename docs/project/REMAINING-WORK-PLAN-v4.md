# Remaining execution plan — revision 4.0 (2027-01-02)

**Active WP-11/WP-12 execution overlay.** Historic bounded package acceptance and mandatory research/Foundation replans are unchanged.

Baseline `9f26fd672343b4d849b8cfd37333c6b1be60c016`; [Foundation 53220200563](https://github.com/decopa-eng/Filerion/actions/runs/53220200563), [Planning 53220200677](https://github.com/decopa-eng/Filerion/actions/runs/53220200677). 859/859 host tests (126 reports), zero failures/errors/skips; signed standard debug APK 5,639,453 bytes, zero permissions. 12/14 bounded packages; 0/455 product PASS; physical and release not_run. Historical triage: 236 direct partial host, 126 unmatched, 51 feature-gated, 27 planning, 7 physical, 6 device-scenario partial, 2 owner decision. No promotion from aggregate host results.

[Machine task/criterion register](remaining-work-plan.json) contains all 455 original fixtures/steps/expected results and 143 finding links. [Original requirements](../product/requirements.json), [tests](../quality/tests.json), [findings](findings.json), [device handoff](STANDARD-DEVICE-HANDOFF.md), [performance contract](../research/PERFORMANCE-MEASUREMENT-CONTRACT.md) remain controlling.

## Owner decision update — FIL-DIR-010 (2027-01-02)

RP-002 decision scope accepted: app-local profiles A, GPL-3.0-only for original software, GitHub Releases, delegated persistent automated signing. See [RP-002 decision](RP-002-OWNER-DECISIONS.md) and [signing policy](RELEASE-SIGNING-POLICY.md). Profile product semantics is no longer an owner blocker; RP-027 architecture and evidence gates remain. The signing method is selected, but actual secure provisioning is blocked at RP-043/RP-049 until authorized secret-write and recovery custody are available. Original task acceptance criteria below remain unchanged; actual current status is in the machine register. No release approval inferred.

## Execution rules

- Use only approved free runners. No repeated experiments without material changed risk or scope.
- Prioritize ready P0/P1, then P2/P3. Do not wait on unrelated blocked branches.
- Hard dependency requires applicable accepted software or gate evidence; disposition dependency requires actual evidence or approved disabled scope, never fake PASS. If an affected prerequisite is blocked, the dependent feature remains gated; software work that does not require it may proceed.
- Required scope exclusion needs owner approval and is not original-scope PASS. Original license, channel/signing, profile semantics, devices and privileged actions remain owner-gated.
- Candidate code can be developed before final device tests; production activation requires actual affected provider/device evidence. Keep existing working functions and canonical REQ/TST/FIND/WP IDs and verdicts.
- Every substantive pass: inspect current HEAD, implement real gap, run focused tests and required build/lint, record source/evidence/status/blocker/next task and atomic commit/readback. Reuse existing exact assertion evidence rather than inflating tests.
- Stop at evidence-based acceptance or explicit blocker; no perfection, infinite loops or host-only product acceptance.
- Final physical stage uses approved exact candidate and synthetic fixtures; no unauthorized release.
- Start RP-001; reuse current receipt; first implementation RP-003, owner decisions RP-002 in parallel after baseline.

## Owner-approved execution sequence — 2027-01-02

1. RP-011 / DEP-012 — final exact distribution license/source review and production cipher/format admission.
2. RP-012–014 — Vault lifecycle, freshness, encrypted backup and recovery.
3. RP-015 — privacy and diagnostics (currently ready independent implementation).
4. RP-016–025 — secure network, cloud and backup.
5. RP-026–040 — Explorer and expert tools.
6. RP-041–045 — optimization, design, supply chain and software freeze.
7. RP-046–049 — physical, security, performance and release.
8. RP-050 — maintenance.

This is priority order, not a new hard dependency. Existing hard/disposition edges and canonical acceptance stay unchanged. Continue independent ready work when a branch is blocked. RP-001–010 accepted/bounded evidence is reused; resolve residuals at affected tasks or final physical gates, reopening only for concrete defects or newly admitted scope. No invented PASS or silent scope exclusion. Exact current technical receipts: Foundation 53286036703 (914/914) and replacement candidate 53287729253 (3/3, exact graph, signed R8 diagnostic, nine notice assets); neither establishes production or device acceptance.

## A. Baseline and decisions

### RP-001 — Baseline and evidence inventory [P0]

Dependencies: none.

1. Pin exact HEAD, canonical registers and latest build receipt
2. inspect affected source/evidence rather than repeating completed probes
3. establish current task and residual scope

**Acceptance:** Exact source and 455 criterion/143 finding coverage are recorded; 859 host tests are distinct from product verdicts; historical gates unchanged

**Negative acceptance:** Reject stale receipts, missing IDs or implicit feature/dependency acceptance

**Admission:** Ordinary software

**Evidence:** Pinned source/register/decision records; Actual receipt or explicit blocker.

**Canonical criteria:** TST-111, TST-118, TST-123, TST-124, TST-125, TST-127, TST-128, TST-129, TST-130, TST-131, TST-132, TST-137, TST-138, TST-141, TST-142, TST-170, TST-174, TST-179, TST-183, TST-184, TST-185, TST-190, TST-199, TST-224, TST-240, TST-242, TST-247, TST-248, TST-249, TST-250, TST-251, TST-264, TST-265, TST-266, TST-267, TST-454, TST-455.
**Findings:** FIND-006, FIND-011, FIND-012, FIND-013, FIND-015, FIND-016, FIND-017, FIND-018, FIND-019, FIND-020, FIND-025, FIND-026, FIND-029, FIND-030, FIND-058, FIND-062, FIND-067, FIND-071, FIND-072, FIND-073, FIND-078, FIND-087, FIND-112, FIND-128, FIND-130, FIND-135, FIND-136, FIND-137, FIND-138, FIND-139, FIND-140, FIND-141, FIND-142, FIND-143.

### RP-002 — Owner decisions and release scope [P0]

Dependencies: RP-001.

1. List proposed included and excluded scope
2. request profile A/B/C, original license, signing/channel decisions
3. record approval or blocker without stopping unrelated work

**Acceptance:** Every consequential decision has owner, alternatives, affected tasks and actual disposition; no assumed approval

**Negative acceptance:** No public release, profile design choice or license inferred

**Admission:** Owner decisions required; record blockers without delaying independent work

**Evidence:** Pinned source/register/decision records; Actual receipt or explicit blocker.

**Canonical criteria:** TST-119, TST-241, TST-268.
**Findings:** FIND-007, FIND-129.

## B. SafeCore and storage

### RP-003 — Provider identity and capability registry [P0]

Dependencies: RP-001.

1. Implement scoped typed identity, version/representation and capability evidence
2. reconcile SAF, MediaStore, virtual and mounted storage
3. invalidate stale grants and detachable volumes

**Acceptance:** Controlled adapter fixtures distinguish absence, denied, unavailable, partial and stale; only explicitly supported capability enabled

**Negative acceptance:** Ambiguous aliases, mount and grant loss fail closed; provider/device proof remains separate

**Admission:** Ordinary software; production capabilities need actual evidence

**Evidence:** Exact source commit and changed behavior; Focused positive/negative host or candidate integration evidence; Exact changed-source build/lint when applicable; Remaining physical/owner/admission gaps.

**Canonical criteria:** TST-003, TST-004, TST-085, TST-086, TST-107, TST-108, TST-114, TST-145, TST-148, TST-154, TST-181, TST-194, TST-201, TST-202, TST-205, TST-269, TST-270, TST-271, TST-272, TST-273, TST-274, TST-275, TST-428, TST-429, TST-450, TST-451.
**Findings:** FIND-002, FIND-033, FIND-036, FIND-042, FIND-068, FIND-069, FIND-082, FIND-089, FIND-090, FIND-091, FIND-093, FIND-131, FIND-132.

### RP-004 — SafeCore single mutation boundary [P0]

Dependencies: RP-003.

1. Centralize immutable operation intent, identity, conflict decision and evidence
2. audit all mutation wiring
3. bind target names, bytes and scope

**Acceptance:** All changed mutation paths enforce exact intent and fail closed on unknown; verified output length/hash and per-object state match fixture

**Negative acceptance:** Same or unknown identity, stale plan, self-descendant, collision and cancellation cannot cause unauthorized effects

**Admission:** No generic provider mutation assumption

**Evidence:** Exact source commit and changed behavior; Focused positive/negative host or candidate integration evidence; Exact changed-source build/lint when applicable; Remaining physical/owner/admission gaps.

**Canonical criteria:** TST-087, TST-088, TST-089, TST-090, TST-120, TST-146, TST-149, TST-159, TST-203, TST-208, TST-216, TST-243, TST-246, TST-276, TST-277, TST-430, TST-431, TST-432, TST-433.
**Findings:** FIND-008, FIND-034, FIND-037, FIND-047, FIND-068, FIND-091, FIND-096, FIND-104, FIND-131, FIND-134.

### RP-005 — Durable journal and protected recovery [P0]

Dependencies: RP-004.

1. Complete interrupted operation inspection and independent recovery
2. distinguish journal/file/endpoint durability
3. bound retention and versioned migration without erasing unresolved records

**Acceptance:** Interruption, corruption, failed close and quota tests preserve original and protected records; no replay; eligible new recovery copy verified

**Negative acceptance:** Unknown outcome, failed migration or stale checkpoint cannot authorize delete/retry

**Admission:** No power-loss guarantee from host tests

**Evidence:** Exact source commit and changed behavior; Focused positive/negative host or candidate integration evidence; Exact changed-source build/lint when applicable; Remaining physical/owner/admission gaps.

**Canonical criteria:** TST-043, TST-044, TST-097, TST-098, TST-140, TST-155, TST-172, TST-177, TST-178, TST-182, TST-348, TST-349, TST-350, TST-351, TST-440, TST-441.
**Findings:** FIND-028, FIND-043, FIND-060, FIND-065, FIND-066, FIND-070.

### RP-006 — Fresh copy and bounded folder/batch publication [P0]

Dependencies: RP-004, RP-005.

1. Preserve staged copy
2. add admissible folder/batch selection and per-item plan
3. verify output and safe progress through fresh-target adapter

**Acceptance:** Controlled fixture copies exact selected scope to new targets with matching hash and explicit per-item outcomes

**Negative acceptance:** Existing target, alias, incomplete listing, low space, short read or cancelled item never overwritten or source-deleted

**Admission:** SAF fresh empty target only where existing contract permits; stronger exclusive creation gated

**Evidence:** Exact source commit and changed behavior; Focused positive/negative host or candidate integration evidence; Exact changed-source build/lint when applicable; Remaining physical/owner/admission gaps.

**Canonical criteria:** TST-002, TST-005, TST-016, TST-113, TST-173, TST-206, TST-207, TST-209, TST-294.
**Findings:** FIND-001, FIND-034, FIND-061, FIND-091, FIND-094, FIND-095, FIND-097.

### RP-007 — Provider-qualified rename, move and replacement [P0]

Dependencies: RP-004, RP-005, RP-006.

1. Define provider conditional mutation contracts
2. implement preview/cycle/collision and recovery plan
3. enable only admitted candidate adapters

**Acceptance:** Qualified fixture preserves originals and old target until verified commit; stale plan, cycle and interruption reconcile; skipped items unchanged

**Negative acceptance:** Hash, flags, descriptor or HTTP success alone cannot authorize source removal; unsupported providers disabled

**Admission:** Candidate only until actual provider identity, atomicity, durability and alias evidence

**Evidence:** Exact source commit and changed behavior; Focused positive/negative host or candidate integration evidence; Exact changed-source build/lint when applicable; Remaining physical/owner/admission gaps.

**Canonical criteria:** TST-006, TST-015, TST-062, TST-064, TST-068, TST-176, TST-180, TST-192, TST-293, TST-295, TST-387, TST-399.
**Findings:** FIND-001, FIND-034, FIND-043, FIND-060, FIND-064, FIND-068, FIND-080, FIND-091, FIND-096, FIND-131.

### RP-008 — Trash, undo, restore and cleanup [P0]

Dependencies: RP-004, RP-005, RP-007.

1. Separate trash, private quarantine and irreversible deletion
2. bind current identity, retention and explicit consent
3. implement provider-qualified restore and per-item outcomes

**Acceptance:** Admitted fixture recovers exact selected version and handles conflicts; cleanup affects only reviewed targets

**Negative acceptance:** Incomplete scan, locked data, ambiguous alias, retention gap and interruption block destructive action

**Admission:** Provider qualification mandatory; no forensic recovery or secure erasure promise

**Evidence:** Exact source commit and changed behavior; Focused positive/negative host or candidate integration evidence; Exact changed-source build/lint when applicable; Remaining physical/owner/admission gaps.

**Canonical criteria:** TST-009, TST-010, TST-048, TST-052, TST-126, TST-280, TST-281, TST-282, TST-283, TST-358, TST-365, TST-366, TST-367.
**Findings:** FIND-001, FIND-014, FIND-064, FIND-120.

### RP-009 — Queue, pause, resume and cancellation [P1]

Dependencies: RP-004, RP-005, RP-006.

1. Implement bounded queue and stable run IDs
2. verify confirmed resume offset/version/grant
3. bind notifications and stop to exact operation

**Acceptance:** Controlled multi-task tests establish bounded concurrency, cancellation isolation, resume integrity and no duplicate replay

**Negative acceptance:** Revoked grant, stale version and uncertain publication block resume; no unbounded worker or silent retry

**Admission:** Ordinary candidate software

**Evidence:** Exact source commit and changed behavior; Focused positive/negative host or candidate integration evidence; Exact changed-source build/lint when applicable; Remaining physical/owner/admission gaps.

**Canonical criteria:** TST-007, TST-008, TST-095, TST-096, TST-147, TST-152, TST-204, TST-278, TST-279, TST-438, TST-439.
**Findings:** FIND-035, FIND-040, FIND-092.

## C. Privacy and Vault

### RP-010 — Permission, lock and derivative isolation [P0]

Dependencies: RP-003, RP-004.

1. Centralize grant/epoch and locked-space admission
2. clear previews, history, clipboard and workers on revoke or pause
3. use explicit auth/share scope

**Acceptance:** Negative fixtures deny locked, cross-scope, stale and revoked access; late results not published; existing secure windows retained

**Negative acceptance:** No cached authority, secret clipboard defaults or all-OEM capture guarantee

**Admission:** Actual device auth/capture qualification final

**Evidence:** Exact source commit and changed behavior; Focused positive/negative host or candidate integration evidence; Exact changed-source build/lint when applicable; Remaining physical/owner/admission gaps.

**Canonical criteria:** TST-035, TST-036, TST-040, TST-091, TST-092, TST-139, TST-223, TST-225, TST-332, TST-333, TST-334, TST-335, TST-434, TST-435.
**Findings:** FIND-027, FIND-111, FIND-113.

### RP-011 — Vault streaming and format admission [P0]

Dependencies: RP-001, RP-010.

1. Reuse exact Tink and alternative-route findings
2. resolve only new provenance/graph/security/license evidence
3. qualify candidate format and streaming bounds

**Acceptance:** Exact admitted binary/source, relevant graph and notices, Android compile and wrong-key/tamper/empty/truncated interoperability; otherwise documented blocker

**Negative acceptance:** No custom crypto fallback, unverified mirrors or unchanged repeated probes

**Admission:** DEP-012 production adoption currently blocked; read-only inspection remains

**Evidence:** Exact source commit and changed behavior; Focused positive/negative host or candidate integration evidence; Exact changed-source build/lint when applicable; Remaining physical/owner/admission gaps.

**Canonical criteria:** TST-033, TST-116, TST-221, TST-222.
**Findings:** FIND-004, FIND-109, FIND-110.

### RP-012 — Vault creation, key lifecycle and lock [P0]

Dependencies: RP-010, RP-011.

1. Wire explicit device key slot and portable recovery confirmation
2. version key ownership and session lock
3. verify candidate creation and key-loss recovery

**Acceptance:** Synthetic vault recovers independently, wrong context/key/code fails, lock/revoke stops access, no plaintext disk staging

**Negative acceptance:** No secret persistence in ordinary settings/logs/clipboard or unsupported hardware-security claim

**Admission:** Admitted cipher/format; actual Keystore/device evidence final

**Evidence:** Exact source commit and changed behavior; Focused positive/negative host or candidate integration evidence; Exact changed-source build/lint when applicable; Remaining physical/owner/admission gaps.

**Canonical criteria:** TST-175, TST-220, TST-328, TST-330.
**Findings:** FIND-004, FIND-063, FIND-108.

### RP-013 — Vault snapshot, append and freshness [P0]

Dependencies: RP-012, RP-005.

1. Build exclusive versioned objects/manifest and explicit active pointer
2. separate freshness from AEAD
3. qualify append, rotation and interrupted migration

**Acceptance:** Synthetic generation fixture rejects wrong context/tag and unexpected pointer; prior verified state retained on interruption

**Negative acceptance:** Authentic older snapshot never silently becomes current; no plaintext before authentication

**Admission:** Production pointer/rollback and format admission gated

**Evidence:** Exact source commit and changed behavior; Focused positive/negative host or candidate integration evidence; Exact changed-source build/lint when applicable; Remaining physical/owner/admission gaps.

**Canonical criteria:** TST-034, TST-331.
**Findings:** FIND-108.

### RP-014 — Vault encrypted backup and staged restore [P0]

Dependencies: RP-012, RP-013, RP-005.

1. Reuse authenticated inventory and full digest
2. create encrypted backup and independently verify recovery and object AEAD
3. restore to isolated new namespace

**Acceptance:** Multi-object synthetic backup restores exact authenticated plaintext; missing/tampered object or interruption leaves old vault intact

**Negative acceptance:** No overwrite existing vault, auto-activation, plaintext temp or hash-only AEAD claim

**Admission:** Admitted format and final real Keystore/provider evidence

**Evidence:** Exact source commit and changed behavior; Focused positive/negative host or candidate integration evidence; Exact changed-source build/lint when applicable; Remaining physical/owner/admission gaps.

**Canonical criteria:** TST-144, TST-245, TST-329.
**Findings:** FIND-004, FIND-032, FIND-108, FIND-133.

### RP-015 — Privacy, diagnostics and ordinary backup exclusions [P0]

Dependencies: RP-005, RP-010.

1. Review actual logging/runtime paths
2. implement bounded redacted diagnostics and consent
3. independently clear disposable derivatives while preserving protected data

**Acceptance:** Seeded markers absent from ordinary log/export and configured backup fixtures; only owned disposable entries cleared; settings corruption fails closed

**Negative acceptance:** No hidden telemetry, raw secrets, paths or active journal payload; no unknown file deletion

**Admission:** Real OS/provider logs and backup behavior final

**Evidence:** Exact source commit and changed behavior; Focused positive/negative host or candidate integration evidence; Exact changed-source build/lint when applicable; Remaining physical/owner/admission gaps.

**Canonical criteria:** TST-039, TST-099, TST-100, TST-101, TST-102, TST-171, TST-193, TST-340, TST-341, TST-342, TST-343, TST-368, TST-369, TST-370, TST-442, TST-443, TST-444, TST-445.
**Findings:** FIND-059, FIND-081.

## D. Connect, cloud and backup

### RP-016 — Connect secure transport and credentials [P0]

Dependencies: RP-003, RP-010.

1. Bind endpoint/account/root/security before credentials
2. scope secret lifecycle
3. typed partial responses and sanitized connection profile import/export

**Acceptance:** Controlled endpoint permits only authenticated bounded selected read; wrong identity, redirect, partial response, revoke and oversize reject

**Negative acceptance:** No trust-all, downgrade, auto-connect or secret URL export

**Admission:** Separate Connect candidate; production network admission required

**Evidence:** Exact source commit and changed behavior; Focused positive/negative host or candidate integration evidence; Exact changed-source build/lint when applicable; Remaining physical/owner/admission gaps.

**Canonical criteria:** TST-021, TST-022, TST-041, TST-042, TST-134, TST-161, TST-186, TST-200, TST-214, TST-217, TST-304, TST-305, TST-306, TST-307, TST-344, TST-345, TST-347.
**Findings:** FIND-022, FIND-049, FIND-074, FIND-088, FIND-102, FIND-104, FIND-105.

### RP-017 — HTTPS/WebDAV candidate integration [P1]

Dependencies: RP-016, RP-004, RP-005.

1. Wire foreground listing/read and verified fresh export
2. validate TLS, multistatus and per-request path/method
3. gate conditional write

**Acceptance:** Controlled HTTPS/WebDAV listing/read verifies exact selected object; partial multistatus and revoked session rejected

**Negative acceptance:** No remote mutation from HTTP success or generic capability flags

**Admission:** Keep standard APK offline; actual provider verification final

**Evidence:** Exact source commit and changed behavior; Focused positive/negative host or candidate integration evidence; Exact changed-source build/lint when applicable; Remaining physical/owner/admission gaps.

**Canonical criteria:** Cross-cutting or shared gate; primary owners unchanged..
**Findings:** FIND-104.

### RP-018 — SFTP candidate admission and adapter [P1]

Dependencies: RP-016.

1. Reuse pinned JSch evidence
2. resolve residual trust/license graph only with new evidence
3. integrate strict host-key/KEX scoped bounded read

**Acceptance:** Exact admitted artifact and controlled wrong-key/revoke/selected read fixture pass with Android build

**Negative acceptance:** No TOFU bypass, shell, weak algorithm or lexical containment claim

**Admission:** Dependency/provenance admission required

**Evidence:** Exact source commit and changed behavior; Focused positive/negative host or candidate integration evidence; Exact changed-source build/lint when applicable; Remaining physical/owner/admission gaps.

**Canonical criteria:** Cross-cutting or shared gate; primary owners unchanged..
**Findings:** none specifically assigned.

### RP-019 — SMB candidate admission and adapter [P1]

Dependencies: RP-016.

1. Reuse pinned SMBJ/BC receipts
2. qualify negotiated SMB2/3 signing/encryption and identity
3. wire bounded share/root read

**Acceptance:** Exact admitted artifact and controlled negotiated security/read fixture pass; downgrade and partial result denied

**Negative acceptance:** No SMB1, guest downgrade or unqualified write/alias claim

**Admission:** Dependency and transport admission required

**Evidence:** Exact source commit and changed behavior; Focused positive/negative host or candidate integration evidence; Exact changed-source build/lint when applicable; Remaining physical/owner/admission gaps.

**Canonical criteria:** Cross-cutting or shared gate; primary owners unchanged..
**Findings:** none specifically assigned.

### RP-020 — FTPS candidate admission and adapter [P2]

Dependencies: RP-016.

1. Reuse Commons Net evidence
2. verify explicit AUTH TLS, host, protected data channel and same-server passive address
3. scoped read/cancel

**Acceptance:** Qualified fixture rejects wrong host and unprotected/foreign data channel; exact selected data verified

**Negative acceptance:** No plaintext FTP fallback or automatic credential forwarding

**Admission:** Conditional protocol; dependency/security admission required

**Evidence:** Exact source commit and changed behavior; Focused positive/negative host or candidate integration evidence; Exact changed-source build/lint when applicable; Remaining physical/owner/admission gaps.

**Canonical criteria:** Cross-cutting or shared gate; primary owners unchanged..
**Findings:** none specifically assigned.

### RP-021 — Discovery, pairing, transfer and server lifecycle [P1]

Dependencies: RP-016, RP-004, RP-005.

1. Bind LAN grant/current network and minimal advertisements
2. authenticate peer separately
3. stage approved transfer
4. scope candidate listener and every request

**Acceptance:** Controlled peers prove manifest/receipt and replay/expiry/path/quota rejection; stop invalidates tokens and listener

**Negative acceptance:** Discovery is not authorization; no anonymous public listener, hidden advertising or uncontrolled mutation

**Admission:** Actual LAN/device qualification final

**Evidence:** Exact source commit and changed behavior; Focused positive/negative host or candidate integration evidence; Exact changed-source build/lint when applicable; Remaining physical/owner/admission gaps.

**Canonical criteria:** TST-023, TST-024, TST-027, TST-028, TST-029, TST-030, TST-151, TST-215, TST-308, TST-309, TST-310, TST-311, TST-316, TST-317, TST-318, TST-319, TST-320, TST-321, TST-322, TST-323.
**Findings:** FIND-039, FIND-103.

### RP-022 — Remote seek, streaming and cache [P2]

Dependencies: RP-016, RP-017, RP-010.

1. Validate versioned range/seek responses
2. bound buffers and cache by account/version
3. offer explicit supported sequential/external fallback

**Acceptance:** Controlled changed-version, malformed range, oversize and revoke reject; cache never crosses account

**Negative acceptance:** No insecure redirect, stale bytes, implicit network handoff or unbounded buffers

**Admission:** Optional streaming protocol admission

**Evidence:** Exact source commit and changed behavior; Focused positive/negative host or candidate integration evidence; Exact changed-source build/lint when applicable; Remaining physical/owner/admission gaps.

**Canonical criteria:** TST-031, TST-032, TST-191, TST-324, TST-325, TST-326, TST-327.
**Findings:** FIND-079.

### RP-023 — Cloud OAuth and typed provider representation [P1]

Dependencies: RP-016, RP-010.

1. Choose supported free provider by exact contract
2. implement external authorization/PKCE and scope/token lifecycle
3. use fake endpoint and typed export

**Acceptance:** Synthetic state/redirect mismatch, refresh race, revoke and account switch fail closed; representation matches selected scope

**Negative acceptance:** No embedded client secret, personal account access or cross-account cache

**Admission:** Actual provider registration, terms and owner authorization required

**Evidence:** Exact source commit and changed behavior; Focused positive/negative host or candidate integration evidence; Exact changed-source build/lint when applicable; Remaining physical/owner/admission gaps.

**Canonical criteria:** TST-025, TST-158, TST-219, TST-312, TST-315, TST-346.
**Findings:** FIND-046, FIND-107.

### RP-024 — Cloud upload, conflict and atomic sync cursor [P1]

Dependencies: RP-023, RP-004, RP-005, RP-009.

1. Implement offline conflict identity and atomic cursor/index
2. confirmed upload offsets and conditional candidate publication
3. default deletion off

**Acceptance:** Synthetic concurrent edits, reset/duplicate page, incomplete scan and interrupted commit preserve both versions and reconcile cursor

**Negative acceptance:** No deletion from incomplete/stale plan, blind retry or unconditional overwrite

**Admission:** Production conditional provider mutation and authorized endpoint needed

**Evidence:** Exact source commit and changed behavior; Focused positive/negative host or candidate integration evidence; Exact changed-source build/lint when applicable; Remaining physical/owner/admission gaps.

**Canonical criteria:** TST-026, TST-073, TST-074, TST-121, TST-150, TST-160, TST-218, TST-233, TST-244, TST-313, TST-314, TST-408, TST-409, TST-410, TST-411.
**Findings:** FIND-009, FIND-038, FIND-048, FIND-104, FIND-106, FIND-121, FIND-132.

### RP-025 — General backup, chain, restore and retention [P1]

Dependencies: RP-005, RP-006, RP-010.

1. Build versioned complete scoped manifest and incremental chain
2. reject inconsistent DB/WAL or missing base
3. restore staged new target

**Acceptance:** Synthetic full/incremental restore validates exact membership and hashes; missing base, quota or failure preserves prior verified version

**Negative acceptance:** No sync-as-backup, auto-prune sole recoverable copy or main-file-only consistency claim

**Admission:** Actual provider restore/retention gate

**Evidence:** Exact source commit and changed behavior; Focused positive/negative host or candidate integration evidence; Exact changed-source build/lint when applicable; Remaining physical/owner/admission gaps.

**Canonical criteria:** TST-071, TST-072, TST-136, TST-153, TST-165, TST-232, TST-404, TST-405, TST-406, TST-407.
**Findings:** FIND-009, FIND-024, FIND-041, FIND-053, FIND-120.

## E. Explorer and professional tools

### RP-026 — Explorer, selection and scoped workspace [P1]

Dependencies: RP-003, RP-010.

1. Reconcile tabs/panes, pinned locations, selections and clipboard
2. fill missing user workflows
3. preserve ephemeral grants and scoped preferences

**Acceptance:** Controlled fixture and candidate UI bind exact observed row/destination and typed scope; stale hidden row and partial result never authorize action

**Negative acceptance:** No restored authority, copied-row substitution or hidden selection

**Admission:** Ordinary software

**Evidence:** Exact source commit and changed behavior; Focused positive/negative host or candidate integration evidence; Exact changed-source build/lint when applicable; Remaining physical/owner/admission gaps.

**Canonical criteria:** TST-001, TST-011, TST-013, TST-014, TST-017, TST-018, TST-133, TST-162, TST-166, TST-188, TST-197, TST-252, TST-253, TST-254, TST-255, TST-256, TST-257, TST-258, TST-259, TST-260, TST-261, TST-262, TST-263, TST-284, TST-285, TST-288, TST-289, TST-290, TST-291, TST-296, TST-297, TST-298, TST-299.
**Findings:** FIND-021, FIND-050, FIND-054, FIND-076, FIND-085.

### RP-027 — Profiles and private indexing [P1]

Dependencies: RP-002, RP-010, RP-026.

1. After A/B/C decision, bind immutable profile identity to index/grants/vault/derivatives
2. opt-in indexing and atomic generation
3. safe profile deletion

**Acceptance:** TST-286 two-profile fixture rejects cross-profile text/vault/cache, stale generation and interrupted update; originals unchanged

**Negative acceptance:** No speculative profile database, hidden OCR or claim app-local profile equals OS isolation

**Admission:** Owner profile semantics decision required; basic scoped search proceeds separately

**Evidence:** Exact source commit and changed behavior; Focused positive/negative host or candidate integration evidence; Exact changed-source build/lint when applicable; Remaining physical/owner/admission gaps.

**Canonical criteria:** TST-012, TST-163, TST-286, TST-287.
**Findings:** FIND-051.

### RP-028 — DeepScan, duplicates and storage accounting [P1]

Dependencies: RP-003, RP-010, RP-026.

1. Bound recursive traversal and incremental coverage
2. exact duplicate size/digest pipeline and alias handling
3. advisory large-file review

**Acceptance:** Synthetic partial, alias, duplicate and overflow fixtures report correct observed metrics; revoke/cancel invalidates results

**Negative acceptance:** No automatic selection/deletion or logical bytes claimed as physically reclaimable

**Admission:** Ordinary software

**Evidence:** Exact source commit and changed behavior; Focused positive/negative host or candidate integration evidence; Exact changed-source build/lint when applicable; Remaining physical/owner/admission gaps.

**Canonical criteria:** TST-045, TST-046, TST-047, TST-187, TST-352, TST-353, TST-354, TST-355, TST-356, TST-357, TST-359.
**Findings:** FIND-075, FIND-132.

### RP-029 — Archives, bounded create and extraction [P1]

Dependencies: RP-004, RP-005, RP-006.

1. Preserve ZIP/TAR/GZIP
2. fill admissible archive create/extract workflows
3. enforce path/name/link/collision and cumulative resource bounds

**Acceptance:** Traversal, link, duplicate name, oversize, wrong password and interrupted staging cannot escape scope; admitted outputs verified

**Negative acceptance:** No overwrite, unsafe extraction or unsupported encryption/format admission

**Admission:** Optional formats require dependency/license/parser gate

**Evidence:** Exact source commit and changed behavior; Focused positive/negative host or candidate integration evidence; Exact changed-source build/lint when applicable; Remaining physical/owner/admission gaps.

**Canonical criteria:** TST-019, TST-020, TST-115, TST-143, TST-156, TST-157, TST-210, TST-211, TST-212, TST-213, TST-300, TST-301, TST-302, TST-303.
**Findings:** FIND-003, FIND-031, FIND-044, FIND-045, FIND-098, FIND-099, FIND-100, FIND-101.

### RP-030 — Batch preview, checksums, split/merge and comparison [P1]

Dependencies: RP-004, RP-005, RP-006, RP-026.

1. Complete deterministic rename preview and per-item evidence
2. checksum scope and legacy labels
3. verify split/merge source exclusion and comparison basis

**Acceptance:** Synthetic collisions, stale manifest and changed part reject; independent hashes/ranges match; preview never writes

**Negative acceptance:** No automatic apply, false checksum authenticity or source-set commitment loss

**Admission:** Actual rename only RP-007

**Evidence:** Exact source commit and changed behavior; Focused positive/negative host or candidate integration evidence; Exact changed-source build/lint when applicable; Remaining physical/owner/admission gaps.

**Canonical criteria:** TST-037, TST-038, TST-051, TST-198, TST-292, TST-336, TST-337, TST-338, TST-339, TST-364.
**Findings:** FIND-086.

### RP-031 — Image, media and document previews [P1]

Dependencies: RP-003, RP-010, RP-026.

1. Preserve isolated PDF and passive Office/EPUB/markup
2. qualify missing representation, codec, navigation and fidelity
3. release buffers and temp files

**Acceptance:** Malformed/oversize host fixtures and candidate build establish bounded admission and explicit unsupported types; real playback/decoder scenarios tracked

**Negative acceptance:** No active script, remote fetch, unsafe parser or unbounded native buffer

**Admission:** Actual codec/device behavior final

**Evidence:** Exact source commit and changed behavior; Focused positive/negative host or candidate integration evidence; Exact changed-source build/lint when applicable; Remaining physical/owner/admission gaps.

**Canonical criteria:** TST-055, TST-056, TST-057, TST-058, TST-059, TST-060, TST-164, TST-227, TST-372, TST-373, TST-374, TST-375, TST-376, TST-377, TST-378, TST-379, TST-380, TST-381, TST-382, TST-383.
**Findings:** FIND-052, FIND-115.

### RP-032 — Lossless text edit and staged save [P1]

Dependencies: RP-004, RP-005, RP-006, RP-026.

1. Preserve UTF-8 draft and UTF-16 preview
2. admit explicit BOM/EOL/Turkish encoding roundtrip and no-op preservation
3. bounded undo/replace/format preview

**Acceptance:** Synthetic supported encodings preserve original bytes on no-op; malformed/unmappable data rejects or explicit conversion; cancel preserves original

**Negative acceptance:** No silent lossy conversion, unbounded regex or unqualified in-place write

**Admission:** Original replacement only RP-007

**Evidence:** Exact source commit and changed behavior; Focused positive/negative host or candidate integration evidence; Exact changed-source build/lint when applicable; Remaining physical/owner/admission gaps.

**Canonical criteria:** TST-061, TST-228, TST-384, TST-385, TST-386.
**Findings:** FIND-116.

### RP-033 — HEX inspection and bounded edit [P2]

Dependencies: RP-004, RP-005, RP-006, RP-026.

1. Reuse byte range/search
2. add checked offsets and bounded edit draft
3. stage exact verified new copy

**Acceptance:** Synthetic offset overflow, short read and stale evidence reject; new copy exact expected bytes and original unchanged

**Negative acceptance:** No unverified in-place write or full-file equality from range result

**Admission:** Conditional replacement only RP-007

**Evidence:** Exact source commit and changed behavior; Focused positive/negative host or candidate integration evidence; Exact changed-source build/lint when applicable; Remaining physical/owner/admission gaps.

**Canonical criteria:** TST-063, TST-388, TST-389, TST-390, TST-391.
**Findings:** none specifically assigned.

### RP-034 — SQLite snapshot, query isolation and export [P2]

Dependencies: RP-004, RP-005, RP-025.

1. Require consistent supported snapshot with WAL
2. admit isolated bounded read-only query and result/export
3. release on revoke

**Acceptance:** Synthetic WAL fixture sees committed state only from supported snapshot; unsafe schema/function and oversize fail explicitly

**Negative acceptance:** No live-file arbitrary SQL, extension loading or main-only backup claim

**Admission:** Optional database engine admission

**Evidence:** Exact source commit and changed behavior; Focused positive/negative host or candidate integration evidence; Exact changed-source build/lint when applicable; Remaining physical/owner/admission gaps.

**Canonical criteria:** TST-065, TST-066, TST-226, TST-392, TST-393, TST-394, TST-395.
**Findings:** FIND-053, FIND-114.

### RP-035 — Metadata inspection and scrub [P2]

Dependencies: RP-004, RP-005, RP-006, RP-031.

1. Define format-specific supported metadata and preservation matrix
2. stage scrub/update as new copy
3. verify decode, tags and content

**Acceptance:** Synthetic EXIF/GPS and unsupported fields verified within declared coverage; original unchanged

**Negative acceptance:** No silent reencode or guarantee all private metadata removed

**Admission:** Conditional metadata replacement only RP-007

**Evidence:** Exact source commit and changed behavior; Focused positive/negative host or candidate integration evidence; Exact changed-source build/lint when applicable; Remaining physical/owner/admission gaps.

**Canonical criteria:** TST-067, TST-396, TST-397, TST-398.
**Findings:** none specifically assigned.

### RP-036 — APK identity, split export and system installer [P2]

Dependencies: RP-003, RP-004, RP-005, RP-010.

1. Inspect visible package/version/split/signer
2. stage exact split set
3. system-mediated install/uninstall candidate with explicit approval

**Acceptance:** Synthetic inconsistent split rejects; candidate reconciles actual system approval/cancel/outcome; signature distinct from publisher trust

**Negative acceptance:** No silent install, package visibility bypass or APK-as-data-backup claim

**Admission:** Physical/system authorization required

**Evidence:** Exact source commit and changed behavior; Focused positive/negative host or candidate integration evidence; Exact changed-source build/lint when applicable; Remaining physical/owner/admission gaps.

**Canonical criteria:** TST-069, TST-070, TST-135, TST-169, TST-229, TST-400, TST-401, TST-402, TST-403.
**Findings:** FIND-023, FIND-057, FIND-117.

### RP-037 — Git passive tools and conditional local mutation [P2]

Dependencies: RP-004, RP-005, RP-026.

1. Bound repo discovery, refs/objects/history/diff
2. disable hooks/helpers/shell/remote fetch
3. optional mutation exact ref/version only

**Acceptance:** Malformed/oversized objects and traversal reject; inspected digest matches; optional mutation preserves prior state

**Negative acceptance:** No arbitrary shell, hooks or implicit remote operation

**Admission:** Conditional local write admission

**Evidence:** Exact source commit and changed behavior; Focused positive/negative host or candidate integration evidence; Exact changed-source build/lint when applicable; Remaining physical/owner/admission gaps.

**Canonical criteria:** TST-079, TST-080, TST-230, TST-420, TST-421, TST-422, TST-423.
**Findings:** FIND-118.

### RP-038 — Declarative automation and scheduling [P2]

Dependencies: RP-004, RP-005, RP-009, RP-010.

1. Version declarative rules and scope/quotas
2. persist run identity, DST/missed-run policy
3. preview, revoke and reconcile effects

**Acceptance:** Synthetic duplicate trigger, grant expiry, DST and quota cases produce no duplicate destructive effect

**Negative acceptance:** No arbitrary code, exact background timing promise or unrestricted automation

**Admission:** Candidate non-destructive actions first

**Evidence:** Exact source commit and changed behavior; Focused positive/negative host or candidate integration evidence; Exact changed-source build/lint when applicable; Remaining physical/owner/admission gaps.

**Canonical criteria:** TST-075, TST-076, TST-234, TST-412, TST-413, TST-414, TST-415.
**Findings:** FIND-122.

### RP-039 — Optional OCR and similarity [P3]

Dependencies: RP-010, RP-028, RP-031.

1. Keep similarity advisory
2. admit local-only model only with provenance/license/budget/consent
3. scope and purge derived content

**Acceptance:** Synthetic opt-in fixture distinguishes similarity from duplicates and purges on revoke; measured benefit prerequisite to adoption

**Negative acceptance:** No automatic deletion, hidden download/telemetry or cloud fallback

**Admission:** Optional COULD scope, no adoption without evidence

**Evidence:** Exact source commit and changed behavior; Focused positive/negative host or candidate integration evidence; Exact changed-source build/lint when applicable; Remaining physical/owner/admission gaps.

**Canonical criteria:** TST-049, TST-050, TST-168, TST-237, TST-238, TST-239, TST-360, TST-361, TST-362, TST-363.
**Findings:** FIND-056, FIND-125, FIND-126, FIND-127.

### RP-040 — Privileged operations disposition [P3]

Dependencies: RP-002, RP-004, RP-010.

1. Keep canonical DEFER
2. audit normal package for absent elevation wiring
3. only separately authorized candidate may define isolated privileged adapter

**Acceptance:** Standard APK has no active root/ADB capability; if authorized, exact per-session containment/negative/recovery evidence needed

**Negative acceptance:** No privilege escalation or policy bypass without specific authorization

**Admission:** DEFER; no default implementation

**Evidence:** Exact source commit and changed behavior; Focused positive/negative host or candidate integration evidence; Exact changed-source build/lint when applicable; Remaining physical/owner/admission gaps.

**Canonical criteria:** TST-077, TST-078, TST-231, TST-416, TST-417, TST-418, TST-419.
**Findings:** FIND-119.

## F. Optimization and software closure

### RP-041 — Resource budgets and targeted optimization [P1]

Dependencies: RP-003, RP-005, RP-010, RP-026.

1. Inventory hot paths and resource bounds
2. optimize measured regression without weakening safety
3. prepare fixed workloads and final measurement contract

**Acceptance:** Changed hot path has bounded queue/cache/buffer and comparable host/static evidence; exact APK bytes recorded; physical metrics predefined

**Negative acceptance:** No fabricated RAM/CPU improvement, unnecessary native rewrite or host-as-device claim

**Admission:** Actual performance final

**Evidence:** Exact source commit and changed behavior; Focused positive/negative host or candidate integration evidence; Exact changed-source build/lint when applicable; Remaining physical/owner/admission gaps.

**Canonical criteria:** TST-053, TST-054, TST-093, TST-094, TST-117, TST-167, TST-189, TST-235, TST-371, TST-436, TST-437.
**Findings:** FIND-005, FIND-055, FIND-077, FIND-123.

### RP-042 — Design, accessibility and localization [P1]

Dependencies: RP-010, RP-026.

1. Apply approved brand/semantic roles, responsive panes and focus
2. EN/TR, RTL/confusable display and typed errors
3. lifecycle and picker restoration audit

**Acceptance:** Static and candidate checks preserve raw identity, accessible labels, scalable layouts and safe back/restore; physical 48dp/200%/TalkBack cases tracked

**Negative acceptance:** No persisted picker authority or color-only state

**Admission:** Physical accessibility final

**Evidence:** Exact source commit and changed behavior; Focused positive/negative host or candidate integration evidence; Exact changed-source build/lint when applicable; Remaining physical/owner/admission gaps.

**Canonical criteria:** TST-081, TST-082, TST-083, TST-084, TST-105, TST-106, TST-122, TST-195, TST-196, TST-424, TST-425, TST-426, TST-427, TST-447, TST-448, TST-449.
**Findings:** FIND-010, FIND-083, FIND-084.

### RP-043 — Migrations, update and supply chain [P0]

Dependencies: RP-001, RP-005, RP-010, RP-015.

1. Version settings/journal migrations and rollback
2. verify exact selected graph/toolchain/origin/notice/SBOM and native alignment
3. prepare signing/update

**Acceptance:** Synthetic old/future/corrupt record migration preserves recoverability; exact candidate graph and strict build evidence recorded

**Negative acceptance:** No signer override, silent downgrade, insecure dependency or unapproved release

**Admission:** Owner license/channel/signing required for release

**Evidence:** Exact source commit and changed behavior; Focused positive/negative host or candidate integration evidence; Exact changed-source build/lint when applicable; Remaining physical/owner/admission gaps.

**Canonical criteria:** TST-109, TST-110, TST-112, TST-236, TST-452, TST-453.
**Findings:** FIND-124.

### RP-044 — Typed errors and negative wiring audit [P0]

Dependencies: RP-003, RP-004, RP-010, RP-015, RP-042.

1. Reconcile denied/partial/uncertain errors and retry policy across domains
2. audit hidden unsupported actions and scope
3. add only missing focused regression

**Acceptance:** Every changed admitted workflow has actionable typed outcome; unsupported actions stay gated; no false success

**Negative acceptance:** No blind retry or raw exception/secret leakage

**Admission:** Ordinary software

**Evidence:** Exact source commit and changed behavior; Focused positive/negative host or candidate integration evidence; Exact changed-source build/lint when applicable; Remaining physical/owner/admission gaps.

**Canonical criteria:** TST-103, TST-104, TST-446.
**Findings:** none specifically assigned.

### RP-045 — Software closure and candidate freeze [P0]

Dependencies: RP-001; disposition gate: RP-002, RP-003, RP-004, RP-005, RP-006, RP-007, RP-008, RP-009, RP-010, RP-011, RP-012, RP-013, RP-014, RP-015, RP-016, RP-017, RP-018, RP-019, RP-020, RP-021, RP-022, RP-023, RP-024, RP-025, RP-026, RP-027, RP-028, RP-029, RP-030, RP-031, RP-032, RP-033, RP-034, RP-035, RP-036, RP-037, RP-038, RP-039, RP-040, RP-041, RP-042, RP-043, RP-044.

1. Review all software branches once
2. reconcile 455 criteria and risks
3. freeze exact source/candidate scope and approved exclusions

**Acceptance:** All included software gates passed, no included critical risk; blocked scope explicitly disabled and owner-approved where required; exact build/lint and hash

**Negative acceptance:** No full-scope pass with blocked required criteria; no feature gate bypass

**Admission:** Disposition gate across all implementation branches, not blanket dependency PASS

**Evidence:** Exact source commit and changed behavior; Focused positive/negative host or candidate integration evidence; Exact changed-source build/lint when applicable; Remaining physical/owner/admission gaps.

**Canonical criteria:** Cross-cutting or shared gate; primary owners unchanged..
**Findings:** none specifically assigned.

## G. Final physical qualification and release

### RP-046 — Final physical device and provider scenarios [P0]

Dependencies: RP-045.

1. Use approved exact candidate and synthetic D1-D6 plus updated handoff
2. test included navigation, previews, copy/recovery and admitted network/Vault/sync
3. record actual outcomes

**Acceptance:** Applicable scenarios have exact device/OS/provider/build/fixture and actual verdict; failed scenarios repaired and retested proportionately

**Negative acceptance:** No host/emulator substituted for required physical evidence; no destructive tests on personal data

**Admission:** Approved devices/endpoints and explicit access required

**Evidence:** Exact source/artifact, actual approved device/OS/provider/fixture identity; Actual scenario outcome and sanitized evidence; Canonical acceptance and finding disposition.

**Canonical criteria:** Cross-cutting or shared gate; primary owners unchanged..
**Findings:** none specifically assigned.

### RP-047 — Final security, accessibility and migration [P0]

Dependencies: RP-045, RP-046.

1. Test grants/revoke, screen/recents, backup/D2D, Keystore, lock, process death, TalkBack/large font/RTL and updates
2. verify actual trust and privacy

**Acceptance:** Actual applicable device evidence and zero unresolved critical included-scope defects; missing environment stays not_run

**Negative acceptance:** No unsupported OEM/power-loss/secure-erasure or hardware security claim

**Admission:** Approved synthetic physical qualification only

**Evidence:** Exact source/artifact, actual approved device/OS/provider/fixture identity; Actual scenario outcome and sanitized evidence; Canonical acceptance and finding disposition.

**Canonical criteria:** Cross-cutting or shared gate; primary owners unchanged..
**Findings:** none specifically assigned.

### RP-048 — Final performance and package measurement [P1]

Dependencies: RP-045, RP-046.

1. Predeclare matched physical device/workload/compilation/thermal/storage conditions
2. measure startup, response/jank, PSS, CPU, verified I/O, APK/install and energy where feasible
3. fix material regressions

**Acceptance:** Raw samples and denominators reproducible; evaluate existing provisional targets or approved evidence-based revisions; no observed ANR/OOM/data loss in tested workload

**Negative acceptance:** No uncontrolled snapshots, emulator physical claim or impossible fixture size

**Admission:** Physical tools/device access required

**Evidence:** Exact source/artifact, actual approved device/OS/provider/fixture identity; Actual scenario outcome and sanitized evidence; Canonical acceptance and finding disposition.

**Canonical criteria:** Cross-cutting or shared gate; primary owners unchanged..
**Findings:** none specifically assigned.

### RP-049 — Release acceptance and signing [P0]

Dependencies: RP-002, RP-045, RP-046, RP-047, RP-048.

1. Reconcile all 455 criteria and critical risks
2. require owner-approved channel/license/signing lineage
3. exact release candidate, SBOM/notices/hash and update evidence

**Acceptance:** Included required criteria passed with exact evidence; optional/unsupported scope explicitly approved/disabled; WP-11 gate only when canonical obligations met

**Negative acceptance:** No full original scope claim on not_run required criteria, unsigned release or unauthorized publication

**Admission:** Owner authorization required; no public release by this plan

**Evidence:** Exact source/artifact, actual approved device/OS/provider/fixture identity; Actual scenario outcome and sanitized evidence; Canonical acceptance and finding disposition.

**Canonical criteria:** Cross-cutting or shared gate; primary owners unchanged..
**Findings:** none specifically assigned.

## H. Maintenance

### RP-050 — Maintenance and evolution [P1]

Dependencies: RP-049.

1. Document versioned update/migration/rollback and targeted regression
2. dependency/advisory refresh
3. handoff exact release and known limitations

**Acceptance:** WP-12 exit includes reproducible update/rollback, security refresh and prioritized defects with exact evidence and next action

**Negative acceptance:** No continuous monitoring claim without infrastructure, silent upgrade or paid runner

**Admission:** Only after WP-11 accepted

**Evidence:** Versioned maintenance artifacts and exact accepted release baseline; Targeted regression/update procedure.

**Canonical criteria:** Cross-cutting or shared gate; primary owners unchanged..
**Findings:** none specifically assigned.

## Five review passes

| Pass | Focus | Result |
|---|---|---|
| 1 | Coverage and deduplication | 455 unique primary requirement assignments. |
| 2 | Dependency and execution order | Acyclic dependency graph; software freeze before final physical qualification. |
| 3 | Critical risk and safety | All findings traced; no unqualified destructive or crypto activation. |
| 4 | Acceptance and evidence | All 455 original acceptance criteria preserved and linked; 50 actionable task acceptances. |
| 5 | Final consistency and handoff | Final structural self-review complete; exact checkout validation still required. |

Detailed actual corrections in the machine register. Same-agent structured review is not independent assurance. No app source changed or physical test executed in this planning revision.
