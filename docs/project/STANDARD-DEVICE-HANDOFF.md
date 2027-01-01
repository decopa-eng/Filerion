# Standard device handoff — bounded qualification only

Status: **prepared, not executed; no APK retained or distributed**. Latest verified source as of preparation on 2027-01-02: `ade78851ad3a7243ca14b0ad44a863a75695f9ee`, [848/848 document section search CI](../quality/DOCUMENT-SECTION-SEARCH-BUILD-53204202986.json), [method index](../quality/JUNIT-METHODS-53204202986.json), signed 5,510,137-byte standard debug APK, zero permissions, not retained. The build detailed below is historical; before device delivery select the then-latest exact passing source, not this static pointer. This is a targeted first pass for the actually implemented standard app, not a replacement for the 455-ID register or a claim of full product completion. Same-agent review.

- Historical verified application source `92b6b7ce0f8a1114b01bd462104fd666c2a83ad4`; [observed build](../quality/NAVIGATION-DIALOG-SCOPE-BUILD-52476075093.json) passed 782/782, lint, selected runtime fingerprints, packaged identity, debug signature and security checks; [method index](../quality/JUNIT-METHODS-52476075093.json). Standard package com.decopa.filerion, zero requested permissions; ephemeral APK SHA-256 `b2fa198b57444bfd5d87bf9936044d54c693b80c4b5adefee75668f85188739f`, 4748149 bytes; signer SHA-256 `23110083de9c85f86a5eaec27e25a6edeb75701f73c6acd454a5c0c4f8d91f0f`. No retained APK, license clearance or signing continuity claim. Actual provider/UI and device not_run.
- Before delivery obtain explicit owner-authorized channel and device access; use one fresh exact-source build on approved free infrastructure or authorized local environment, retain only the standard debug APK, never the network-enabled Connect candidate by default. Record actual commit, Gradle/AGP/KGP, SDK/JDK, APK hash/length, signer certificate SHA-256, exact manifest and verified signature. Fresh debug signer/hash may differ; no reproducibility or update compatibility promise. No public release, account/key creation, device installation, or private-data access by this record. Do not uninstall existing app or replace an incompatible signer to force installation. Owner-approved disposable test environment only. Do not rebuild just to generate another discarded APK.
- Record device model/API, locale, accessibility settings, provider class, scenario and synthetic fixture identity, expected/actual observation and redacted failure evidence. No personal paths, file names or logs in public GitHub. Stop on scope expansion, unintended mutation or ambiguous target. Do not mark an entire TST ID passed from partial coverage.

