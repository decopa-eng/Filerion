# FILERION — canonical index

| Record | Purpose |
|---|---|
| [Agent instructions](../AGENTS.md) | How every future agent works |
| [Current state](../PROJECT-STATE.md) | Resume point and blockers |
| [Owner directives](project/DIRECTIVES.md) | Approved instructions vs proposals |
| [Work plan](project/WORK-PLAN.md) | Phases and mandatory replan |
| [Work packages](project/work-packages.json) | Machine-readable task index |
| [Feature register](product/features.json) | FLR-01..40, CORE-01..16 proposed scope |
| [Research protocol](research/PROTOCOL.md) | Search breadth, evidence, acceptance |
| [Research topics](research/topics.json) | R-01..20 backlog |
| [Source register](research/sources.json) | SRC IDs and evidence |
| [Findings register](project/findings.json) | FIND IDs, issues and dispositions |
| [Quality gates](quality/ACCEPTANCE.md) | Test evidence and stop conditions |
| [Work log](project/WORK-LOG.md) | Chronological changes and review |
| [Brand decision](brand/BRAND-IDENTITY.md) | Approved identity, original artwork |

ID convention: FIL-DIR (owner instructions), FIL-BRAND (brand), FLR (feature areas), CORE (shared responsibilities), REQ (atomic requirement), R (research), SRC (source), FIND (finding), ADR (technical decision), WP (work package), TST (test), RUN (execution evidence), LOG (session). Allocate monotonic unique IDs within each family, never renumber; record supersedes/related IDs. Atomic requirements and test records are generated during research synthesis; no fake placeholder passing tests.
