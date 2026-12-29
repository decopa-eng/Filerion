# Security verification matrix — discovery proposal

Based on MASVS eight control categories and MASTG test catalog (SRC-258/259), not a certification checklist result. Every product test remains pending; exact test IDs/revisions and evidence artifacts must be pinned at WP-02/WP-11. Same-agent review is not an independent security audit.

| Control group | FILERION risk and minimum test scope |
|---|---|
| STORAGE | Cache/index/vault metadata, logs, backup exclusions, temp export, journal replay and secret redaction |
| CRYPTO | Reviewed primitives, wrong key/context, authenticated completeness, freshness, nonce limits, key loss and recovery |
| AUTH | App lock vs vault, session expiry/revoke, explicit destructive consent, per-account and profile isolation |
| NETWORK | TLS/SSH/SMB peer identity, downgrade, certificate change, scoped tokens, redirects and local server authorization |
| PLATFORM | Manifest export, URI grants, permission changes, cross-profile rules, intent input and clipboard/screenshots (MASTG-TEST-0289 lead) |
| CODE | Bounded parsers, safe paths, dependency updates, resource limits, malformed inputs, property tests and native sanitizers if used |
| RESILIENCE | Signed updates and continuity, compromised/rooted device threat disclosure, no anti-debugging claim of perfect protection |
| PRIVACY | Data minimization, no hidden telemetry, scope-aware index/derivative purge, explicit network and sharing, redacted diagnostics |

Supply chain: exact versions and full commit SHA for actions, trusted checksum/signature bootstrap, dependency locking and repository allowlist, source/binary license notices, SBOM from resolved release graph including native and build tools as appropriate, version-specific OSV/GHSA/advisory review, documented vulnerability decisions, independent provenance and reproducibility comparison where feasible. SLSA 1.2 tracks are references, no level claim. Read-only default CI token, isolated trusted release path, no secrets/untrusted PR execution, no paid runner or signing service selected. Release keys separate from vault and upload keys; offline recovery and signing lineage/channel continuity tests; no signing key generated or transferred.

Test strategy: pure contract/property tests, synthetic negative and process interruption fixtures, instrumented Android tests, physical USB/SD/device matrix, parser fuzz targets with resource budgets and sanitizers where relevant, regression corpus from minimized safe test cases. Do not upload private files or credentials. Document environment, seed/input digest, tool versions, failures and reproducibility. Any critical unresolved safety/security issue blocks affected feature/release. FIND-062/087 remain open until exact checkout validator verification and durable fixture improvements; prior projection run is not a full clone. No production scans, fuzzing, certification, release or independent audit executed in this research pass.


## TST-286 profile isolation supplement — 2026-12-29

Profile isolation is an explicit AUTH/PLATFORM/STORAGE boundary, not a tab or folder feature. Require opaque profile identity, independent per-profile data/index ownership, source grant/version/session binding, revoke invalidation, no cross-profile cache/search/clipboard leakage, atomic index publication and deletion isolation. The product semantics must first be selected (app-local vs Android OS user/work profile vs account/sync). Until then TST-286 remains unmatched/not_run; no security certification claim.
