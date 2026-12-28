# WP-07 Connect — bounded software review, 2026-12-28

Decision: ACCEPTED only at bounded software scope, exact source bd3b1b675b29efcd5dd1eba7e1b1c228854e2c20, consistent with prior WP-04/05/06 phase acceptance and FIL-DIR-005/006/007. Same-agent review, not independent assurance. Original feature, requirement and product-test scope is not declared complete. The standard application remains offline; network capability is compiled and packaged in a separate permission-gated diagnostic application.

[Exact Foundation and Connect candidate evidence](../quality/CONNECT-BUILD-52247847975.json): run 52247847975/job161571961587 success, 664/664 host tests, 72 reports, zero failures/errors/skips, lint, signed standard debug APK 4043872 bytes (zero permissions), signed isolated Connect debug APK 4043976 bytes (INTERNET and ACCESS_LOCAL_NETWORK only). Planning 52247847988 passed. Device runtime and release not run. No APK delivery or install.

| Slice | Bounded disposition and evidence |
|---|---|
| 07-A/B HTTPS | Canonical bounded endpoint and platform TLS/hostname validation, strict framing, no redirect and cancellable foreground I/O; [transport](../quality/CONNECT-BUILD-52060801615.json), [authentication](../quality/CONNECT-BUILD-52062709273.json). |
| 07-C WebDAV | Read-only bounded listing/navigation and verified private staging; no mutation or universal RFC interoperability. |
| 07-D SFTP | Isolated public-key [localhost fixture](../quality/SFTP-CANDIDATE-52137428483.json), [LAN diagnostic APK](../quality/SFTP-ANDROID-52137755564.json); no product import. |
| 07-D FTPS | Isolated explicit TLS [loopback fixture](../quality/FTPS-CANDIDATE-52141632154.json), [LAN diagnostic APK](../quality/FTPS-ANDROID-52142310639.json); no product import. |
| 07-D SMB | [Authenticated frame gate](../quality/SMB-TRANSPORT-GATE-52161839437.json), [encrypted actual SMB3.1.1 server fixture](../quality/SMB-SERVER-52161839305.json), [Android compile/graph](../quality/SMB-ANDROID-COMPILE-52161839353.json), [isolated LAN APK](../quality/SMB-ANDROID-LAN-52167506093.json); no product import. |
| 07-E peer transfer/server | One-shot pinned TLS 1.3 peer exchange, manual IPv4 and opt-in discovery, selected-interface subnet check, explicit consent, private stage/save/recovery, progress and terminal cancellation; [socket opening](../quality/CONNECT-BUILD-52126258119.json), [discovery](../quality/CONNECT-BUILD-52133248658.json), [progress](../quality/CONNECT-BUILD-52246195163.json). Not a general browser/WebDAV server. |
| 07-F review | Exact current Android compile/lint/host regression and candidate permission audit passed; residuals below remain open. |

Prior linked results are historical exact revisions, verified from the evidence records, not rerun or asserted to be the final APK.

## Remaining scope and gates
- FLR-11/12/14/15/16 remain proposed, not accepted as complete. No production network activation. Device permission, routing/VPN, Android Keystore, DNS-SD, actual LAN transfer, provider/UI/picker runtime and performance are final qualification. Same-subnet checks do not prove actual route or trust.
- SFTP/FTPS/SMB require exact origin/license/notice/security admission, graph and current-source Android integration before production use. DEP-009/011/015 and other related candidates remain non-adopted. Prior failures retained. No insecure fallback, public exposure, background listener or destructive remote writes.
- Browser transfer, general HTTPS/WebDAV server, QR pairing, remote media/range streaming, IPv6/routed peer, broader provider compatibility, resumable/multi-file transfer and reconnection are unimplemented/deferred capabilities, not tests passed. Revisit before enabling each affected feature.
- WP-08 remains in_progress: Tink production dependency and format admission unresolved; source-built alternative not executed. WP-09 and WP-10 remain pending on WP-08. Future network work must preserve admission gates and cannot assume production Connect connectivity. No dependency DAG change.
- No further Connect test rerun without changed behavior or regression risk. Next focus WP-08 achievable software and finite admission decision. Device/release and independent assurance remain open.
