# Owner directives and decision status

## FIL-DIR-001 — 2026-12-26 — owner-approved instruction
The owner directs that all work, research, mistakes and omissions (including those in owner requests), corrections and reviews be recorded systematically, in detail, with indexes and easy future retrieval in GitHub. Prepare a work plan covering open-source coding sites and beneficial topics the owner may not know to request; mandatorily review/revise the plan after research. Iterate review, improvement, correction and revalidation. Preserve user intent, identify factual conflicts and explain rather than silently change it.

## Existing approval
FIL-BRAND-001 controls name, tagline, original logo reference and Trust Blue palette. Production assets still open.

## Proposed, not approved
V1–V3 feature proposals (40 FLR, 16 CORE), Kotlin/Compose, Android 10 minimum, target SDK, numeric performance targets, three UX modes, 12 technology-family names, protocol matrix, distribution and licensing. Superseded for routine technical decisions by FIL-DIR-002 below; validate during research synthesis before adoption. Distribution and original project licensing remain unresolved. This work plan is the assistant's operational plan under FIL-DIR-001, not release authorization.

## FIL-DIR-002 — 2026-12-26 — owner-approved instruction
The owner grants full development authority, including use, modification and adaptation of open-source code in any appropriate location and manner consistent with the applicable licenses. Select the best, most suitable, optimized and preferably current programming language(s). Recheck the work plan, proactively discover useful unrequested work, correct and revalidate until evidence-based acceptance or a recorded blocker.
Supersedes FIL-DIR-001 implementation approval assumptions only for routine development decisions and the earlier no-copy policy; research-first and post-research replan remain mandatory. This is not a waiver of third-party obligations, release authorization, paid-service consent, credential disclosure, or a blanket license choice for original FILERION code. Record autonomous technical choices and rationale; escalate only genuinely consequential unresolved owner choices. No independent-review or perfection claim.

## FIL-DIR-003 — 2026-12-26 — owner-approved instruction
The owner explicitly requires a second mandatory replanning stage immediately after WP-03 Foundation. Retain the existing post-research replan WP-02. Accept the Foundation evidence, review and revise the downstream plan, correct defects and revalidate before starting WP-04 or any dependent implementation. Continue proactive discovery of useful unrequested work. WP-13 is the stable ID allocated to this gate; sequence follows dependencies rather than numeric ID.

## FIL-DIR-004 — 2026-12-26 — owner-approved instruction
Use only free GitHub runners when needed; if these are insufficient, the owner authorizes finding and using other free options. Standard free GitHub-hosted runners are the first choice. No paid infrastructure, automatic billing, or unapproved account/device access. Existing security, privacy, license, distribution, and physical access boundaries remain; no other project authority is inferred. Apply [free-runner policy](../quality/FREE-RUNNER-POLICY.md). This is an operational governance instruction, not research closure, phase acceptance or release approval.

## FIL-DIR-005 — 2026-12-27 — owner direction: proportionate delivery
The owner directs the project to stop unproductive work and unrealistic targets, specifically the prolonged research plateau. Operational interpretation under existing delegated authority: finish bounded research synthesis, prioritize working software, stop speculative/repetitive studies, and move remaining checks to their affected implementation/admission/release stage. Preserve critical safeguards, both mandatory replans, free-runner policy, license obligations and owner-only decisions. No waiver, unqualified adoption or release. Report delivered artifacts and executed tests, not research percentages as product progress.

## FIL-DIR-006 — 2026-12-27 — owner direction: software-first qualification
Prioritize coding, review and achievable automated verification; schedule real-device and field tests at the final qualification stage. Separate software evidence from physical acceptance; use proportionate measurable criteria, never require unavailable physical equipment as a prerequisite for unrelated software work. Preserve scoped authority, no destructive operation without relevant provider evidence, and no release or physical acceptance claims without evidence. Continue proactive useful improvements, fix/retest and use only authorized free runners. This does not waive either replan, safety, license or release restrictions.

## FIL-DIR-007 — 2026-12-27 — owner direction: necessary verification only
Prioritize useful product functionality and proportionate verification. Add or run tests that materially establish changed behavior, prevent plausible regressions or enforce relevant safety/acceptance boundaries; do not duplicate coverage, inflate test counts or spend time on speculative checks. Retain required regression/build/lint and genuinely necessary security gates. Keep real-device qualification at the final stage. Record evidence, not test-count percentages as overall product completion.

## FIL-DIR-008 — 2027-01-01 — owner direction: final product software
Prioritize substantive user-facing implementation and closing real software gaps. Stop unnecessary verification, small documentation-only revisions and repetitive evidence reconciliation; keep only required build/regression/security checks for changed behavior. Preserve previously approved safety, free-runner and final device qualification boundaries.

## FIL-DIR-009 — 2027-01-02 — owner direction: remaining execution replan
Prepare a detailed stepwise remaining plan, measurable per-task acceptance, proactive omissions and five structured review/correction cycles before GitHub publication. Follow [v4.0](REMAINING-WORK-PLAN-v4.md) and [machine register](remaining-work-plan.json); existing delivery-first, free runner, necessary verification and final device gates remain. No new owner-only decision or product acceptance inferred.

## FIL-DIR-010 — 2027-01-02 — owner decisions: profiles, GPLv3, distribution and signing delegation
Owner selects app-local workspace profiles (A), GNU GPL v3 for original FILERION source, and GitHub Releases as initial distribution. Interpret the specified version conservatively as GPL-3.0-only, not an inferred permission for later versions; third-party materials and brand rights remain separate. Owner delegates the technical method of stable APK signing and asks for no personal key-management involvement. Select automated signing with a persistent protected project key, no cost and no secret exposure. Secure provisioning is blocked until an authorized secret-write mechanism and protected recovery custody are available; do not generate a disposable production identity, publish a key or bypass access controls. Channel selection is not authorization to publish a release now. [Decision record](RP-002-OWNER-DECISIONS.md) and [signing design](RELEASE-SIGNING-POLICY.md) control future execution.
