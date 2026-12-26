# Model admission policy probe — 2026-12-26

SRC-316, FIND-127. V8 executed the function in docs/research/experiments/MODEL-ADMISSION-PROBE.js twice with identical outputs; Node wrapper is a reproducer, not a Node execution.

```json
{"boolean":64,"unknown":30,"missing":6,"malformed":5,"total":105}
```

64 Boolean combinations, 30 nonboolean field cases, six missing fields, five malformed records; 105 checks per run, 210 executions. Own field and exact true required. Abstract supplied facts, not actual consent/grant/version/signature/resource/network or OCR verification. No production use; bind evidence to current profile/object/model and handle races, revocation and stale state. No model bytes processed.