| Scenario | Related planned product IDs (partial scope only) | Required observation |
|---|---|---|
| D1 — Launch, scope and navigation | TST-001, TST-003, TST-004, TST-114, TST-145, TST-148, TST-154, TST-269, TST-017, TST-260, TST-296, TST-265 | Fresh install only after authorization; synthetic DocumentsProvider/local folder, open folder and nested folder, back/ancestor, cancel picker, deny/revoke access and retry; no old listing or unauthorized access after loss of scope. Include >512 rows and visible incomplete result; do not claim exhaustive paging or MediaStore support. |
| D2 — Selection, search and panes | TST-011, TST-013, TST-014, TST-162, TST-166, TST-197, TST-254, TST-255, TST-257, TST-290 | Use mixed ASCII/Turkish/Unicode filenames, ties and unknown sizes. Search, sort, refresh, switch tabs and panes; resize/rotate and use keyboard where available. Verify visible-only selection, inclusive forward/reverse long-press range, change order/filter while a range is pending, and single-file same-extension/same-declared-MIME selection with partial listing, unknown types and hidden rows. No Unicode suffix, content-type inference, persistent workspace or drag/drop claim. |
| D3 — Scoped read and preview | TST-019, TST-055, TST-058, TST-061, TST-062, TST-262, TST-263, TST-384, TST-067, TST-396 | Use synthetic plain UTF-8 text, supported raster image and classic ZIP metadata. Inspect properties, unsupported/oversized input handling and explicit external-viewer consent (only supported MIME; actual third-party retention not controlled). Check draft editing and separate new-document export preserving original and independent digest. No extraction, install, execution, broad URI grant or arbitrary content access. |
| D4 — Explicit copy and recovery | TST-005, TST-043, TST-044, TST-146, TST-155, TST-172, TST-177, TST-178, TST-182, TST-203, TST-246, TST-348, TST-351 | Only disposable source and deliberately created empty target. Compare independent SHA-256 and length before/after; cancel picker, deny grant, test nonempty destination rejection with synthetic sentinel, inspect retained private recovery evidence after controlled interruption. Existing empty target may be returned by picker; no universal exclusive-create or provider durability claim. No overwrite/move/delete of real or synthetic originals; no power-loss claim. |
| D5 — Language and accessibility | TST-105, TST-106, TST-166, TST-196, TST-290, TST-425, TST-265 | On an authorized device, test TR/EN and RTL/LTR long names; compact and expanded/resized windows; portrait/landscape; system font at default and maximum 200% on Android 14+; TalkBack and hardware keyboard. Measure each interactive touch target (minimum 48×48 dp; aim for ≥8 dp separation, with no overlapping hit regions); record visible bounds separately from actual hit bounds. Verify no clipped/overlapped essential text or actions, logical TalkBack and keyboard focus order, visible keyboard focus, correct roles/labels/state/actions, and consent text/actions remain fully visible and explicit. Record device/API, locale, font setting, window dp dimensions, target measurements, focus order and redacted observations. Do not infer success from screenshots or host tests alone. |
| D6 — Bounded analysis | TST-046, TST-047, TST-187, TST-299, TST-357, TST-364 | Synthetic exact duplicate and different-content equal-size files; bounded current-folder storage results and unknown rows. No recursive or alias-reclaim guarantee and no cleanup operation. |

Draft literal replacement (TST-386) has verified exact host CI and is included in D3: literal metacharacters, preview count and bounded excerpt, edit invalidation, explicit apply and one-step undo; no regex or formatter. Verify actual editor behavior with synthetic data, not just host core.

Keep full-feature and provider-specific scenarios not_run until implemented and authorized. In particular, exclude generic destructive mutations, cloud/peer production admission, Vault unlock/restore, archive extraction, full expert editing and scheduling. Keep actual performance measurements separate; compare R8 only after matched candidate/device availability. TST-119/241 owner distribution decisions remain open. Do not promote any of the 455 IDs; the above is a first-pass cross-reference, not a complete mapping to individual JUnit methods. No additional host tests or builds required for this handoff record.

Batch rename preview (TST-015/292): add to D2 using synthetic names, repeated generation, changed terms/order, existing/case/compatibility/batch collisions and partial listings; no execution control, no source mutation. TST-293 remains excluded.

Checksum (TST-037/159/336), D3: compare a synthetic known-size file with independently computed SHA-256, deliberately wrong and malformed digest, cancel, and length mismatch; observed byte integrity is not provenance or stable version. Unknown-size and oversized-paste core behavior now has exact 717-test host evidence; verify actual provider EOF, overflow rejection, rejected long paste after valid match and clearing of comparison in the device editor. No manifest, mutation or authentication claim.

Access denial regression (D1/D3/D6): after a synthetic current listing and selection, explicitly deny a preview, external launch, or duplicate read; check that active and passive cached listings and selection clear, no result dialog or old match appears, and a new explicit refresh revalidates access. This is a real-device acceptance observation, not a host result.

Duplicate denial core regression now has exact host evidence: after earlier matches, a simulated explicit denied callback stops subsequent reads and clears the shared buffer. D6 still needs actual Android grant revocation and UI observation.

Image decode denial (D3/TST-055/372/375): on then-latest verified revision use synthetic supported raster; revoke or change scoped metadata during decode. Confirm rejected result does not appear, decoded bitmap released, refresh revalidates access. Host buffer cleanup distinct from device bitmap/resource behavior; no guaranteed OS revocation timing.

