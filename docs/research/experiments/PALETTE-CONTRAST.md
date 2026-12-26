# Opaque brand-token contrast probe — 2026-12-26

SRC-190; FIND-083. Executed probe function twice in V8 using current approved palette.json; identical outputs. Two reference checks (black/white=21, white/white=1) and 11 pair classifications per execution. Node wrapper is a reproducer, not a claimed Node run. Threshold comparisons use unrounded values. Source references SRC-187..189. No token changed.

| Foreground | Background | Ratio (display rounded) | Normal text >=4.5 | Relevant non-text >=3 |
|---|---|---:|---|---|
| primary | darkBackground | 2.6095 | no | no |
| primary | darkSurface | 2.2272 | no | no |
| darkForeground | primary | 6.3996 | yes | yes |
| accent | darkBackground | 8.8432 | yes | yes |
| accent | darkSurface | 7.5475 | yes | yes |
| darkMuted | darkSurface | 7.7306 | yes | yes |
| darkForeground | darkSurface | 14.2530 | yes | yes |
| darkForeground | accent | 1.8884 | no | no |
| darkBackground | accent | 8.8432 | yes | yes |
| metallicSilver | darkBackground | 12.0582 | yes | yes |
| primary | amoledBackgroundReference | 2.9963 | no | no |

Primary on pure black is 2.9963, not a passing 3:1 despite rounding to 3.00. Frost White on primary and Deep Navy on accent are suitable candidate pairs; use accent for necessary outline contrast on dark surfaces. Logo artwork is not changed. No measured screen, dynamic color, disabled state, alpha blending, gradients, focus, typography or accessibility certification. Re-run against semantic light/dark/AMOLED tokens and actual components at Foundation and qualification.
