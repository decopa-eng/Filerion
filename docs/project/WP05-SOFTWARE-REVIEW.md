# WP-05 Core Explorer — software closure review, 2026-12-27

Decision: ACCEPTED — bounded software only. Exact reviewed source: 47507f4f8d1ebf00b2a7111a3cc2d0d68f2212ca. No independent assurance.

| Exit element | Evidence and disposition |
|---|---|
| Navigation and permission flow | 263-test picker regression; scoped provider reads; no persisted grants or stale listing reuse |
| Tabs | 275-test Android CI; eight independently retained root/trail/filter/order contexts |
| Selection | 285-test Android CI; 512 observed rows per listing, partial/visible-only selection; selection cleared on navigation or filter change |
| Path and order | 296-test Android CI; opaque ancestor IDs, natural digit ordering, locale collation; no name-derived URI |
| Panes | 306-test Android CI; at most two 512-row listings, single sequential worker; passive listing advisory; compact layout and actual accessibility not device-tested |
| Copy UX and keyboard | Eight additional tests authored (314 cumulative); explicit one-file confirmation and picker hint only; 314/314 host tests/build/lint passed |
| Move/overwrite/recursive batch | Not admitted; no automatic source removal or direct cross-pane provider write |
| Qualification | Device/provider/keyboard/layout, RAM/CPU/power, release and product-test acceptance deferred, not passed |

Important provider distinction: Android's training page describes non-overwriting creation behavior, but its Intent API reference explicitly allows an existing document to be returned. Sources reviewed: https://developer.android.com/training/data-storage/shared/documents-files#create-file and https://developer.android.com/reference/android/content/Intent#ACTION_CREATE_DOCUMENT. Existing implementation rejects nonempty targets, aliases within the same authority, invalid MIME/identity and revoked grants, with user consent, staged digest and readback; it cannot establish universal new-object identity or provider atomicity. Admitted scope is explicit copy to a picker-selected, verified-empty target, not guaranteed exclusive creation. Existing empty documents and external races are a provider residual; no unqualified overwrite claim. Peer location is advisory, not authorization or enforced placement.

Accept WP-05 at exact 47507f4f8d1ebf00b2a7111a3cc2d0d68f2212ca, observed 314/314 host tests, strict lint, signed 3155588-byte debug APK and zero permissions. Evidence docs/quality/EXPLORER-BUILD-52039927165.json. This closes only bounded software, not FLR or product-test acceptance. WP-06 may start with read-only archive metadata and no extraction/publication.

The 455 planned product tests remain not_run. Do not promote them from cumulative host JVM counts. Same-agent review, no claim of perfection. Future resource and runtime validation is separable per FIL-DIR-006.


## TST-286 qualification boundary — 2026-12-29

TST-286 remains not_run and unmatched. Explorer tabs are navigation contexts, not user profiles. No app profile identity, profile-scoped index, opted-in text store or Vault binding is claimed. A product-owner choice is required between app-local workspace profiles, Android OS user/work profiles, or account/sync profiles before architecture or code is approved. See [TST-286 profile isolation design gate](TST-286-PROFILE-ISOLATION-DESIGN.md). This does not change WP-05 bounded software acceptance.