Filename similarity (D6/TST-049/360): use synthetic similar and unrelated names with equal/different file bytes, change 60/80 threshold, compare displayed pairs and explicit excluded/partial counts; confirm no content read, selection-for-deletion, reclaimed-space claim or mutation. Over 128 eligible names blocks review. Actual UI/device acceptance not_run.

Backup/transfer privacy (TST-039/171/341): use synthetic private journal, preferences, cache and key fixtures on authorized devices across API 29/30 and API 31+ including OEM transfer where available. Check that legacy/cloud/D2D transfer excludes private app data and that no automatic operation or discovery starts on restore. Explicit user-selected export is separate. Static rules and packaged manifest are not actual OS restore evidence; do not claim every OEM/cross-platform path blocked.

Manifest comparison (D3/TST-337): paste synthetic valid, wrong, malformed and conflicting basename records against already observed selected file. Verify exact name only, no other provider reads, no path resolution, explicit invalid/absent/match/mismatch, long input rejected, and edits clear old result. Full manifest file verification and provenance not supported; actual UI not_run.

Manifest ambiguity (D3/TST-337): include same-name, case-equivalent and compatibility-equivalent synthetic provider entries, an incomplete loaded listing, and oversized paste after a successful comparison. Manifest must reject; direct manual digest comparison remains separately available. No stable provider identity/version guarantee or whole-manifest verification.

Selected-row cleanup review (D6/TST-051/364, partial): explicitly select synthetic files, folder, unknown metadata and colliding names. Check exclusion reasons, selected-only declared logical total, partial-list exclusion, no automatic selection, delete action, protected status or reclaimed capacity claim. Actual cache/protection classification and alias-aware cleanup not admitted.

Exact child address (D1/TST-252): use synthetic sibling folders with percent and Unicode names; open exact observed child, jump ancestor, reject path/URI, same-name aliases, partial listing and stale dialog. Revoke grant before opening and confirm existing loader denies. No arbitrary path resolution or grant expansion; actual device not_run.

Literal search overflow (D2/TST-285): paste a query longer than 256 UTF-16 units whose prefix matches a synthetic filename. Verify explicit invalid state and no results, including passive pane, then clear or shorten and verify normal literal matching. No actual IME privacy compliance, regex, saved-query or content-search acceptance.

Observed-denial filter cleanup (D2/TST-092/285): enter different synthetic queries and type filters in two tabs; deny one active or passive listing or a scoped read. Confirm affected query and type are reset, unrelated tab remains unchanged, stale results do not clear newer state, and fresh grant does not resurrect the old query. No proactive OS revocation or real IME guarantee; actual device not_run.

Compact single-pane layout (D5/TST-082): with synthetic files, empty listing and denied listing, test portrait/landscape, enlarged text and keyboard visibility. Verify header controls are vertically reachable, list retains allocated space when present, selection actions remain horizontally reachable, and focus is not trapped. Repeat split-pane transition; no device UI acceptance claimed by host/build alone.

Displayed text search (D3/TST-012/287): use synthetic UTF-8 text with literal metacharacters, supplementary characters and matches outside the displayed prefix. Confirm exact visible matches/count, first 128 highlights, explicit unsearched remainder even when count is zero, invalid long query rejection, edit/dismiss resets, no additional provider reads or saved queries. Actual Android UI/IME/revocation and wider content search not_run.

Text preview length consistency (D3/TST-287): use synthetic known-size text with short/overlong stream and early EOF before the read cap; deny inconsistent preview rather than present complete/no-match. Unknown-size stream and bounded prefix remain supported. No stable-version or actual provider behavior claim.

HEX/image length consistency (D3/TST-372/388): use known-size synthetic files with short or excess bytes before cap. Reject inconsistent HEX prefix or encoded image before rendering; unknown size stays bounded, large HEX files remain explicit prefix only. No additional provider read, stable-version claim or actual device pass.

