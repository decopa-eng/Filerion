# Exact-checkout planning CI — 2026-12-26

Baseline 734cfacea389f1bdc7b90b18ec6168c1ecb72d4a. The public FILERION repository is confirmed public by repository metadata. GitHub standard hosted runner usage is free for public repositories (https://docs.github.com/en/actions/concepts/billing-and-usage, checked 2026-12-26); larger runners, private usage, caches, artifacts and paid services are not selected. No change to repository settings, secrets, branch protection or release. If repository becomes private, job condition prevents execution on private events; recheck billing policy before changing configuration.

[Planning workflow](../../.github/workflows/planning-quality.yml): main push for planning files or manual main dispatch only, repository/branch/public checks, standard ubuntu-24.04, read-only contents permission, five-minute timeout, cancel superseded runs. Public Git fetch of exact triggering SHA without credential helper; verify checkout and tracked-file integrity. No external action, package install, cache, artifact upload, signing key, device, or untrusted PR execution. Runner image/tool versions are reported rather than frozen; this is planning validation, not reproducible product build.

Python regression changes: previous tests for premature WP-01 acceptance and R-20 prerequisite were skipped when discovery became accepted. New test fixtures deliberately make R-21 pending and set R-20 appropriately so both errors remain exercised after WP-01 acceptance. Original 13 negative cases retained, no production source or product test modified.

Status at authoring: workflow authored, remote execution not yet observed. Record actual run URL, head SHA, jobs/logs and results separately when available; absence of run is not a pass. Local Git DNS failure persists. No Android toolchain, Maven artifacts, SDK, app build or runtime acceptance. WP-02/R-20 remains in progress; both mandatory replans remain enforced.

Reproduce: `python3 -B scripts/validate_project.py`, `python3 -B scripts/test_validate_project.py`, `node scripts/validate_synthesis.mjs --self-test` on the exact commit.
