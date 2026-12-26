# Negative evidence and overlooked needs — discovery pass

All reports below read via GitHub API at 2026-12-26. Report status is not proof of reproduction or absence of fix; no competitor runtime tested. See SRC-337 for separate host guard evidence.

| Report/date | Reported behavior / evidence limitation | FILERION regression or design obligation |
|---|---|---|
| #1664 / 2026-10-22 (open) | Reported cross-representation same-object Save As replacement deletes original; AI-assisted reporter analysis, not reproduced. | Cross-provider alias, same-object Save As, no destructive replacement on unknown identity |
| #1543 / 2026-04-05 (open) | Reported source/target loss after skip during USB cut/paste collision; not reproduced. | Skip/cancel preserve both; source/target content and identities checked |
| #603 / 2021-10-14 (closed) | Historical report: incomplete recursive SAF copy when loading results treated as final; closed 2022-02-10, no fix-version verified. | Incremental SAF cursor, notification, bounded wait and incomplete recursive result |
| #1331 / 2024-10-25 (open) | Reported WebDAV download truncation/corruption; not reproduced or causally attributed. | Short read, truncation, expected length/digest, lost ACK and source retained |
| #1411 / 2025-04-07 (open) | Reported deletion did not yield expected free space; cause unknown. | Logical versus allocated versus actually freed bytes, trash and aliases |
| #870 / 2022-10-11 (open) | Historical share-to-save feature request, not evidence of current absence. | Share-to-save, multiple incoming URIs, bounded staging, explicit destination and grant expiry |

Additional cross-cutting needs: settings and workspace export without secrets, independent vault recovery and uninstall warning, signing/channel migration, offline/outdated capability indication, provider-specific diagnostic export with redaction, accessibility and RTL/pseudolocale regression, no automatic destructive resumption, explicit representation and metadata loss report. Map to existing FLR/CORE; R-20 assigns atomic requirements and owners of residual tests rather than inventing features. Preserve earlier R-18 reports (SRC-116/117); no restricted-directory workaround. Actual discovery surfaces include GitHub, F-Droid, SourceForge and official docs as prior records show; not all forges searched, no broad community survey or private competitor access. Open unknowns and exclusions remain tracked. No market-wide saturation claim.