Shared scoped metadata consistency (D3/D4/TST-085/375): use synthetic provider objects with stable opaque ID/MIME but altered name, known size or modified time before/during read; verify explicit refusal and no stale preview or published transfer. Previously unknown metadata may become known at first check; any pre/post change denies result. Provider missing formerly known fields denies; unknown values never imply version proof. Actual Android/provider query behavior not_run.

Draft/rename oversize edit (D3/D2/TST-385/386/292): on synthetic drafts, output filenames and literal terms, replace a selected range with oversized paste; verify previous text is retained, not silently shortened, warning persists even after edits until explicit acknowledgement, stale replacement/undo/rename review is cleared, check/export/preview blocked until acknowledgement. Recheck retained text and new preview before any explicit export. Actual Android InputFilter/IME behavior not_run.

New-file template (D4/TST-259): preview each fixed synthetic template and verify exact UTF-8 bytes, cancel before staging and cancel picker after staging (private receipt may remain), choose a fresh target, attempt nonempty sentinel only in synthetic authorized fixture and verify rejection without write, revoke target grant and verify refusal. Existing empty-target guard does not certify exclusive creation; no actual provider/device pass.

Scan lifecycle (D6/TST-355): use synthetic authorized loaded folders; rapidly refresh, cancel or switch while duplicate scan active; ensure old report never returns, denied scan stops and fresh scope required. Existing epoch and buffer tests are partial host evidence only; actual worker scheduling, queue, provider generation and device memory not_run.

Bounded subtree analysis (D6/TST-353): synthetic nested directories, many entries/folders, alias/loop and grant denial. Verify only observed child IDs queried, explicit partial report at limits, denial/cancel discards report, no additional file content or mutation. Cooperative time budget cannot interrupt a stalled provider call by itself. Physical aliases/atomic generation and actual device behavior unqualified.

Scoped read length (FIL-19 / TST-085/375/173, applicable preview and copy scenarios): use a synthetic provider with unknown listing size and stable known pre/post metadata, then short, excess and exact streams. Confirm bounded preview/whole-read semantics, private stage not VERIFIED on mismatch or scope failure, and SQLite only reads its fixed header (known size below 100 rejected). Reliable descriptor peer errors and provider durability remain separate; no physical pass claimed.
 
D5/TST-425: measure actionable touch targets against 48 dp minimum; verify sequential and visible keyboard/TalkBack focus, semantic action availability and no focus traps at normal and enlarged (up to 200% where supported) font settings, portrait/landscape and resized windows; record exceptions and actual device settings. No device acceptance yet.

TST-173 descriptor completion: in existing synthetic export/read cases include reliable-pipe provider errors before EOF and already reported errors before output close; verify failure, preserved source/private stage and no replay or success on reported errors. Include provider without reliable status channel, delayed provider error and prefix-only SQLite/text/HEX inspection; unsupported or unobserved completion is unknown, never evidence of durability, stable versions or deletion authority. Do not drain prefix-only reads. Actual provider fault delivery not_run.

TST-265 architecture scope: historical Compose/ComponentActivity spike criterion is not a dependency adoption mandate. Current accepted G9 platform Activity/native Views intentionally reset transient selection/picker/scope on recreation. In D1/D5 verify launch, rotation/recreation/process death with a pending picker or worker, no stale results or automatic export/regrant, fresh explicit selection where needed, visible semantic focus/actions and no focus trap. Stable view identity is needed only for state intentionally restored; no implicit restore of consent or grants. Record actual behavior; no runtime pass from compilation. Canonical REQ-265/TST-265 now reflect this scope; original research criterion preserved in G9 decision history.

Foreground folder shortcuts (D1/TST-017/260/296, narrow scope): save two observed nested folders in one tab, return to an ancestor and open a shortcut, switch tabs and confirm isolation. Change identity/name/known metadata or deny scope, exceed parent listing/depth/time limit, cancel during reobservation or rotate/background the app; stale or unavailable shortcut must never relink by name, grant access, reveal old results or mutate files. Clear removes only in-memory references; background clears all. Actual provider identity reuse and persistent favorites are not qualified. No physical run.

