# Quality and acceptance gates

For every atomic requirement: REQ ID, originating FLR/CORE and source/decision, explicit preconditions, expected behavior, error/fallback, test IDs, evidence and status. Test evidence includes commit, build variant, environment/device/API, synthetic fixture, steps, expected/actual, logs (redacted), timestamp, result pass/fail/blocked/not-run. No passing status without observed result.

- G0 documentation: unique IDs, resolvable links, dependency/state consistency, owner-approved vs proposed, original brand unchanged, no secrets. Verify committed tree and relevant content.
- G1 research: coverage of topics, sources/licenses and capability limits, negative evidence, contradictions and unknowns; revised plan, evidence-based technical acceptance and resolution or deferral of affected owner decisions before product implementation.
- G2 architecture: threat model, explicit versioned contracts, dependency DAG, provider capability matrix, permissions, data format migrations, recovery invariant, resource budgets and tests.
- G3 correctness: synthetic fault injection for disk full, permission revoke, process kill, power loss simulation, unmount, network drop, concurrent source/target changes, same-object/symlink aliases, retry/idempotency, malformed names, Unicode/case, duplicate and sync conflict. Source removal only when verified and durable destination plus unchanged source can be established; otherwise preserve source and report incomplete move.
- G4 security/privacy: MASVS/MASTG applicability; archive traversal/bomb/link defense, bounded parsers, TLS/SSH identity, secret redaction, credential and vault lifecycle, wrong key/tamper, recovery after device replacement; no unauthorized network, permissions or deletion. High/critical findings block affected release; independent audit separately marked.
- G5 performance: defined reference devices (low/mid/high), release build, cold/warm start P50/P95, PSS, CPU normalization, I/O baselines, thermal/power, 100k listing and large files on suitable volumes, bounded caches, no OOM/ANR, 16KiB native check when applicable. Targets refined at WP-02; no emulator performance claims as device results.
- G6 interoperability/UX: OS/API/OEM matrix, local/SAF/SD/USB/NAS/cloud conditional capability tests, format matrix, accessibility/RTL/Turkish, adaptive UI, keyboard, permissions/revocation, update/migration and restore tests.
- G7 release: dependency license/security/SBOM, signing/update integrity, reproducibility target, regression and physical qualification, no unapproved distribution; owner release authorization.

Review loop terminates at passed applicable gates, explicit blocker or documented deferral; 'perfect' is not testable. No infinite iteration or false 100% claim.

- G8 technology/provenance: compatible pinned stable toolchain, baseline-versus-candidate measurements, native ABI/4 KiB and 16 KiB testing when applicable, FFI safety, transitive license/SBOM and upstream provenance, notices/source obligations, update/rollback and no unreviewed imported code. Same-agent review is not independent assurance.
