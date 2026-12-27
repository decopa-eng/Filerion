# Remote provider and protocol matrix — discovery proposal

SRC-228..247 and earlier R-07/R-08 evidence. Every cell is documentary or host model; no provider or library runtime-qualified.

| Protocol | Candidate and security baseline | Operation constraints / residual |
|---|---|---|
| SMB 2.1/3.x | SMBJ DEP-009 lead; verify peer/auth, dialect, signing and encryption policy | No SMB1 or guest fallback; no-replace rename separate from conditional move; Windows/Samba/NAS qualification |
| SSH/SFTP | SSHJ vs maintained JSch DEP-010/011; verify host key through trusted enrollment, strict KEX and modern algorithm policy | Resume/rename/extensions vary; changed host key blocks, SCP deferred; no shell execution needed |
| FTPS | Explicit TLS, secure control AND data; library unselected | Passive/active/NAT behavior, certificate, redirect and TLS policy; FTP plaintext disabled |
| WebDAV/HTTPS | RFC 4918, bounded safe XML, no DTD/external entities; TLS hostname validation | Parse 207 per item; explicitly Overwrite:F when no-replace required, lock and ETag scope conditional |
| mDNS/DNS-SD | Android NSD with current network grant, minimal advertisements | Discovery is not trust, verify peer independently; IPv4/IPv6/link scope, VPN and network transitions |
| NFS/SCP/DLNA | Deferred feasibility; NFS replay constraints SRC-217, SCP legacy and DLNA streaming separate | No generic security, filesystem or seek guarantee; read-only DLNA lead, no selection |
| Wireless transfer / file server | Explicit opt-in local HTTPS/WebDAV or paired transfer; authenticated scoped sessions, short expiry, no background listener by default | No Internet exposure/UPnP port mapping, no unauthenticated write, deny traversal, revoke on session stop; TLS trust enrollment and implementation open |

| Cloud | Identity and representation | Upload and synchronization obligations |
|---|---|---|
| Google Drive | Account/drive/file ID; blob vs Workspace export, scopes and restricted review | Server Range and expiry; per-drive change cursor, no full-drive promise with per-file scope |
| OneDrive | Tenant/account/drive/item, eTag/cTag | Secret upload URL, missing ranges and final conflict, delta nextLink/deltaLink, 410 reset |
| Dropbox | Account/namespace/object/revision, provider content hash | Session offsets, 409 reset, 429 Retry-After, namespace contention; no hash algorithm conflation |
| Nextcloud | Instance/account/path or stable ID if exposed, ETag | Discover server version and DAV capabilities, v2 chunks and final MOVE, expiry/quota; no uniform backend guarantee |
| S3-compatible | Endpoint/account/bucket/key/version where enabled, checksum algorithm and scope | Multipart parts, parse complete result incl embedded error, conditional mutation, reconcile lost response; compatible servers may differ |

Cross-cutting policy: external browser OAuth + PKCE, validate state/redirect and issuer as applicable; no embedded client secret as proof of identity. Serialize refresh per account, use provider-supported rotation/sender constraints, secure storage and revocation; no silent retry on account change. Session URLs, tokens, credentials, filenames and diagnostics redacted as appropriate. Separate discovery, authentication, authorization, content identity, integrity, durability and mutation acknowledgement. Offline content explicit opt-in and scope-bound. No silent destructive sync; stale cursors or incomplete listing trigger reconciliation, not inferred deletions. Rate limits, cost and terms must be verified before user operations, no paid calls authorized by research. No live account, device, network service or SDK adopted.

Required WP-02/07/09/11 tests: invalid/changed host, certificate expiry, downgrade, denial, VPN/IPv6/link switch, stale grant, reconnect, partial 207/embedded error, malformed/oversized XML, redirect credential isolation, lost ACK, stale versions, missing chunks/offset, reset/replay, offline conflicts, scope revocation, rate limits, quota, metered network, credential cleanup and remote streaming range/seek. Preserve source unless SafeCore proof; no universal remote transaction.

2026-12-27 follow-through: see [remote provider admission](../project/CONNECT-REMOTE-ADMISSION.md) for exact candidate leads and SFTP-first implementation decision; no candidate adopted.
