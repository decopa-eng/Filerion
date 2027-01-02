# TST-286 — profile and private-data isolation design gate

**Date:** 2026-12-29  
**Status:** owner selected option A on 2027-01-02; architecture and implementation gates remain open  
**Product test status:** `not_run`  
**Evidence status:** unmatched direct evidence  
**Scope:** WP-05 / FLR-06

## 1. Finding

The current application has Explorer navigation tabs and independently scoped vault, copy-workspace and peer-trust owners. These are not user/profile identities. The reviewed application sources do not establish an immutable profile identifier, a profile catalog, profile-bound grants, profile-owned indexes or profile-scoped vault key envelopes.

The product test TST-286 requires at least two profiles, opted-in text, a vault item, a changed source object, revoked grant and interrupted index update. It cannot be honestly passed by reusing tab IDs, root fingerprints, vault IDs or Android OS user IDs as application profile identity.

## 2. First owner decision — what does “profile” mean?

Owner decision: option A, app-local workspace profiles. The alternatives remain historical context:

| Option | Meaning | Consequences |
|---|---|---|
| A. App-local workspace profile | Named private data partition within one Filerion installation | Filerion owns profile catalog, active-profile switching, profile-scoped index, grants and vault binding. It is not an Android OS user/security boundary. |
| B. Android OS user/work profile | Separate Android user or managed work-profile installation | Android owns user separation; Filerion should not pretend it can switch, enumerate or manage OS users. Cross-profile access depends on platform/admin policy. |
| C. Account/sync profile | Identity backed by an online account or remote synchronization | Requires account lifecycle, authentication, server-side tenancy, recovery, network policy and threat model. This is a materially larger product scope. |

**Adopted product semantics (FIL-DIR-010):** A. Profiles partition app-owned data within one installation; they are not Android OS user isolation or online accounts. Do not implement B/C implicitly. [Owner decision](RP-002-OWNER-DECISIONS.md).

## 3. Required identity and ownership contracts (decision A adopted)

- Generate an opaque, immutable, random profile ID. Display names are labels only and never security identities.
- Bind every derived object to `profileId + source identity + source version + grant epoch + feature/model version`. A tab ID, URI string, path or provider display name is not a profile identity.
- Maintain an explicit profile catalog and active-profile session token. Switching or deleting a profile invalidates all outstanding request epochs for that profile.
- Store per-profile indexes and opted-in text under a dedicated app-private, no-backup directory. Default indexing remains disabled. No document plaintext, OCR output, search query or URI is copied between profiles.
- Store profile-owned Vault metadata and key envelopes with a profile binding. A device key or vault ID alone must not authorize another profile. Recovery export must preserve this binding and must not silently merge profiles.
- Keep SAF grants independent from profile identity: an Android URI grant is platform authority, not proof of ownership by a profile. The app's profile-to-grant association must be explicit, rechecked at use, and invalidated on revocation. No persisted grant is added without a separate decision.
- Cross-profile search, previews, clipboard/share intents, recents, caches, notifications, logs and temporary files must fail closed. No profile identifier or user-controlled label is accepted as an authorization token.
- Profile deletion must revoke workers, stop/close index stores, delete only disposable profile-owned derivatives, preserve protected or unresolved SafeCore journals and recovery payloads until separately and safely disposed, and leave external source documents untouched. Interrupted deletion must be resumable and never expose a half-deleted profile as active.

## 4. Transaction and concurrency model

- Serialize profile catalog mutations and use an atomic versioned catalog write.
- Each index transaction carries an immutable profile/session token and source grant/version snapshot.
- Before publishing results, re-check current profile token, grant, source version and cancellation. Late results are discarded and temporary plaintext buffers cleared.
- A crash during index build leaves an incomplete generation that cannot be queried. Publish by atomic generation switch only after all bounds and source checks succeed.
- Active-profile switch invalidates in-flight UI/query results from the previous profile before displaying the next profile's data.

## 5. Focused acceptance sequence for TST-286

1. Create two profiles with distinct random IDs; use identical display names once to prove labels do not define identity.
2. Opt in to indexing one synthetic document in profile A; verify profile B cannot query or preview its text or derivatives.
3. Attach a synthetic vault record/key envelope to A; attempt lookup and key opening through B and require fail-closed behavior.
4. Revoke the source grant while indexing; verify the in-flight result cannot publish and all cached derivatives for the exact grant/source version become inaccessible.
5. Change the source version while indexing; reject stale publication and require a fresh authorized observation.
6. Interrupt the index generation before publish and after atomic switch; incomplete generations are never queryable and the previous verified generation remains intact.
7. Switch profiles while a query/preview is pending; late results from A cannot render in B.
8. Delete A; confirm only admitted A-owned records, indexes and ephemeral derivatives are removed; unresolved journals/payloads remain protected and explicitly reconcilable, B remains intact, and original SAF documents are unchanged.

Record test seeds and synthetic fixture digests only. Product PASS requires Android instrumentation/device evidence for lifecycle, process death, provider revocation and actual storage behavior; host tests alone are insufficient.

## 6. Non-goals / explicit prohibitions

- Do not equate Explorer tabs, folders, vaults, peer connections, Android work profiles or account names with Filerion profile IDs.
- Do not enable OCR, indexing, cloud sync, remote search or telemetry by default.
- Do not copy files into a profile as a shortcut for access control.
- Do not store a raw SAF URI, path, document body, recovery code or key material in the profile catalog or logs.
- Do not call an app-local profile an OS security boundary.

## 7. Decision and implementation gates

- **Gate 0 — product owner: accepted** on 2027-01-02; A, profiles within one installation.
- Gate 1 — architecture: approve identity, profile-owned data inventory, deletion/recovery semantics and backup exclusion.
- Gate 2 — implementation: catalog/session boundary, profile-scoped vault/index adapters, revocation and atomic publication.
- Gate 3 — host tests: identity collision, cross-profile negative access, stale epoch, source version change, interruption and deletion isolation.
- Gate 4 — Android/device acceptance: process death, SAF grant revocation, storage cleanup and lifecycle transitions.

Gate 0 is resolved. RP-027 may proceed after its software prerequisites and Gate 1 architecture review, not through a speculative profile UI/database or tests that merely pass a made-up identity helper.

## 8. Current disposition

TST-286 remains `not_run` and unmatched. The current application does not demonstrate the required profile feature. This document is a decision/design artifact, not implementation evidence or product acceptance.
