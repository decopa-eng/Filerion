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
