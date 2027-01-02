#!/usr/bin/env python3
"""Conservative policy check for the repository's reviewed workflow template.
Not a YAML parser, account billing control, or substitute for review.
"""
import re
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
NAMES = {"advisory-details.yml", "android-build-spike.yml", "foundation-build.yml",
         "dependency-advisory-spike.yml", "patch-candidate-screen.yml",
         "patched-build-trial.yml", "planning-quality.yml",
         "residual-origin-probe.yml", "sdk-feasibility.yml", "toolchain-preflight.yml", "vendor-guava-metadata.yml", "connect-candidate-review.yml", "connect-graph-review.yml", "connect-functional-review.yml", "connect-android-review.yml", "remote-provider-passive.yml", "sftp-candidate-review.yml", "sftp-origin-review.yml", "sftp-android-review.yml", "ftps-candidate-review.yml", "ftps-android-review.yml", "smb-runtime-review.yml", "smb-transport-gate-review.yml", "smb-server-fixture-review.yml", "smb-android-compile-review.yml", "smb-graph-license-review.yml", "smb-provenance-review.yml", "smb-publisher-review.yml", "smb-bc-upgrade-review.yml", "smb-android-package-review.yml", "vault-streaming-review.yml", "vault-streaming-graph-review.yml", "vault-streaming-fixture.yml", "vault-streaming-adapter.yml", "vault-notice-review.yml", "vault-package-compare.yml", "vault-origin-review.yml", "standard-package-compare.yml", "standard-runtime-review.yml", "standard-build-review.yml", "gradle-security-update.yml", "patched-gradle-graph.yml", "split-merge-integrity-review.yml", "runtime-license-sources.yml"}
GUARD = "    if: github.repository == 'decopa-eng/Filerion' && github.ref == 'refs/heads/main' && github.event.repository.private == false"


def check(text):
    def require(condition, reason):
        if not condition:
            raise ValueError(reason)
    # Fail closed on unexpected runner, guard, permissions or job count.
    require(re.findall(r"(?m)^[ \t]*runs-on\s*:.*$", text) == ["    runs-on: ubuntu-24.04"], "runner")
    require(re.findall(r"(?m)^    if:.*$", text) == [GUARD], "public main guard")
    require(re.findall(r"(?m)^[ \t]*permissions\s*:.*$", text) == ["permissions:"], "permissions")
    require(re.search(r"(?m)^permissions:\n  contents: read\n\n", text) is not None, "read-only permissions")
    require(re.findall(r"(?m)^[ \t]*branches\s*:.*$", text) == ["    branches: [main]"], "main trigger")
    require(re.search(r"(?m)^on:\n  push:\n    branches: \[main\]\n", text) is not None, "trigger shape")
    require(not re.search(r"(?m)^  (?!push:|workflow_dispatch:)[A-Za-z_][A-Za-z0-9_-]*:\s*$", text.split("\npermissions:", 1)[0]), "unexpected trigger")
    require(not re.search(r"(?m)^[ \t]*(?:-\s*)?uses\s*:", text), "external action or reusable workflow")
    limits = re.findall(r"(?m)^    timeout-minutes: ([0-9]+)$", text)
    require(len(limits) == 1 and 1 <= int(limits[0]) <= 20, "timeout")
    require(re.search(r"(?m)^jobs:\n  [A-Za-z0-9_-]+:\n" + re.escape(GUARD) + r"\n    runs-on: ubuntu-24.04\n", text) is not None, "job shape")
    jobs = text.split("\njobs:\n", 1)[1]
    require(len(re.findall(r"(?m)^  [A-Za-z0-9_-]+:\s*$", jobs)) == 1, "extra job")


def main():
    paths = list((ROOT / ".github/workflows").iterdir())
    if {p.name for p in paths} != NAMES or any(not p.is_file() or p.is_symlink() for p in paths):
        raise ValueError("unreviewed workflow inventory")
    for p in sorted(paths):
        check(p.read_text(encoding="utf-8"))
    baseline = (ROOT / ".github/workflows/planning-quality.yml").read_text(encoding="utf-8")
    mutations = [
        ("runs-on: ubuntu-24.04", "runs-on: self-hosted"),
        ("runs-on: ubuntu-24.04", "runs-on: ubuntu-latest-16-cores"),
        (GUARD, "    if: true"),
        ("contents: read", "contents: write"),
        ("branches: [main]", "branches: [dev]"),
        ("  workflow_dispatch:", "  pull_request:"),
        ("timeout-minutes: 5", "timeout-minutes: 120"),
        ("      - name: Record runner versions", "      - uses: actions/checkout@v4\n      - name: Record runner versions"),
    ]
    for old, new in mutations:
        if baseline.count(old) != 1:
            raise ValueError("review changed regression anchor")
        try:
            check(baseline.replace(old, new))
        except ValueError:
            continue
        raise AssertionError("accepted forbidden workflow mutation")
    print(f"Free runner policy: {len(paths)} workflows, {len(mutations)} rejected mutations")


if __name__ == "__main__":
    main()