Shortcut UI refinement: confirm that starting reobservation immediately hides the previous directory snapshot and that cancel, stale metadata, unavailable provider or failed navigation never reactivate it. Use explicit refresh to reload; verify delayed dismissed-dialog button/item callbacks cannot run against the old screen. No additional host regression for Android widget behavior; actual device checks remain part of D1.

Shortcut denial refinement: revoke root while the shortcut chooser is displayed and between worker completion and UI application; an observed denial must dismiss labels, clear references/current list and prevent navigation. No actual device run.

Duplicate report logical accounting (D6/TST-357 partial): verify groups and row counts and observed logical byte sums, one-row-per-group additional logical bytes, zero-byte and partial/budget-skipped/failed rows; no selection, delete or reclaim estimate. Actual hardlinks, sparse/shared allocation and remote provider allocation remain unknown; never interpret additional logical bytes as physically reclaimable. No device run.

D3/TST-067/396/372 partial image observation: show decoder-reported and rendered dimensions, encoded bytes, declared JPEG IFD0 orientation or unknown. Check both byte orders, conflicting/truncated EXIF and actual rotated fixtures, unchanged original and no GPS/timestamp or write capability. Header declaration is not rotation correctness or full EXIF qualification; device run not performed.

D3/D6 delivery boundary: with a preview or duplicate/subtree report worker completed but UI callback still queued, revoke root read access. An observed denial at callback must suppress all results (including external Intent), clear current listing and in-memory shortcuts, release any undisplayed image and show denied state; test cancellation/stale epochs independently. This is a point-in-time OS grant check, not atomic provider version or continuous revocation guarantee. No device run.

D1/D2/TST-001/085/257: revoke active root between worker and first callback or while the secondary pane is still loading. A denial observed on initial delivery remains denied at final delivery even if grant returns; explicit fresh query needed. Independently revoke only passive root between query completion and UI delivery; show denied only for that exact tab, clear its filter/shortcuts, do not supply a peer picker hint or batch target. Valid independent scope stays usable; stale epoch/tab observations cannot modify replacement. No physical run.

D3/D4/D6 confirmation boundary: dismiss or replace properties/confirmation dialog without changing directory snapshot, then attempt delayed button callback; no preview, external Intent, scan, staged copy or peer transfer from stale dialog. Root denial before confirmation or after staging before picker/peer handoff suppresses action, clears listing and retains private stage under existing recovery. Device not_run, point-in-time grant checks only.

D2/D3/TST-018/297 partial: foreground recent previews default off; enable, view supported local files, switch folder/tab, refresh, change/remove object, revoke grant, disable/clear, leave/reenter app. Verify at most 16, current complete exact context only, no stale name or content, no automatic open, no external/draft/Vault history and no disk persistence. Clear only reference metadata, never files. No actual device run or persistent history claim.

Recent preview follow-up (D2/D3): while history is closed, refresh through missing, renamed, partial, failed or ambiguous listing; after a later listing reports the same identity, the retired history reference must not reappear. Newly known size/modified metadata becomes binding for subsequent observations. Active and passive listing contexts reconcile independently; no added provider query, no stable-version/identity guarantee. No device run.

D3/TST-339 narrow split-plan observation: select supported known-length file up to 32 MiB; read-only plan uses fixed 1 MiB chunks, ordered sizes, individual and whole SHA-256; test empty and uneven end, changed length, denied/cancelled source. Verify no files or stages created, no automatic export or path resolution. Actual split/merge creation, journal/quota/restart and conditional publication remain disabled. No device run.

D3/D4/TST-339 selected-part export: choose a single part after a read-only plan, reread all source bytes; change even a nonselected part or revoke scope to suppress picker. After exact verified private stage, explicitly select a new target; retain existing empty target, source identity, readback and unresolved-journal checks. No automatic multi-part writes or merge, source edits or deletion. Actual provider/device not_run.

D4/TST-339 selected-part stage must match approved length and digest before VERIFIED persists; same-length corruption or late scope failure preserves failed private stage for recovery without authorizing picker/export. Actual provider/device not_run.

