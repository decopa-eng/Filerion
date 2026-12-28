# Free runner policy — FIL-DIR-004 (2026-12-26)

Owner authorization: free GitHub runners first, other free options only when insufficient. No paid resources or automatic billing.

## Current environment and cost evidence
Official GitHub [billing and usage](https://docs.github.com/en/actions/concepts/billing-and-usage), [Actions billing](https://docs.github.com/en/billing/concepts/product-billing/github-actions), [runner selection](https://docs.github.com/en/actions/how-tos/write-workflows/choose-where-workflows-run/choose-the-runner-for-a-job) reviewed 2026-12-26: standard hosted runners are free on public repositories; larger runners are billed. Private included quotas may incur charges when exceeded. Existing indexed evidence SRC-351; current policy review links above. No billing account settings inspected or changed.

Inspected nine workflows at 1b340de3e67d006e14bd9fd1c94e8fb26ffe46a7: advisory-details, android-build-spike, dependency-advisory-spike, patch-candidate-screen, patched-build-trial, planning-quality, residual-origin-probe, sdk-feasibility, toolchain-preflight. All use static ubuntu-24.04, public exact repository/main guard, read-only contents, finite timeout 5–20 min, main push/manual dispatch, no external action. No fallback necessary. No paid runner, artifact/cache upload or billing changes selected. Public guard protects job execution, not arbitrary future workflow changes or account-level billing.

## Fallback admission
First reduce unnecessary repetitions, split bounded jobs, use supported standard free Linux/Windows/macOS as needed after reviewing actual platform/cost constraints. If insufficient, record failed capability, official provider terms and zero-cost evidence, resource limits, data retention, isolation, trust and license review; reject credit-only trials, automatic overage, payment-dependent services or exposing credentials/private data. Do not provision persistent personal-host runners or access physical devices without separate authorization. No alternative currently selected. If none qualifies, record blocker rather than spend or reduce acceptance criteria.

## Regression
Conservative static guard verifies the exact reviewed workflow style (static approved runner, exact public-main job guard, read-only token, main trigger, finite timeout, no external actions or risky triggers). It is not a general YAML parser or billing enforcement; any new syntax/workflow/runner requires review and updating the allowlist. Run via planning CI and before authoring changes where possible. It cannot prevent a privileged actor changing the workflow or repository settings, nor guarantee zero costs outside inspected scope. No production build or phase acceptance.

RUN-039 [exact checkout](https://github.com/decopa-eng/Filerion/actions/runs/51993302311) e1ad6f92be790af5fd4a334ffb816545bbb2ab94, job 160756326090: all eight steps passed, 9 workflows and 8 negative runner mutations passed. No alternate provider selected or account billing claim.

RUN-043 evidence recorded; the new metadata-only vendor comparison adds a tenth reviewed standard public Ubuntu workflow to the allowlist. No paid fallback required; actual new policy CI pending.

2026-12-27: twelfth reviewed workflow connect-candidate-review.yml: static standard public Ubuntu, exact main guard, contents read, ten-minute cap, no external actions or artifact uploads. Passive six-coordinate metadata/ZIP/advisory observations only; no candidate execution. Allowlist updated; planning/actual CI pending.

2026-12-27: add thirteenth reviewed workflow connect-graph-review.yml, same static public main/contents-read/Ubuntu guard, 15-minute limit; temporary Gradle configuration and resolution only, no candidate code execution or artifact upload. Actual CI pending.

2026-12-27: add fourteenth reviewed workflow connect-functional-review.yml; standard public Ubuntu/main, contents read, 15-minute timeout, temporary host-only test classpath with pinned and hash-checked JARs, no app dependency or manifest mutation, no artifact uploads. Loopback test code only; no OS network isolation claim. Candidate not adopted.

2026-12-27: add fifteenth reviewed workflow connect-android-review.yml, static public Ubuntu/main guard, contents read, 20-minute cap, temporary candidate packaging and lint, no installation, upload or production adoption. Verify dependency graph and raw/guarded permissions; actual CI pending.

2026-12-27: sixteenth reviewed workflow remote-provider-passive.yml, static standard public Ubuntu/main guard, contents read, seven-minute timeout, exact public checkout, no external action or upload. One bounded passive POM/JAR inventory and OSV batch for three remote-provider candidates. No candidate execution. Actual run 52132974410 passed; planning 52132974420 rejected missing allowlist entry, now corrected without relaxing guard.

2026-12-27: seventeenth reviewed workflow sftp-candidate-review.yml: same public-main/read-only standard Ubuntu guard, seven-minute limit, exact SHA-pinned prior-observed JAR/POM, temporary loopback OpenSSH server only with generated keys and existing disposable runner account, no package installation, account changes, external target, artifact upload or production dependency. sudo only for the temporary server and exact fixture process cleanup. Runner availability and fixture results pending.

SFTP fixture prerequisite correction: if the installed sshd is absent, fetch only the distro openssh-server package using configured APT metadata, inspect package identity, extract under disposable temporary directory; no apt install or service registration. Create/remove /run/sshd only if missing; root-owned real directory required. All network server activity restricted to loopback and fixture account/key. No paid resource.

2026-12-27: eighteenth reviewed workflow sftp-android-review.yml, same public-main read-only standard Ubuntu guard; max 20 minutes, exact public checkout, temporary Android packaging only, hash-pinned local JSch JAR, no new runtime permissions, install, device, release, upload or production dependency. No duplicate JVM fixture or app unit-suite run for packaging-only change.

2026-12-27: nineteenth reviewed workflow ftps-candidate-review.yml, same public-main/read-only standard Ubuntu guard, seven-minute limit, temporary generated TLS certificates and loopback FTP server only, exact Commons Net artifact and new Commons IO observation, bounded two focused fixture checks, no external endpoint, installs, upload or product dependency.

2026-12-27: twentieth reviewed workflow ftps-android-review.yml, same public-main/read-only standard Ubuntu guard, twenty-minute limit. Exact hash-pinned two local JARs, temporary APK, no runtime network permissions, install, device, release, upload, production dependency or repeat of host suite.

2026-12-27: twenty-first reviewed workflow smb-runtime-review.yml, same public-main read-only standard Ubuntu guard, seven-minute timeout. Passive exact POM/JAR and advisory observation for four SMBJ runtime dependencies only; no dependency execution, installation, real SMB endpoint, paid resources or artifact upload.

2026-12-27: twenty-second reviewed workflow smb-transport-gate-review.yml, existing public-main standard Ubuntu read-only guard, seven-minute limit. Fetch five previously hash-observed JARs into temporary directory, compile two candidate files and run synthetic frame/config checks only. No actual SMB server, external target, credentials, artifact upload or product dependency.

2026-12-27: twenty-third reviewed workflow smb-server-fixture-review.yml: static public main standard Ubuntu, read-only contents, 15-minute cap. Authenticated distro Samba packages if absent on disposable runner, temporary policy-rc.d prevents service activation, no system service accepted. Separate network/PID namespace with loopback only; temporary private Samba passdb/config and synthetic read-only share, generated throwaway password, unprivileged Java under sanitized environment, bounded cleanup. No artifact upload, real account password change, paid resource, persistent service or product adoption. Actual capability and success pending CI.

2026-12-27: twenty-fourth reviewed workflow smb-android-compile-review.yml: exact five previously observed JARs, isolated Android Java/Kotlin compilation in temporary tree; no DEX/APK/package distribution while license clearance incomplete, no permissions, device, paid resources, or runtime network target.

2026-12-27: twenty-fifth reviewed workflow smb-graph-license-review.yml, public main, read-only contents, standard Ubuntu, 15-minute cap. Resolve existing Android baseline and exact SMB candidate runtime graph in temporary copies; read exact cached JAR notices and bounded source archives, parent POM and OSV only. No app build, candidate execution, APK, upload or adoption.

2026-12-27: twenty-sixth reviewed workflow smb-provenance-review.yml, public main standard Ubuntu read-only 7-minute limit. Fetch two exact previously observed artifacts (MBassador source JAR and BC binary JAR), one fixed public upstream commit ZIP with bounds, compare Java source bytes and license blob; verify JAR entry signatures using standalone Java verifier without loading candidate classes. No APK, candidate execution, external endpoint, upload or dependency adoption.

2026-12-27: twenty-seventh reviewed workflow smb-publisher-review.yml, public-main standard Ubuntu read-only seven-minute cap. Verify notice blobs and exact BC JAR/POM detached signatures against HTTPS key explicitly linked by official BC download page. Isolated GPG home, no keyserver, execution, package, upload or adoption.

2026-12-27: twenty-eighth reviewed workflow smb-bc-upgrade-review.yml, existing public-main standard Ubuntu read-only seven-minute guard. Passive exact BC 1.87 JAR/POM, detached signatures against previously observed official publisher fingerprint, bounded license text and two direct OSV coordinates. No candidate execution, APK, upload or dependency adoption.

2026-12-27: twenty-ninth reviewed workflow smb-android-package-review.yml, existing public main standard Ubuntu read-only 20-minute cap. Temporary zero-permission debug APK and conservative R8 measurement, exact five JARs and eight notice assets, no new entrypoint, installation, upload, artifact retention or release. R8 runtime remains unqualified; no broad missing-class suppression.

2026-12-27: existing smb-android-package-review.yml now builds temporary isolated SMB LAN UI (INTERNET/ACCESS_LOCAL_NETWORK, no install or network call) on source push; manual dispatch retains zero-permission R8 measurement. Same read-only free Ubuntu guard, no upload or release.

2026-12-27: existing isolated SMB LAN UI package review now expects ACCESS_NETWORK_STATE in addition to INTERNET/ACCESS_LOCAL_NETWORK, solely for exact foreground network approval, no CI LAN connection, install, upload or release; standard app unchanged.

2026-12-28: thirtieth reviewed workflow vault-streaming-review.yml, same public-main read-only standard Ubuntu guard, seven-minute cap. Passive exact Tink Android and JVM 1.24.0 POM/JAR inventory and direct OSV only, no execution, package, upload, install, release or dependency adoption.

2026-12-28: reviewed vault-streaming-graph-review.yml, existing public-main read-only Ubuntu guard, fifteen-minute cap. Resolve baseline and exact Android Tink runtime graph in disposable temporary Gradle copy; inspect selected artifact hashes, source/notice leads and all selected OSV coordinates. No candidate execution, APK, device, upload or adoption.

2026-12-28: vault-streaming-fixture.yml public-main standard Ubuntu read-only ten-minute cap. Exact five observed JARs, local synthetic generated data only, bounded Java heap/time, no annotation processing or user data, no network endpoint beyond dependency fetch, no APK, upload or adoption.

2026-12-28: vault-streaming-adapter.yml reviewed public-main read-only standard Ubuntu guard, twenty-minute cap. Five exact observed candidate JARs; isolated temporary Android Gradle compile and one synthetic JUnit class (three checks). No APK, install, release, upload or production dependency.

2026-12-28: vault-notice-review.yml reviewed public-main read-only hosted Ubuntu, ten-minute cap, passive exact source/binary archives and embedded advisory only; no build, candidate execution, install or upload.

2026-12-28: vault-package-compare.yml public-main read-only hosted Ubuntu, twenty-minute cap, two isolated diagnostic debug APKs; no upload/install/distribution or production dependency.

2026-12-28: vault-origin-review.yml public-main read-only hosted Ubuntu, ten-minute cap, bounded passive source archive comparisons and detached signature packet leads only; no binary execution, build or upload.

2026-12-28: 37th reviewed workflow standard-package-compare.yml, existing public-main standard Ubuntu read-only 20-minute cap, exact accepted app tree verification, temporary paired standard debug builds and lint, physical ZIP byte accounting, same manifest/signing boundaries. No new dependency, permission, upload, install, paid resource or release. CI pending.

2026-12-28: 38th reviewed workflow standard-runtime-review.yml, public-main read-only standard hosted Ubuntu, 15-minute cap. Resolve only existing standard runtime graph, exact source and prior artifact comparison, passive JAR/POM and OSV evidence; no APK, candidate adoption, upload or release.

2026-12-28: 39th reviewed workflow standard-build-review.yml, public-main standard hosted Ubuntu/read-only, 15-minute cap, exact app tree, three explicit build/test resolution graphs and bounded advisory lookup; no build/test repetition or adoption.

2026-12-28: 40th reviewed workflow gradle-security-update.yml, public-main read-only free hosted Ubuntu, 20-minute cap; exact source isolated Gradle 9.9.4 diagnostic and tool input inventory; no upload/install/adoption.

2026-12-28: 41st reviewed workflow patched-gradle-graph.yml, free public-main read-only hosted Ubuntu, 15-minute cap; four selected resolution scopes with differential advisory queries, no APK or test build/adoption.

2026-12-28: 42nd reviewed workflow split-merge-integrity-review.yml, existing exact public-main/read-only standard Ubuntu guard, 20-minute cap. Fetch immutable isolated candidate commit, verify two exact Git blobs and copy only those sources into temporary canonical Gradle project; run one JUnit class (three methods), no full Android suite, APK, install, upload, production dependency or adoption. Local compiler timeouts justify hosted verification. Existing Gradle 9.9.4 development exception applies, no release toolchain claim.

2026-12-29 — WP11-C: exact planning 52407125639 at ecbbc26 passed. Direct Maven Central POM retrieval blocked in web tool and local DNS. Use one scoped passive public standard Ubuntu job (43rd reviewed workflow, seven-minute cap, contents read, exact main guard, no external actions or upload), based on existing reviewed template. Fetch only exact two JAR/POM/source triples from Maven Central HTTPS with strict bounds; require historical JAR byte count and SHA-256 before source inspection. POM coordinates and direct license declarations, selected source header leads and exact MathJVM/UnsignedJVM Git blob comparisons, binary class presence are recorded separately. No source execution, compilation, extraction, signature/publisher proof, full source audit, source-to-binary equivalence, license clearance or distribution claim. Source/JAR paths inspected without emitting code; temporary files cleaned. No Android task or dependency/app change, no product test promotion; normal planning plus this necessary narrow job only. Actual CI pending. No paid infrastructure or device access.

2026-12-29 — WP11-C targeted passive source evidence 64742c0 CI 52408343297/job162113863602 passed (CI 2026-12-28 UTC); exact checkout, six bounded downloads, no build/execute/retained artifact. [Record](docs/quality/RUNTIME-LICENSE-SOURCES-52408343297.json). Both Central JARs match historical SHA-256/size; exact POM declarations Apache-2.0 observed, source archive SHA-256 captured. Annotations: 32 binary classes, 16 selected Java source files with Apache/copyright header leads. Kotlin: 995 classes, 153 collections and 54 time classes, both math/unsigned facades present; 70 selected sources with Apache/copyright header leads, four other notice leads. MathJVM.kt and UnsignedJVM.kt source entries exactly match pinned upstream Git blob IDs. This resolves direct POM/source retrieval blocker, not independent publisher trust, complete source attribution, compiler/source-binary equivalence or APK inclusion. Three prepared texts remain draft; further attribution and approved delivery open. No repeat Android build/host suite; 774/774 latest exact Android evidence unchanged. All 455 product statuses unchanged. Planning 52408343363 success.
