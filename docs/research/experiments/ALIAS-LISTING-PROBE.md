# Host alias and partial-listing probe — 2026-12-26

SRC-337, FIND-131/132. Executed original Python stdlib script twice on Linux using temporary synthetic files, identical output. Git blob 57f3826c968f063c92e2e4ebc62937a69b959e5e, SHA-256 307a825f5d7c56bf95c6c63fed0112e99ee606f6e0c797d746141ec79c374e56.

Run: `python docs/research/experiments/ALIAS-LISTING-PROBE.py`.

```json
{"host_identity_checks": 2, "listing_checks": 2, "originals_unchanged": true, "policy_cases": 27}
```

27 decision combinations (identity same/distinct/unknown, skip/cancel/replace, completeness true/false/unknown), two actual local samefile checks, two simulated listing checks and unchanged fixture content, each run. This is a minimal guard model, not complete SafeCore permission, target durability or source-version proof. No overwrite/delete performed, no SAF URI aliases resolved, no network/Android/real concurrent listing tested. No independent reproduction of reported competitor defects.