D3/D4/TST-339 manifest export: export canonical plan after successful complete scoped reread and verified private staging; proposed manifest and part basenames contain full plan digest, different layouts receive different names. Names do not identify physical objects; picker may rename. Changed source or denied scope blocks picker. No automatic multi-part export or merge. Actual device not_run.

D3/TST-339 imported manifest: select a .parts file; bounded strict ASCII parse and display claimed counts/lengths/digests only. Invalid, changed, oversize, cancelled or denied file must not show a plan. No automatic opening of suggested part names, no provenance or merge claim, no storage write. Actual device not_run.

D3/TST-339 selected part comparison: explicitly choose a part index and a distinct visible file in a complete current folder listing. Test correct/incorrect digest, short/excess, empty part, renamed file, ambiguous labels, cancellation, root denial and stale dialog. Match describes observed bytes against historical reviewed manifest only. No write, merge or automatic mapping. Actual device not_run; changed source CI required.

D3/TST-339 ordered part set candidate: explicitly assign distinct visible rows to every index in a complete current folder listing; verify ordered per-part and whole digest, swapped/corrupt/truncated/excess data, missing/repeated assignment, late grant loss, cancellation and empty part. No file created or modified; sequential observations, not stable snapshot. Not_run; exact candidate CI required.

D3 mapping correction: clear all assignments after assigning every candidate; verify action must disable until all indices are explicitly reassigned. Actual device not_run.

D3/TST-339 internal journal merge not exposed to UI; no provider publication test until multi-source exclusion admitted. Actual device not_run.

D3/D4 TST-339 source binding candidate: reject manifest and every explicit input identity as target; restart without live set must not authorize generic export of a bound stage. Existing explicit discard only; actual device not_run, UI merge not enabled.

D3/D4 TST-339 merge UI candidate: assign all distinct parts, explicitly merge, change manifest after review to suppress staging/picker, corrupt/revoke/cancel input or low quota to suppress picker, select fresh empty document only; reject any known source/manifest target, revoke original root before/during return, cancel picker or rotate/restart and confirm no replay or generic recovery export. Verify exact output digest and unchanged source bytes; actual device/provider not_run.

D3/D4 picker request identity: after cancel/failure and a fresh export launch, deliver a stale earlier request result and require it not to consume the current session. Recreation retains only a bounded high-water code, no restored pending authority. Actual Android not_run.

D3/D4 TST-339 selection/progress candidate: complete-list exact unique rows only; duplicate/truncated label choices remain excluded. Observe aggregate private write and readback phase, full byte count is not success; late failure must not launch picker. Actual device not_run.

TST-378 candidate: open explicit scoped SRT preview on synthetic UTF-8 fixture; verify timecodes and literal markup/URLs, prefix disclosure for long file, invalid encoding/syntax/denial/cancellation explicit. No playback or legacy encoding support claimed; actual device not_run.

TST-378 follow-up candidate: choose explicit Windows-1254 with synthetic Turkish legacy SRT, compare displayed text/encoding label, wrong UTF-8 selection and UTF-8 BOM conflict reject, prefix disclosure unchanged. No automatic fallback, actual device not_run.

Candidate WP11-D properties: on small screen and large font inspect long metadata, scroll to every admitted action, verify stale dialog or revoked scope cannot start work. SRT missing separator fails, numeric dialogue remains literal; actual device not_run.

TST-339 candidate: verify explicitly assigned complete set, then use merge/save on matching result without reassigning; mismatch cannot merge from result, revocation/navigation/stale dialog prevents launch, changed source must fail normal reread. Generic suggested merged.bin; actual target remains user-selected. Actual device not_run.

D3 candidate: compare known small and unknown-size image/text/SRT input; over/under-declared lengths and cancellation must fail as before. Host buffer-length checks are not device PSS measurement; actual device not_run.

D3 candidate: known small complete draft/checksum and selected part must preserve exact contents, digest, EOF excess rejection and cancellation/close checks with shorter scratch. Unknown size stays bounded; no process RAM or physical measurement claim.

