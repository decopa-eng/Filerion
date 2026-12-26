# R-06 / R-07 / R-08 — archive and remote contracts; initial security leads for R-09/R-16

Date: 2026-12-26. Discovery in progress. SRC-089..100; official documentation search excerpts, not implementation or runtime evidence.

## Archive capability and extraction boundary (R-06)
- Separate container (ZIP/7z/TAR/RAR) from compressor (gzip/xz/etc.) and read/list/extract/write/encryption/multipart/random-access capabilities. Commons Compress and libarchive are leads, not adopted dependencies. Full format/version, license, CVE, ABI, resource and corruption matrix remains open.
- Extract into private staging; reject escaping paths, absolute paths, ambiguous normalization/collisions, links and special objects by default. Do not trust archive size declarations or CRC as authenticity. Use bounded input/output, entries, recursion, memory, disk headroom, time, cancellation. Seek-required formats need bounded staging if input is not seekable. Do not publish partial extraction as success.
- Proposed tests: duplicate normalized names, symlink/hardlink, truncated input, wrong password, unsupported method, high expansion, many entries, nonseekable input, disk-full, cancellation, cleanup interruption.

## Network and cloud (R-07/R-08)
- Distinguish discovery, reachability, authentication, authorization and transport protection. Android TLS policy is not universal protocol-library policy. Explicit peer/host identity validation; reject invalid identity or downgrade; no silent trust-all. SMB/SFTP/FTPS/WebDAV/NAS compatibility and library maintenance remain open.
- Native OAuth external user agent and PKCE; account-specific scoped tokens and revocation. Provider consent, quotas, offline behavior, export and cost/terms remain open. No live account access.
- Separate version token, object checksum algorithm, full vs composite checksum and local readback. S3 multipart ETag is not universal MD5. Conditional writes when supported; reconcile uncertain response before retry; abort or clean abandoned multipart sessions with scoped authority. Drive change-feed cursor advances only with durable processed state; full rescan on invalid state. No generic remote atomic-move claim.
- Proposed tests: stale version, lost response, expired token, revoked access, page retry, duplicate changes, partial upload, server certificate change and unavailable remote checksum.

R-09/R-16: preliminary OAuth, path and transport threat leads only; dedicated Keystore, recovery, AEAD, MASVS, supply-chain and test research remains necessary. FIND-044..049. No imported code, approved dependency, live transfer, archive test or benchmark.

## Pass 2 — dependency and advisory shortlist
[Candidate review](R-17-DEPENDENCY-SHORTLIST.md): six pinned root-license/header leads, five pinned metadata files and seven advisory records. Zip4j December 2026 reports, Commons Compress/libarchive parser issues and SSH strict KEX constraints require independent safety policy and version-specific verification. FIND-071..074; no adoption or compatibility claims.

## Pass 3 — R-06 discovery exit
See [archive matrix](ARCHIVE-CAPABILITY-MATRIX.md), [R-06 closure](closures/R-06.md) and [host ZIP probe](experiments/ARCHIVE-STAGING-PROBE.md). SRC-219..227, FIND-098..101. Research only; R-07/R-08 remain in progress.

## Pass 4 — R-07/R-08 research exits
See [remote provider matrix](REMOTE-PROVIDER-MATRIX.md), [R-07 closure](closures/R-07.md), [R-08 closure](closures/R-08.md) and [host cursor probe](experiments/CLOUD-CURSOR-PROBE.md). SRC-228..247, FIND-102..107. Research accepted only; exact SDKs, live account/network and Android tests remain open.
