# R-01 — Android platform discovery pass 1 (2026-12-26)

Status: in progress; E1 official documentation only. Baseline SDK not approved. Sources SRC-001/002/014..023 and cross-topic SRC-011. Search surface: web search, official developer.android.com and Google Play policy. Queries: Android manage all files access Android data obb limitations SAF document tree; Android shared media storage selected photos permission trash MediaStore; Android background user initiated data transfer jobs local network permission Android 17; Android 17 API level release SDK; Android package visibility request install packages work profile storage URI grants. Opened canonical all-files, API 37 behavior, local-network, partial-media, package visibility, Play policy, DocumentsContract pages. Query for work profiles did not produce a sufficiently relevant primary result in this pass; follow-up required.

| Boundary | Expected design | Negative evidence / pending verification |
|---|---|---|
| Shared storage | Optional all-files access plus SAF fallback; explicit read/write grants | Other apps' private directories excluded; direct access is not universal; no store approval implied |
| SAF | URI identity, transient/persisted grant lifecycle, provider flags, requery after permission change | Tree picker restrictions from API 30; moved/deleted document and virtual/stream-only docs require tests |
| MediaStore | Own vs other-app media, system approval where required, photo selection scope, EXIF location permission | Partial media access is not entire library; trash not universal; no zero-result equals empty-device inference |
| API 37 | Android 17 released 2026-06-16; current candidate | Actual compile/target SDK tuple, min API and OEM matrix at R-21/R-20 |
| LAN | Explicit API 37 target permission; denied/revoked UX, gate discovery and listeners | System picker exceptions and API 36 opt-in testing pending; INTERNET alone insufficient |
| Transfers | Classify local, user-initiated network, deferrable and foreground tasks | UIDT is not generic job mechanism; stop/restart semantics need tests by OS |
| Apps | Filtered package visibility; distinguish package install and backup consent | No silent install or universal visibility promise |
| Distribution | Play declaration for eligible broad access, separate policy from platform entitlement | Actual listing, target deadlines, install-policy and distribution decision open |

Candidate acceptance tests (not executed): denial/revocation at preflight and mid-operation; partial-media scope badge and refreshed index; USB unmount, grant invalidation, provider read-only/virtual document; LAN denial, revoke and reconnect for client/server; background task cancel and process death; filtered app inventory. Cross references FIND-002/008/012/021..023, FLR-02/03/04/06/11/12/14/15/18/23/28/35. R-01 exit remains open: work profile/private space, OEM variation, SDK/Play target deadlines, install intent and notification/FGS matrix; second discovery and evidence review. No runtime or licensing audit.

## Pass 2 — policy and lifecycle (2026-12-26)
Queries: Android work profiles cross-profile intents content URI private space; Android 15 foreground dataSync timeout UIDT notification; Google Play target API policy REQUEST_INSTALL_PACKAGES; Android 17 QPR2 SDK. Official evidence SRC-034..042. Negative evidence: no blanket cross-profile path access; no guaranteed persistent background execution; Play permission eligibility is not approval. Vendor-specific storage/USB behavior remains unverified.

| OS/target boundary | Proposed acceptance coverage |
|---|---|
| API 29 | Scoped storage and SAF fallback; legacy permission behavior only as applicable to actual target |
| API 30–32 | All-files/SAF tree restrictions and filtered package inventory; verify grant revocation |
| API 33 | Notification denial does not remove obligation to supply FGS notification; task controls and visibility |
| API 34 | Selected media scope and UIDT constraints; user cancellation and lost access |
| API 35 | Work/private profiles; separate per-type background FGS time budgets; onTimeout, no dataSync boot start |
| API 36 | Job quota interactions and optional LAN protection test; exact restrictions still to verify |
| API 37 / 37.2 | LAN permission/picker distinction; QPR2 minor SDK separate from target; test current memory budget APIs after toolchain selection |

Test cases (proposed, not run): own profile vs cross-profile deny/allow content URI grant; private-space lock stops tasks and does not reveal names in other profile; denied notifications and Task Manager stop; timeout during copy/verify/commit; reboot with journal and no implicit destructive resume; install authorization denied and user cancel; target API policy checked before distribution. R-01 remains in progress pending API36/37 details, OEM test plan and final review. No device behavior inferred from docs.

## Pass 3 — scheduler and LAN policy follow-up
SRC-060..063: review API 36 job quotas even with FGS, OS/target-specific FGS rules and API 37 LAN policy versus user-mediated NSD discovery. Play eligibility is not permission grant. SRC-063 supplements SRC-016, not independent evidence. OEM and physical test matrix remains open; FIND-040.

## Pass 4 — platform discovery exit
See [R-01 closure](closures/R-01.md) and [provider matrix](ANDROID-PROVIDER-CAPABILITY-MATRIX.md). SRC-199..208, FIND-088..093; current NSD grant/network lifecycle, USB disconnect, provider descriptor modes, OS memory termination and profile policy. Research scope accepted only; actual compatibility and distribution remain open.