D6 candidate: duplicate scan preplans only admitted whole groups; compare small/empty group matches, skipped over-budget group, denial and cancellation with existing semantics. Scratch size verified by host assertions only after exact CI, device PSS not_run.

WP11-C/D candidate: record verified debug certificate SHA-256 directly from existing signature verification of each ephemeral APK. Do not infer future signer continuity or distribute either APK; actual delivery still requires authorized exact candidate and signer/manifest checks. No retained APK.

WP11-C/D candidate: record exact package/version/min and target SDK/debug/launcher/permissions and six-activity export surface from existing packaged APK checks. No service/receiver/provider/alias admitted; no additional manifest dump. Actual Android launch and device behavior remain unqualified.

WP11-C/D candidate: reject packaged application networkSecurityConfig override in current no-config contract; synthetic parser mutations are not actual device network acceptance.

TST-382 candidate: scoped synthetic CSV with Turkish UTF-8, quoted commas/doubled quotes, empty cells and literal formulas. Malformed or over-limit input has no partial table. No conversion, Office/PDF/JSON or formula capability claim. Actual device not_run.

TST-382 follow-up candidate: select comma or semicolon explicitly for UTF-8 CSV; verify decimal comma, quoted separators and selected dialect label, no automatic fallback. Actual device not_run.

WP11-C candidate: compare conventional notice entry hashes in both ephemeral APKs with the selected JAR inventory; empty match is an observation, not a distribution clearance or definitive absence of all notice material. No APK retained.

TST-382 JSON slice: explicit structured read-only UTF-8 JSON; verify literal number/escape forms, duplicate keys, refusal of malformed or over-limit document and no external action. Actual device not_run.

TST-382 follow-up: compare displayed observed SHA-256 for valid JSON/CSV with independent synthetic fixture digest before/after preview, including BOM and CRLF. Same-stream digest is not an actual provider stability proof. Device not_run.

TST-382 text candidate: check original-byte digest for complete plain text (including BOM and sanitized bidi), no whole-file digest on partial preview, independent before/after fixture hash. Actual device not_run.

TST-381 source-only HTML candidate: explicit selection, synthetic script/remote image/link literal display, no render or implicit launch; verify actual network and accessibility behavior at device stage. No full TST-381 pass.

TST-382 follow-up: complete preview direct observed digest compare (match/mismatch/malformed/oversize), no action on truncated preview; revoke root before comparison and verify denial. No new file read or external action. Actual device not_run.

TST-382 Office package slice: test synthetic DOCX/XLSX/PPTX marker inspection, wrong extension/MIME and malformed ZIP refusal, no attachment/relationship action, explicit metadata-only label. Actual provider/device not_run; no rendered layout acceptance.

TST-382 archive digest candidate: compare observed whole original ZIP/APK/Office bytes with an independent fixture digest, verify exact foreground grant before compare and no extra provider read; metadata is not payload validity. Actual device not_run.

ZIP filter follow-up: apply literal displayed-name search, reset with empty query, reject oversize/malformed query, verify no additional provider read and deny after grant revoke. Actual device not_run.

ZIP structural hardening: reject synthetic local/central mismatch and overlapping local extents without extraction; verify ordinary stored/deflated archives and exact provider behavior at device stage. No payload integrity or signing-block validation claim.

TST-063/382 hex candidate: compare complete <=1024-byte binary fixture digest, no compare for longer prefix, exact root grant before action; actual device not_run.

SAF reliable read completion candidate: synthetic reported readback failure must not confirm even matching bytes; actual provider reliable descriptor failure/closure behavior deferred to device acceptance. No acknowledgement or durability claim.

Scoped admission candidate: verify canonical tree and deny revoked grants before new source open/post-read metadata, preserve exact containment checks; synthetic duplicate-row export/draft/checksum refusal; actual device not_run.

Directory navigation candidate: canonical root and nested parent containment, deny ambiguous folder IDs and revoked parent/tree grants before further provider queries; actual provider/UI not_run.

Shared tree read scope follow-up: verify nested file parent grant revoked between containment checks and before metadata/stream open; actual provider timing and device not_run.

