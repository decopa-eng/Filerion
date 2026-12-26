# Archive capability matrix — discovery proposal

All cells are candidate scope, not supported product features. Sources SRC-089..092, 142..146, 153..157, 160..164, 219..227; DEP-006..008 remain unadopted.

| Family | Candidate operations | Limits / candidate library |
|---|---|---|
| ZIP/ZIP64 | List, extract, create; AES and split variant conditional | Zip4j v2.12.0 source claims, Commons Compress and platform ZIP; exact binary, CRC/authentication, split order, method and metadata tests |
| 7z | List/extract/create unencrypted candidate | Commons Compress seekable and solid archive limitations; encrypted read conditional, encrypted creation not promised; native alternatives require measured benefit |
| TAR | List/extract/create | Commons Compress or libarchive; link/sparse/long-name and special-file policies; no default special-file creation |
| gzip/bzip2/xz/zstd/LZ4 | Single-stream compression/decompression; tar combinations separate | Exact codecs/dependencies and direction support; bounded output, nested-depth limits |
| RAR/RAR5 | Read-only candidate | libarchive or independently cleared alternative; encrypted/multipart unknown; no RAR writer; unRAR terms not accepted by inference |
| ISO/CAB | Read-only candidate | Native or dedicated parser feasibility; no disk mounting/raw writes |
| APK/JAR | Read-only browsing by default | ZIP representation does not imply package authenticity; editing may invalidate signatures, defer to APK policy |

Default extraction: no automatic nested opening, no links/special files, explicit collision decisions, bounded private stage, no overwrite without SafeCore, source archive preserved. Legacy ZIP encryption read compatibility only if approved, not default creation. CRC is corruption check, not trust proof. Separate parser allocation and actual expanded byte/time/disk limits. Passwords transient and redacted, authentication failure never publishes output. Unknown size and nonseekable input need bounded staging or explicit unsupported outcome. Exact quotas selected in WP-02, measured in WP-06/11. Test matrix: encrypted/wrong password, multipart missing/wrong order, ZIP64 boundaries, unsupported codec, malformed metadata, compressed expansion, nested depth, duplicate/prefix/case/Unicode, symlink/hardlink/special, truncated and CRC failures, cancellation, real ENOSPC, process death, existing destination, metadata and signature preservation. No selected library or ABI, benchmark, exact binary audit or runtime qualification.
