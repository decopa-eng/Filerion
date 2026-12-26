# SafeCore evidence guard experiment — 2026-12-26

SRC-137, FIND-064 and FIND-066. Executed the identical runModel function in Code Mode (V8); Node command is a reproducer, not a claimed Node run. Original synthetic code; no user data or filesystem/network operations.

Results: {"guard_cases":288,"boolean_allowed":1,"boolean_denied":255,"mutants_detected":8,"recovery_cases":448}.

The guard has eight independent required true facts: durable intent, verified and durable target, target protected during deletion, exact source version, conditional deletion capability, authorization, non-aliasing. 256 Boolean combinations (only all true permits deletion), 32 unknown/nonboolean inputs and 8 single-guard omission mutants. Recovery enumerates seven abstract journal stages, four source and target observations and two Boolean evidence flags; no restart automatically replays deletion. A recorded done state is historical only, not a claim about current target existence. Lost delete acknowledgement can reconcile only with explicit delete proof and matching durable target; otherwise hold. The tests check the intended policy, not a concurrent provider implementation. They do not establish that any Android provider can supply the facts, that retention survives external mutation, or that a journal is durable. Real process interruption, storage failure, concurrent edits, permission changes, directory/symlink semantics and power loss remain to test. No production code or adoption.

Reproducer: `node docs/research/experiments/SAFECORE-EVIDENCE-MODEL.js`. All numbers are model cases, not physical I/O tests.
