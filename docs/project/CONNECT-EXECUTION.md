# WP-07 Connect — execution plan

Status: in_progress. Prerequisites WP-04 and WP-05 accepted. Preserve existing SafeCore, G9, permission and publication gates. Basis: docs/research/REMOTE-PROVIDER-MATRIX.md and docs/research/R-06-R-08-ARCHIVE-REMOTE.md. No protocol or dependency adopted by this plan.

1. 07-A: origin/path identity contract and bounded response/parser fixtures, first HTTPS/WebDAV. Separate origin from resource components; TLS-only, no userinfo, no query credentials, no automatic redirects. First slice ASCII DNS and canonical IPv4 only; IPv6/IDN and provider-specific paths remain explicit follow-through.
2. 07-B: reviewed HTTPS transport, platform trust and hostname checks, bounded time/bytes/cancellation, authentication and redaction, loopback synthetic tests before enabling real network access. Do not trust discovery or origin parsing as peer authentication. No trust-all or plaintext fallback.
3. 07-C: read-only WebDAV capability/listing contract, hardened XML (no DTD/external entities), per-item 207 errors, bounded href/identity and origin checks; no mutation.
4. 07-D: explicit authenticated scoped transfer, then SMB/SFTP/FTPS adapters only after exact dependency/license/security review and protocol fixtures; no SMB1/guest/FTP fallback. Discovery separate from trust.
5. 07-E: opt-in local server/paired transfer, short-lived authorization and explicit stop, no background listener or port forwarding by default; no unauthenticated writes. Device/network interoperability is final qualification.
6. 07-F: bounded software acceptance and explicit remaining provider/runtime scope. Cloud and sync stay WP-09; no implicit account or external service calls.

Initial production contract HttpsEndpoint parses only origin strings, normalizes host/default port, rejects ambiguous ports and address syntax, accepts conservative raw portable components, safely builds ASCII request URI, caps depth and encoded length. No network permission, DNS, sockets, credential storage, redirect handling, certificate acceptance or provider I/O in this increment. Ten JVM regression tests (397 cumulative expected). Network transport and provider behavior remain unimplemented. The component restrictions are a conservative first slice, not a universal WebDAV pathname contract.

07-A review: exact three production source blobs verified and compiled locally, 2853/2853 synthetic assertions passed with no network I/O. Reproducer docs/quality/probes/ConnectHarness.kt and evidence docs/quality/CONNECT-ENDPOINT-LOCAL-20261227.json. This establishes only local URI syntax and origin construction, not server identity, TLS, authorization or interoperability. Canonical 397-test Android CI and updated planning CI required.
