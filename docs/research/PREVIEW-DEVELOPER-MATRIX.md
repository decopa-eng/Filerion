# Preview/editor and developer-tool capability matrix — discovery proposal

No production support, exact artifact, device decoder or privileged capability accepted.

| Area | Candidate and conservative scope | Mandatory evidence |
|---|---|---|
| FLR-28 Image | Platform ImageDecoder/BitmapFactory, sampled thumbnails, orientation, animated frames bounded | Large/malformed image, pixel budget, HEIF/AVIF/device variation, no hidden cache after revoke |
| FLR-29 Media | Media3/platform MediaCodec candidate; container and codec/profile/DRM/HDR distinguished; native extensions conditional | Local/remote seek, decoder absence, audio/video sync, resource use, codec licensing |
| FLR-30 Document | Isolated PdfRenderer candidate; plain/static EPUB/SVG/HTML only after safe rendering design; Office via explicit external app initially | Scoped seekable input, page/output limits, password, active content disabled, no remote fetch; full office editing deferred |
| FLR-31 Text/code | Strict decoder and explicit encoding/BOM/EOL conversion, bounded incremental editor | Turkish encodings, malformed bytes, large lines, concurrent edit, staged save, cancel; no silent replacement |
| FLR-32 Binary | Bounded read-only hex/range/diff; editing deferred until safe contract | Huge/sparse, nonseekable, integer bounds, stale remote version |
| FLR-33 Database | Isolated read-only snapshot, SQLite driver candidate; trusted_schema OFF where supported, no custom functions/extensions, limited query surface | WAL consistency, malformed DB, schema callbacks, timeout, memory/output, attach/write denial; no source mutation |
| FLR-34 Metadata | ExifInterface candidate, format-specific read/write/scrub; staged original preservation | XMP, thumbnails, GPS, orientation, unknown tags, output decode, supported write matrix; audio/video tags open |
| FLR-35 APK | Inspect package/splits/version, verify signatures distinct from trust; system-approved install; export selected APK set | Required split, signer rotation/multiple signers, mismatch, user cancel, process stop, package visibility, no app-private backup |
| FLR-39 Root | Optional explicitly authorized bridge separate from normal app; off by default; Shizuku/ADB/root feasibility | Reboot, revoke, profile/policy, scope, provider identity; no escalation or policy bypass, no auto commands |
| FLR-40 Git | Read-only status/history/diff candidate; JGit vs libgit2 vs narrow parser; mutation after explicit qualification | Untrusted config/hooks/filters, path safety, LFS/submodules disabled by default, stale refs, credentials, large histories, SHA-256 capability, exact release security/license |

Use SafeCore for edits, preserve source version and old target, never equate preview success to full validation. All untrusted input types require budgets and least privilege; no executable documents, macros, network content, shell or repository-provided helpers automatically run. Exact stable dependency/license, Android driver and resource comparisons at WP-02, WP-06/10/11; unsupported capabilities stay disabled. JGit DEP-013 EDL v1.0 root notice and libgit2 DEP-014 GPL v2 with link exception are only source leads. No imported code, native build or actual Git/APK/device operation.
