# WP-03 — practical Foundation execution

Status: in progress. Exact rev 2.0 planning CI passed (52013912924, job 160822418690), 8/8. FND-01/FND-02 initial source authored; actual build, lint and unit tests pending.

| Task | Deliverable | Exit evidence |
|---|---|---|
| FND-01 | Minimal original Android project and runnable shell, Trust Blue, Turkish/English | Debug build, lint, launch/smoke where feasible; no broad grants/network |
| FND-02 | Pure Kotlin typed identity, capability, scoped grant and failure contracts | Executed wrong-scope, stale generation, unknown identity and unsupported capability tests |
| FND-03 | Operation intent/journal contract, resource budgets and safe defaults | Executed negative/recovery model tests; no destructive adapter |
| FND-04 | Minimal module wiring and Foundation qualification | Build/test, architecture, initial resource baseline, explicit blockers |
| FND-05 | Mandatory WP-13/G9 | Actual Foundation evidence and rev 3.0+ before WP-04 |

Use existing free CI. Prefer original minimal platform code. No speculative upgrades or unrelated experiments. First useful APK is a development artifact, not release; device-only tests remain not_run if unavailable. No real deletion, root, account access, cloud transfer or publishing.

## Initial implementation
Original Kotlin platform Activity and native Views for first runnable development shell (no optional UI libraries, reversible choice; Compose remains a later qualified UI option). API29/37 TC-A evaluation, provisional application ID com.decopa.filerion, debug-only. Sample folders/files clearly labeled; no actual storage access, root, network, write/delete or broad permissions. Scoped read identity/grant contracts in separate Kotlin package; JUnit 4.13.2 test-only dependency, no production admission. Build script checks exact SDK/Gradle pins, builds debug APK, runs unit tests/lint and checks package/permissions. No release upload or publishing. Actual device launch remains not_run. FND-03/04 and G9 remain open.

## First build correction
RUN 52014736031 rejected Kotlin compile due to background/foreground View property shadowing; no APK or test results. Corrected color names and sample back navigation. FND-03 initial pure CopyProgress and ByteBudget models added with 14 tests (22 total). Uncertain publishing is terminal pending external reconciliation; no actual verification, storage mutation or persistent journal implied. Actual rerun pending; no phase acceptance.

Foundation CI 52015536854/job160827591647: assembleDebug and testDebugUnitTest succeeded, lintDebug failed on GestureBackNavigation at MainActivity.onBackPressed. Exact test totals/APK metadata not emitted because previous script checked them after lint. Corrected back handling: API33+ platform callback only in nested sample folder, removed on home/destroy, legacy override limited to API29–32 with method-local lint exception; global lint remains strict. Explicit manifest opt-in; no new library. Report and validate unit totals immediately after unit task. New CI pending, device navigation not_run. See https://developer.android.com/guide/navigation/custom-back/predictive-back-gesture and https://developer.android.com/reference/android/window/OnBackInvokedCallback .

Foundation CI 52016382903/job160830289463 succeeded: debug build, 22/22 host JVM tests, lint, APK signature and zero permissions; APK 2808086 bytes, SHA-256 a6f01f7c81344d9a867b2b4ec258c29da72c6c6aa51fa722a740ff258fac679c. Evidence docs/quality/FOUNDATION-BUILD-52016382903.json. FND-03 single-owner app-private checkpoint store authored: bounded canonical record, revision checks, atomic replacement, file force, readback and unresolved publish model; eight additional JVM tests (30 total). Not wired to user file operations; no directory-durability, multi-process or device/power-loss qualification. Exact new CI pending; WP-03 remains in progress; no WP-04 work or product acceptance.

## Bounded Foundation acceptance — 2026-12-27
Pinned source 875e5cddb2d321b95f4df293d0d896347bddfdb0; [CI evidence](../quality/FOUNDATION-BUILD-52017265260.json), 30/30 JVM tests, zero failures/errors/skips, lint, debug signature, 2817138-byte APK, zero permissions. All FND-01..04 baseline deliverables present at initial contract/model level; no production provider or storage mutation exposed. Original palette/slogan retained; vector placeholder is not the approved final logo asset. Single-owner checkpoint model is not approved for external effects or multiple writers; directory durability, intent/source/target binding and actual effect reconciliation are WP-04 requirements before mutation. Device UI, accessibility, benchmarks and release checks remain unexecuted. No critical WP-03 requirement exists in the register; all 18 critical protocols retain open status for affected features. This acceptance is same-agent and bounded, not independent assurance. FND-05 handled by separate WP-13 record.
