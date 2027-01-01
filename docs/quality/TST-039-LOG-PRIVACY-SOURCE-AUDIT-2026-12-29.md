# TST-039 — logging/privacy source audit (2026-12-29)

## Outcome

**No direct product evidence; TST-039 remains `not_run` and unmatched.**

A focused read-only source review was performed to avoid creating a synthetic logging feature merely to satisfy a test.

## Reviewed source scope

The following security- and data-sensitive entry points were read at application source `36f87296c516315f79f846548ad4108bae60d35a`:

- `MainActivity.kt`, `ConnectActivity.kt`
- `PeerDiscovery.kt`, `PeerPairingActivity.kt`, `PeerTransferActivity.kt`
- `VaultInspectionActivity.kt`
- `AndroidVaultDeviceKeyStore.kt`, `AppPeerTrust.kt`, `AppVaultRecords.kt`
- `VaultDeviceKeys.kt`, `VaultRecoveryFiles.kt`
- `PeerTransferSession.kt`, `PeerTrustStore.kt`
- `DavSession.kt`, `SftpBrowserSession.kt`, `SmbBrowserSession.kt`
- `app/build.gradle.kts`, `app/src/main/AndroidManifest.xml`

Within those files, the following explicit logging/diagnostic sinks were not found: Android `Log.v/d/i/w/e/wtf`, `System.out/err`, `printStackTrace()`, Timber, Crashlytics, Sentry, SLF4J and java.util.logging. The app module build file declares JUnit as the only explicit app dependency; no logging/telemetry SDK is declared there. Standard manifest has no permission declarations.

GitHub code-search queries for `Log.v`, `printStackTrace`, `System.out.println`, `localizedMessage`, `BuildConfig.DEBUG`, and `exception.message` returned zero indexed matches; the GitHub search API marked results incomplete. These search results are therefore corroborative only, not proof of repository-wide absence.

## Interpretation / limits

- The sampled review does not establish that every source, transitive SDK, OS diagnostic, provider, crash report or OEM component is log-free.
- No redaction test can truthfully be claimed for a diagnostic sink that was not found.
- Do not log or serialize credentials, recovery codes, vault keys/derivatives, plaintext document content, raw SAF URIs, private paths, peer pairing secrets, or full exception messages from sensitive operations.
- If a future diagnostic sink is introduced, use a typed allowlist of non-sensitive event codes and bounded numeric metadata; never pass raw exception messages or user-controlled strings.
- TST-039 remains blocked/unmatched pending a complete repository-wide logging/telemetry inventory and either an owner-approved not-applicable decision (if no sinks exist) or focused redaction tests (if sinks exist).

## Next action

Complete the repository-wide source and dependency inventory, including build plugins and transitive runtime dependencies; then determine whether TST-039 is applicable. No implementation or product status was changed in this audit.

## 2027-01-02 — exact tracked application source inventory

[Planning CI 53205358769](https://github.com/decopa-eng/Filerion/actions/runs/53205358769), job 164761688678, succeeded on `d478f36fbcd0f336e7b37c5670b94c9102be56d8`. The read-only lexical inventory verified 187 tracked app source/config blobs (1,553,758 bytes) against Git, inventory SHA-256 `88d0148470fb641bf9cafae7ac41be41a05ebece71ee70e88d5c5056b197bb54`, zero candidates under its declared rules. Detector sentinels passed; no runtime redaction test. Excludes tests, build outputs, third-party bytecode, OS and provider logging. The earlier sampled source scope is superseded for this exact lexical inventory only. Selected historical runtime JARs are Kotlin stdlib and JetBrains annotations; complete current runtime scope and dependency logging disposition still open. TST-039 remains unmatched/not_run. No duplicate source scan requested.

## 2027-01-02 — exact historical runtime JAR reference inventory

[Passive CI 53208261536](https://github.com/decopa-eng/Filerion/actions/runs/53208261536), job 164770902965, and Planning 53208261407 passed. [Machine receipt](RUNTIME-LOG-REFERENCES-53208261536.json). All 1,027 class entries of the two previously pinned runtime JARs were inspected: Annotations 32 classes with zero candidates; Kotlin stdlib 995 classes with two candidates, `kotlin/ExceptionsKt__ExceptionsKt.class` (stack trace output reference) and `kotlin/io/ConsoleKt.class` (System console field and print output references). No listed telemetry/Android logger references. This is constant-pool reference presence, not executed logging or data-flow analysis; no claim of no indirect calls or full current graph coverage. Prior app lexical inventory had zero candidates. Do not repeat these same scans absent a changed scope. TST-039 remains not_run, OS/provider/runtime behavior and applicability review remain open.
