# Lint-scoped Guava candidate — research only

RUN-041 [evidence](GUAVA-SCOPE-RUN-041.json): 63 resolution records, 41 old-version rows across 10 configurations, 698 exact old-JAR load events (lint 284, release 207, offline release 207). Android Lint and UTP graphs are separate; actual UTP device runtime not exercised. The seven buildscript constraints remain insufficient by themselves.

Evaluate only the exact existing androidLintTool configuration in the disposable fixture using a scoped resolutionStrategy.force of the already screened 33.7.2-jre. This is a narrow compatibility experiment, not a vendor-supported production fix. No global rule, no application/runtime or UTP changes. Fail closed unless five lint observations select exactly patched Guava, observed old-UTP configuration set unchanged, no exact/name old JAR load detected in bounded trace, prior APK hash unchanged, all existing compile/lint/R8/strict offline/SDK/OSV checks pass. No absence claim beyond trace coverage. Reassess supported official tuple separately; UTP remains open and actual device tests not run.

[Build probe](../../../scripts/probe_patched_build.py), [workflow](../../../.github/workflows/patched-build-trial.yml). Free public standard runner only. Execution pending.

RUN-043 [result](LINT-GUAVA-PATCH-RUN-043.json) successful; no observed exact/name residual JAR load. Nine UTP configurations and 19 advisory-matched metadata coordinates remain. Next [vendor POM comparison](VENDOR-GUAVA-METADATA.md).
