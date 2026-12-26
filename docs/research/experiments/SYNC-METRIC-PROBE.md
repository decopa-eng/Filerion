# Sync deletion and percentile model — 2026-12-26

SRC-295, FIND-121/123. Original stdlib Python code, executed twice in Linux with identical output. Git blob bba2265cd0325cef24cd9643fc2735506cd1ec7c; SHA-256 47fa5eb14036bc2c10fae7d90ff5900cc48858b85ad8d9f6fab1f58b3e54bfea.

Run: `python docs/research/experiments/SYNC-METRIC-PROBE.py`.

```json
{"boolean_cases": 128, "percentile_cases": 7, "threshold_cases": 8, "unknown_cases": 7}
```

150 checks per run, 300 executions, 150 distinct cases. Seven Boolean facts and unknown values, sample count/fraction limits, and nearest-rank percentile arithmetic including invalid samples. No real deletion, backup, provider or performance measurement. Illustrative limits 10 and 5% are NOT approved product defaults. Fixed seven-element fixture only; production must use typed mandatory evidence, validated thresholds, trustworthy denominator and atomic/conditional authority. The model does not validate shape or threshold configuration, prove facts or prevent concurrent changes; no production reuse without redesign. Percentiles on synthetic values only; small samples are not sufficient for reliable tail estimates.
