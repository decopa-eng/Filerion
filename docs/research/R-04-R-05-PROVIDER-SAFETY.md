# R-04 / R-05 — Provider contracts and safe operations, discovery pass 1

Date: 2026-12-26. Status: in progress. Pinned source files SRC-081..085; upstream descriptions and helper-level observations only, not a vulnerability verdict or runtime verification. Compare Material Files NIO2 registry/foreign copy helper, Twig FileSystem/TransferCheckpoint, and Amaze Gradle module declarations. Reuse remains subject to exact-file licensing and G8.

Proposed contract: typed lookup result (found, confirmed absent, denied, unavailable, conflict, unknown), separate capability flags for listing/stream/random access, staging, replace, durability and checkpoint support. Unknown is not absence. A provider may offer neither atomic replace nor durable resume. UI must expose this.

Proposed operation invariant: preflight -> durable journal -> stage -> verify -> commit -> verify target and revalidate source -> remove source only if policy and provider guarantees allow -> final record. Never delete an existing target before a safe replacement path exists. If provider cannot establish required durability or unchanged source, preserve source and report incomplete move. Checkpoint is not content identity; persist verified offset and version evidence and reject stale resume. Watch overflow invalidates affected cache; bounded list/stream traversal and cancellation required.

Proposed synthetic fault tests (not run): denied vs missing, remote timeout, target exists, target changes after preview, source changes with equal size/mtime, permission revoke, close/flush failure, unmount during commit, restart after each phase, partial restore and watch overflow. FIND-033..036. No production implementation, benchmark, or code copied. Next: inspect Android provider/NIO specifications and alternative libraries; test synthetic state machine only at authorized spike stage.

## Pass 2 — primary API semantics
SRC-086..088 and SRC-100: returned URI may replace identity after SAF rename; copy is non-atomic; failed non-atomic move can leave ambiguous state. Reconcile both endpoints from durable intent and require typed identity/version; do not blindly retry. Android and JDK API descriptions are not interchangeable provider evidence. FIND-042..043. No runtime test.
