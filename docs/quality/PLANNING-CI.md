# Exact-checkout planning CI — 2026-12-26

Baseline 734cfacea389f1bdc7b90b18ec6168c1ecb72d4a. The public FILERION repository is confirmed public by repository metadata. GitHub standard hosted runner usage is free for public repositories (https://docs.github.com/en/actions/concepts/billing-and-usage, checked 2026-12-26); larger runners, private usage, caches, artifacts and paid services are not selected. No change to repository settings, secrets, branch protection or release. If repository becomes private, job condition prevents execution on private events; recheck billing policy before changing configuration.

[Planning workflow](../../.github/workflows/planning-quality.yml): main push for planning files or manual main dispatch only, repository/branch/public checks, standard ubuntu-24.04, read-only contents permission, five-minute timeout, cancel superseded runs. Public Git fetch of exact triggering SHA without credential helper; verify checkout and tracked-file integrity. No external action, package install, cache, artifact upload, signing key, device, or untrusted PR execution. Runner image/tool versions are reported rather than frozen; this is planning validation, not reproducible product build.

Python regression changes: previous tests for premature WP-01 acceptance and R-20 prerequisite were skipped when discovery became accepted. New test fixtures deliberately make R-21 pending and set R-20 appropriately so both errors remain exercised after WP-01 acceptance. Original 13 negative cases retained, no production source or product test modified.

Status at authoring: workflow authored, remote execution not yet observed. Record actual run URL, head SHA, jobs/logs and results separately when available; absence of run is not a pass. Local Git DNS failure persists. No Android toolchain, Maven artifacts, SDK, app build or runtime acceptance. WP-02/R-20 remains in progress; both mandatory replans remain enforced.

Reproduce: `python3 -B scripts/validate_project.py`, `python3 -B scripts/test_validate_project.py`, `node scripts/validate_synthesis.mjs --self-test` on the exact commit.

## RUN-001 — observed result

[Run 51980961740](https://github.com/decopa-eng/Filerion/actions/runs/51980961740), job 160717076390, completed success. Logs explicitly verify checkout 746ce43172fa73696d6c6652f855c03d9f8c503f; Ubuntu 24.04.5 image 20261129.29.1, Python 3.12.3, Node 22.23.5, Git 2.56.1, Linux 7.0.0-1018-aws. Read-only token, all 8 steps successful. Canonical registries: 14 WP, 21 topics, 349 sources, 138 findings, 14 dependency candidates, 2 ADRs. Python baseline plus 13 rejected mutations; Node 250 REQ, 250 TST, 138 findings, 56 areas, 25 modules, 18 critical, 24 rejected mutations; zero product tests passed. Final tracked diff clean. Separate local Python 3.13.5 test with identical script blob IDs (validator 1520671e15935329d4d363de709f1ae95037acbb; regression f25e3a25e5a0c18664c70ad75635c7690b14c02e) passed baseline +13 on each of two controlled projections (190 sources/84 findings, discovery in-progress and simulated accepted); these are not exact checkout runs. FIND-062/FIND-087 resolved at planning level only via SRC-350; TST records remain not_run as product plan records. Exact checkout blocker resolved at this pinned commit. Continue verifying future commits; no Android build or independent audit.

## RUN-003 — second exact checkout

[Run 51981702385](https://github.com/decopa-eng/Filerion/actions/runs/51981702385), job 160719437848, exact checkout 9d1a0ec5c1ee482b22238317a06264daf3f31474. All 8 steps successful, clean tracked diff. Ubuntu 24.04.5, Python3.12.3, Node22.23.5, Git2.56.1, Linux7.0.0-1020-azure. 351 sources, 138 findings, 14 WP, 21 topics, 14 dependency candidates, 2 ADRs. Baseline plus 13 Python and 24 Node rejected mutations; 250 REQ/TST, 56 areas, 25 modules, 18 critical protocols, 141 context-only. Zero product tests passed. SRC-353; no independent audit or product acceptance. Subsequent record-only commits require their own validation.

## RUN-013 — sixth exact planning checkout
[Run 51983464107](https://github.com/decopa-eng/Filerion/actions/runs/51983464107), job 160725051937, 058f8a78ee24384108be2ab416325536f6752ff0. 353 sources, 138 findings at this tested commit, Python13 + Node24 rejected mutations, 250 REQ/TST, zero product tests. Success; record-only follow-up must be validated separately.
