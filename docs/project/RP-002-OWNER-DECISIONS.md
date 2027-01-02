# RP-002 — owner decisions (FIL-DIR-010)

Date: 2027-01-02. Status: **accepted for decision scope only**. Baseline `467f81cdeed9fd0d877c2ef26f337c646865a89e`.

| Item | Decision | Remaining work |
|---|---|---|
| Profile identity | A — app-local workspace profiles | Gate 1 architecture and RP-027 implementation, actual device isolation. Not an OS security boundary. |
| Original source code | GNU GPL version 3; interpreted as SPDX GPL-3.0-only (no unspecified later-version grant) | Exact file-level rights and third-party compatibility, notice/source bundle, release review. |
| Initial channel | GitHub Releases | Build and verify release candidate, publish only under separate explicit release authorization. |
| Signing | Delegated automated persistent key; no owner key handling in routine workflow | Authorized secure key provisioning and protected recovery custody; actual certificate pin, verified upgrade and release gate. |

The owner selected the first three items explicitly and delegated the signing method. The version-only interpretation is a conservative technical licensing interpretation, not a later-version grant. The root [LICENSE](../../LICENSE) contains the verbatim GPLv3 text from [GitHub's license template](https://github.com/github/choosealicense.com/blob/gh-pages/_licenses/gpl-3.0.txt), observed blob `63df3ca76e959a38b4ab1fcda86f418f928e51e1`. Original FILERION software source and build/test scripts are covered; separately licensed third-party code/text/assets retain their terms. No brand/trademark grant or claim of third-party relicensing.

The historical two selected runtime coordinates Kotlin stdlib and JetBrains annotations declare Apache-2.0 ([evidence](../quality/RUNTIME-LICENSE-EVIDENCE-2026-12-29.md)); Apache-2.0 is compatible with GPLv3 in principle, not proof of exact artifact compliance. Consult [GNU license list](https://www.gnu.org/licenses/license-list.html#apache2) and [GPLv3 text](https://www.gnu.org/licenses/gpl-3.0.html). Before conveying binaries provide exact corresponding source, applicable copyright and notices, build/install scripts and any applicable installation information; verify actual dependency graph and terms. No new third-party admission or distribution clearance.

See [profile design](TST-286-PROFILE-ISOLATION-DESIGN.md) and [release signing policy](RELEASE-SIGNING-POLICY.md). Signing policy selection is complete, secure implementation remains blocked. No test verdict promoted: TST-119/TST-241/TST-268/TST-286 remain not_run until their complete scenarios have evidence. No release, new credentials, device access or account settings change performed.
