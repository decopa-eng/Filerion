# Target-name and size preflight probe — 2026-12-26

SRC-218, FIND-094/095. Original host-only Python model; ran twice with identical output. No real filesystem operation. Git blob 1efbd3e149d83bac4ee75924558ee6a21c1b8707; SHA-256 72e69ba3e895420ef2d37bcf2ae55cc96c5ab2e60a2c831a41c08f07bb5283d0.

Run: `python docs/research/experiments/NAME-PREFLIGHT-PROBE.py`.

```json
{"collision_candidate_groups": 3, "fat32_boundary_cases": 5, "invalid_names": 17, "raw_names_preserved": 7, "valid_names": 6}
```

The profile is intentionally conservative; its Unicode NFC/casefold key marks possible collisions (including ß/ss), not actual Windows/SMB/exFAT equivalence. Positive results do not guarantee provider acceptance. UTF-16 component length is a candidate limit, not full path or all filesystems rule. No automatic normalization or rename; actual target validation and commit-time no-replace required. FAT32 tests are integer comparisons, not large-file writes. No driver, mount, device, benchmark or production implementation.
