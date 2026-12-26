#!/usr/bin/env python3
"""Read-only vendor POM comparison; direct declarations are not resolved graphs."""
import json
import os
import re
import tempfile
import xml.etree.ElementTree as ET
from pathlib import Path
from probe_toolchain import fetch, digest
from probe_patch_candidates import coordinates
from probe_dependency_advisories import collect

ROOT = Path(__file__).resolve().parents[1]
BASE = "https://dl.google.com/dl/android/maven2"
GUAVA = "com.google.guava:guava"
PINS = ("9.3.1", "9.3.2", "9.4.1", "9.5.3")
MODULES = (("com.android.tools", "common"),
           ("com.android.tools", "sdk-common"),
           ("com.android.tools.lint", "lint"),
           ("com.android.tools.lint", "lint-api"),
           ("com.android.tools.lint", "lint-checks"),
           ("com.android.tools.analytics-library", "shared"),
           ("com.android.tools.utp", "android-test-plugin-result-listener-gradle"))
VERSION = re.compile(r"[0-9]+(?:\.[0-9]+){1,3}-(?:jre|android)")


def declarations(root):
    coordinates(root)
    ns = root.tag[:-len("project")]
    def field(node, name):
        v = node.findall(ns + name)
        if len(v) > 1:
            raise ValueError("Duplicate dependency field")
        return v[0].text.strip() if v and v[0].text else None
    result = []
    for path, scope in ((ns + "dependencies/" + ns + "dependency", "direct"),
                        (ns + "dependencyManagement/" + ns + "dependencies/" + ns + "dependency", "managed")):
        for dep in root.findall(path):
            if (field(dep, "groupId"), field(dep, "artifactId")) != ("com.google.guava", "guava"):
                continue
            version = field(dep, "version")
            result.append({"kind": scope, "version_literal": version,
                           "exact_version": version if version and VERSION.fullmatch(version) else None,
                           "scope": field(dep, "scope"), "optional": field(dep, "optional")})
    return result


def self_test():
    def parse(body, ns=""):
        return declarations(ET.fromstring(f'<project{ns}><groupId>g</groupId><artifactId>a</artifactId><version>1</version>{body}</project>'))
    dep = "<dependency><groupId>com.google.guava</groupId><artifactId>guava</artifactId><version>33.4.0-jre</version></dependency>"
    assert parse("<dependencies>"+dep+"</dependencies>")[0]["exact_version"] == "33.4.0-jre"
    assert parse("<dependencies>"+dep+"</dependencies>", ' xmlns="http://maven.apache.org/POM/4.0.0"')[0]["kind"] == "direct"
    assert parse("<dependencyManagement><dependencies>"+dep+"</dependencies></dependencyManagement>")[0]["kind"] == "managed"
    assert parse("<dependencies>"+dep.replace("33.4.0-jre", "${guava.version}")+"</dependencies>")[0]["exact_version"] is None
    assert parse("<dependencies>"+dep.replace("<version>33.4.0-jre</version>", "")+"</dependencies>")[0]["exact_version"] is None
    assert parse("<dependencies>"+dep.replace("com.google.guava", "other.group")+"</dependencies>") == []
    try:
        parse("<dependencies>"+dep.replace("<version>", "<version>1</version><version>")+"</dependencies>")
    except ValueError:
        pass
    else:
        raise AssertionError("duplicate version accepted")
    print("VENDOR_METADATA_FIXTURES 7 passed", flush=True)


def main():
    if (os.environ.get("GITHUB_REPOSITORY"), os.environ.get("GITHUB_REF"),
        os.environ.get("RUNNER_ENVIRONMENT")) != ("decopa-eng/Filerion", "refs/heads/main", "github-hosted"):
        raise SystemExit("Designated disposable public runner only")
    self_test()
    profiles = json.loads((ROOT / "docs/research/TOOLCHAIN-SPIKE-PROFILES.json").read_text())["candidate_profiles"]
    if tuple(x["agp"] for x in profiles) != PINS:
        raise ValueError("Review changed profile pins")
    rows = []
    with tempfile.TemporaryDirectory(prefix="filerion-vendor-poms-") as tmp:
        for profile in profiles:
            agp = profile["agp"]
            # Android tools version convention is a candidate, not assumed verified.
            major, minor, patch = map(int, agp.split("."))
            tool = f"{major + 23}.{minor}.{patch}"
            for group, artifact, version in [("com.android.tools.build", "gradle", agp)] + [
                    (g, a, tool) for g, a in MODULES]:
                coordinate = f"{group}:{artifact}:{version}"
                path = Path(tmp) / f"{len(rows)}.pom"
                url = f"{BASE}/{group.replace('.', '/')}/{artifact}/{version}/{artifact}-{version}.pom"
                row = {"profile": profile["id"], "coordinate": coordinate, "url": url,
                       "observed": False, "guava_declarations": [], "independent_trust": False}
                try:
                    fetch(url, path, 2_000_000, 30)
                    root = ET.parse(path).getroot()
                    if coordinates(root) != (group, artifact, version):
                        raise ValueError("coordinate mismatch")
                    row.update(observed=True, sha256_observed=digest(path),
                               guava_declarations=declarations(root))
                except Exception as exc:
                    row["error_type"] = type(exc).__name__
                rows.append(row)
                print("VENDOR_POM " + json.dumps(row, sort_keys=True), flush=True)
    versions = sorted({d["exact_version"] for r in rows for d in r["guava_declarations"] if d["exact_version"]})
    if len(versions) > 32:
        raise ValueError("version inventory limit")
    queries = [{"package": {"name": GUAVA, "ecosystem": "Maven"}, "version": v} for v in versions]
    matches = collect(queries) if queries else []
    result = {"profiles": len(profiles), "requested_poms": len(rows),
              "observed_poms": sum(r["observed"] for r in rows),
              "exact_guava_versions": dict(zip(versions, matches)),
              "resolved_graph": False, "compatibility_tested": False,
              "vendor_support_verified": False, "dependency_adoption": False}
    print("VENDOR_METADATA " + json.dumps(result, sort_keys=True), flush=True)
    if not all(r["observed"] for r in rows) or not versions:
        raise SystemExit("Incomplete vendor metadata; retain blocker")


if __name__ == "__main__":
    main()