Standalone checksum/manifest UI candidate: revoke root after displaying observed digest, attempt comparison and transition to manifest; both must deny, clear listing, and avoid any new provider read. Actual device not_run.

Source-bound draft candidate: revoke root while draft open and during private preparation; check/replace/export and new picker/restoration must be denied on detected revocation, discard remains possible; already verified private stage follows explicit recovery. Actual device not_run.

Batch rename advisory preview: revoke root while dialog is open, attempt rejected-input acknowledgement and generation; deny on detected revocation, clear listing and never mutate files. Actual device not_run.

Advisory scope follow-up: revoke active root before automation rule/similarity threshold/storage category or cleanup preview; deny on detected revocation. Revoke only passive peer root before batch copy preview; clear passive observation, preserve active valid listing. No file writes. Actual device not_run.

Navigation scope follow-up: revoke root while folder path/address/shortcut chooser is open (including pending directory query); deny stale action and cancel pending delivery on detected denial. Verify ordinary ancestor navigation during loading and exact address resolution; actual device not_run.

Scan scope follow-up: revoke root before subtree/duplicate scan starts, during scan and before result display; refuse observed revoked scope, preserve cancellation and bounds, no file writes. Actual device not_run.


### D1/D3 addendum — current document and private-history changes (2027-01-02)

Consolidate into the existing device pass; do not run separate duplicate suites. Use only synthetic disposable files and a controllable test provider. Observe access loss at the next guarded action; no instantaneous asynchronous revocation claim.

- **D1, TST-342:** Explicitly save a folder pin, close all roots and revoke synthetic provider grants. From Workspace views select Forget all saved folder shortcuts; cancel once, then confirm. Verify reopening the permitted root shows no saved pins, source sentinel digest and grants are unchanged, and a simulated preference write failure is not reported as success where controllable. Private cleanup must not read provider files or decode corrupted pin data. Candidate requires exact passing CI first.
- **D3, TST-295/342/368:** Enable recent previews, read TAR and Office text alongside an ordinary text file, deny one document/parent grant while root remains granted. Reopen history; denied reference is absent and not resurrected by regrant until a fresh successful preview. Disable/clear history and background the app; history is empty, unrelated tab scope remains isolated. Try properties and preview admission on stale synthetic row; denial closes old dialog/clears active derived listing, no unauthorized read. No profile/Vault or persisted cache acceptance claim.
- **D3, TST-164/380/382/383:** Multipage PDF: first/last/invalid direct page, previous/next, 2×/normal and both scroll axes, cancel render, revoke before next action. EPUB and XLSX/PPTX: direct first/last declared section, reverse navigation, current selection no reread, unsupported section notice, altered archive rejected by digest. Verify real controls, no stale delivery after observed denial, bounded rendering and unchanged source bytes. No high-resolution zoom, full Office fidelity, encrypted file or complete worker/OS isolation claim. These UI/provider observations remain not_run.

- **D3 addendum, TST-012/287/382:** Within a single EPUB chapter or available Office part, search literal metacharacters and supplementary characters, check exact displayed count and first 128 highlights, oversized/invalid query rejection, truncated-prefix notice, section change and dismissal clearing. Confirm unavailable part has no search action. Deny the source grant before retained text search, archive filter/member selection or SHA-256 comparison; observe guarded denial without reopening file or presenting stale results. No whole-document search, indexing or proactive revocation guarantee. Changed-source CI required first.

D3/D5 / TST-040/223 screen privacy candidate: use synthetic filenames/text/image/video and verify Android screenshot, screen recording/casting and recents behavior with default secure browser window, separate preview dialog and secure video surface. Verify explicit temporary allow warning, capture only in the current foreground browser session, restore with Protect screen again, and automatic reset after picker/app background/rotation/recreation. Check playback and controls in both modes. Vault/comparison/Connect remain separately secure; do not infer external-viewer behavior, OS-wide clipboard control, camera capture protection or OEM compliance. Record actual device and capture route; no physical pass yet.
