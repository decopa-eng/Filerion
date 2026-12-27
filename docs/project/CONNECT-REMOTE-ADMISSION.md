# WP-07-D — remote provider implementation order

2026-12-27. FIL-DIR-007: a single targeted comparison instead of repeating historical dependency research.

| Provider | Exact first candidate | Basis and limitation |
|---|---|---|
| SFTP | com.github.mwiede:jsch:2.28.9 (DEP-011) | Maven Central record and upstream release list; small pure-Java SSH client lead; BSD-style license and exact JAR/transitives still unverified. |
| SMB | com.hierynomus:smbj:0.15.0 (DEP-009) | Upstream signed release record; published Maven coordinate must be verified, Bouncy Castle and other transitives require review. |
| FTPS | commons-net:commons-net:3.13.0 (new research lead, not admitted) | Apache release 2026-03-15, documented FTPS support, Java 8+, Apache-2.0 lead; direct runtime dependency inventory and secure data-channel policy need qualification. |

Sources (observed 2026-12-27): https://central.sonatype.com/artifact/com.github.mwiede/jsch ; https://github.com/mwiede/jsch/releases ; https://github.com/hierynomus/smbj/releases ; https://commons.apache.org/proper/commons-net/dependency-info.html ; https://commons.apache.org/proper/commons-net/security.html . Maven Central visibility for SMBJ 0.15.0 is not assumed from the GitHub release; alternate mirrors are not automatically trusted.

Decision: start SFTP with the exact host/key/account/root approval boundary, then qualify the pinned artifact and Android compatibility before connecting. No automatic TOFU, host-key bypass, legacy KEX, shell, SCP, silent retry, write, or unbounded listing. The remote lexical root is not a symlink containment guarantee. Library runtime cannot be enabled until it provides exact host-key verification before credential transmission, modern algorithm/strict KEX policy, bounded I/O, no-follow or otherwise verified path identity, and safe private staging. SMB requires SMB2/3, signing and encryption policy and explicit credentials; FTPS requires explicit AUTH TLS, hostname and platform trust, PBSZ 0/PROT P, same-server passive data channel, no plaintext fallback. 

Passive runner performs one exact POM/JAR fetch and archive inventory per candidate plus one OSV query batch. Direct observations are not publisher signature verification, complete transitive review, binary admission, or vulnerability-free certification. Reuse existing bounded retrieval/ZIP/advisory helpers. After results, resolve only the selected candidate's effective graph, inspect exact license texts and applicable advisory ranges, then one isolated host/build integration with a controlled protocol fixture. No repeat of unrelated OkHttp experiments. No third-party code or binary is added to app build by this increment.

## Observed result
Remote provider passive CI 52132974410/job161203921796 passed 3/3 exact POM/JAR observations, 3 direct OSV queries with no matches at observation. JSch 2.28.9 JAR 719007 B, no literal direct dependencies, three embedded BSD/ISC license leads; SMBJ 0.15.0 JAR 683808 B, four literal runtime dependencies including BC 1.85.2, no embedded license/notice leads; Commons Net 3.13.0 JAR 337311 B, commons-io 2.21.0 direct compile lead, parent POM and license/notice entries. No publisher signature verified, no effective graph, no license clearance/adoption. SFTP first remains appropriate. Next: exact JSch license text and selected effective graph, then isolated authenticated SFTP fixture. No need to rerun passive comparison.
