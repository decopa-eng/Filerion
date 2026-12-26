# Host AES-GCM API probe — 2026-12-26

SRC-268, FIND-108. Original research script using already installed Python cryptography 46.0.4, Python 3.13.5, Linux; synthetic random keys and short messages only. Executed twice, same result (random ciphertext not compared). Git blob 4dec32bae480c4b71d326836df114bfaa3475341; SHA-256 6f0d841739afeb3487323a194b995613a06f2109518318433029bf094e30c875.

Reproduce with same host dependency in isolated environment: `python docs/research/experiments/VAULT-AEAD-PROBE.py`.

```json
{"authentic_old_ciphertext_accepted": true, "cryptography": "46.0.4", "invalid_tag_cases": 8, "positive_checks": 4, "replay_accepted": true}
```

Four positive checks: two independent key wrappers recover the synthetic vault key; recovery wrapping under a new device key; current ciphertext decrypts. Eight negative cases rejected (wrong keys, changed contexts, truncation, trailing bytes, nonce change, ciphertext change). Two deliberately expected counterexamples: older authentic ciphertext and replay of current ciphertext accepted, demonstrating that authentication alone is not freshness. 14 checks per run, 28 scenario executions; not 28 distinct cases. This is not a proposed wire format, proof of nonce uniqueness, key lifecycle security, KDF or rollback protection, secure erasure, password recovery, streaming AEAD, Tink or Android Keystore test. Host library used only for research, not adopted; no dependency added to product and no key or ciphertext recorded. New-device behavior is simulated with ordinary random keys, not Android hardware or backup restore.
