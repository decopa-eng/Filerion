#!/usr/bin/env python3
"""Compare observed artifacts without executing downloaded code."""
import hashlib
import io
import json
import os
import re
import tempfile
import zipfile
from pathlib import Path, PurePosixPath
from probe_toolchain import fetch, verify_sha, digest

ROOT = Path(__file__).resolve().parents[1]
BASE = "https://repo.maven.apache.org/maven2"
PART = re.compile(r"[A-Za-z0-9_][A-Za-z0-9_.+-]*")
HASH = re.compile(r"[0-9a-f]{64}")
MAX_ARTIFACT = 50_000_000
MAX_TOTAL = 250_000_000


def artifact_rows(record):
    inventory = record["inventory"]
    matches = record["advisory_matches"]
    index = {x["coordinate"]: x for x in inventory}
    if len(index) != len(inventory) or len({x["coordinate"] for x in matches}) != len(matches):
        raise ValueError("duplicate coordinate")
    rows = []
    for match in matches:
        coord = match["coordinate"]
        parts = coord.split(":")
        if len(parts) != 3 or any(not PART.fullmatch(x) or ".." in x for x in parts):
            raise ValueError("invalid coordinate")
        group, artifact, version = parts
        prefix = artifact + "-" + version
        items = index[coord]["artifacts"]
        if not items or len({x["name"] for x in items}) != len(items):
            raise ValueError("invalid artifact inventory")
        for item in items:
            name = item["name"]
            if name not in {prefix + ext for ext in (".jar", ".pom", ".module")}:
                raise ValueError("unexpected artifact name")
            hashes = item["sha256"]
            if len(hashes) != 1 or not HASH.fullmatch(hashes[0]):
                raise ValueError("ambiguous or invalid checksum")
            rows.append({"coordinate": coord, "name": name, "expected_observed_sha256": hashes[0],
                         "binary": name.endswith(".jar"),
                         "origin_url": f"{BASE}/{group.replace('.', '/')}/{artifact}/{version}/{name}"})
    return rows


def distribution_matches(archive, rows):
    """Direct JAR members: name and exact SHA; no shaded-class claim."""
    targets = {r["name"]: r for r in rows if r["binary"]}
    if len(targets) != sum(r["binary"] for r in rows):
        raise ValueError("ambiguous binary basename")
    out = []
    with zipfile.ZipFile(archive) as z:
        infos = z.infolist()
        if len(infos) > 20_000 or len({i.filename for i in infos}) != len(infos):
            raise ValueError("invalid distribution member inventory")
        for i in infos:
            p = PurePosixPath(i.filename)
            if p.is_absolute() or ".." in p.parts or chr(92) in i.filename:
                raise ValueError("unsafe archive member")
            if i.is_dir() or p.name not in targets:
                continue
            if not 0 < i.file_size <= MAX_ARTIFACT:
                raise ValueError("unexpected member size")
            with z.open(i) as stream:
                sha = hashlib.file_digest(stream, "sha256").hexdigest()
            r = targets[p.name]
            out.append({"coordinate": r["coordinate"], "member": i.filename,
                        "sha256": sha, "exact_observed_hash": sha == r["expected_observed_sha256"]})
    return out


def self_test():
    data = b"synthetic jar"
    sha = hashlib.sha256(data).hexdigest()
    coord = "org.example:sample:1.0"
    name = "sample-1.0.jar"
    base = {"inventory": [{"coordinate": coord, "artifacts": [{"name": name, "sha256": [sha]}]}],
            "advisory_matches": [{"coordinate": coord}]}
    rows = artifact_rows(base)
    assert rows[0]["origin_url"] == BASE + "/org/example/sample/1.0/" + name
    def archive(entries):
        stream = io.BytesIO()
        with zipfile.ZipFile(stream, "w") as z:
            for path, payload in entries:
                z.writestr(path, payload)
        stream.seek(0)
        return stream
    assert distribution_matches(archive([("gradle/lib/" + name, data)]), rows)[0]["exact_observed_hash"]
    assert not distribution_matches(archive([("gradle/lib/" + name, b"different")]), rows)[0]["exact_observed_hash"]
    assert not distribution_matches(archive([("gradle/lib/other.jar", data)]), rows)
    for mutation in ("coordinate", "name", "hash", "duplicate"):
        bad = json.loads(json.dumps(base))
        if mutation == "coordinate":
            bad["advisory_matches"][0]["coordinate"] = "org.example:../sample:1.0"
        elif mutation == "name":
            bad["inventory"][0]["artifacts"][0]["name"] = "../" + name
        elif mutation == "hash":
            bad["inventory"][0]["artifacts"][0]["sha256"].append("0" * 64)
        else:
            bad["inventory"].append(bad["inventory"][0])
        try:
            artifact_rows(bad)
        except ValueError:
            continue
        raise AssertionError("accepted invalid " + mutation)
    try:
        distribution_matches(archive([("../" + name, data)]), rows)
    except ValueError:
        pass
    else:
        raise AssertionError("accepted traversal member")
    print("ORIGIN_FIXTURES 9 passed", flush=True)


def main():
    self_test()
    if (os.environ.get("GITHUB_REPOSITORY"), os.environ.get("GITHUB_REF"),
            os.environ.get("RUNNER_ENVIRONMENT")) != ("decopa-eng/Filerion", "refs/heads/main", "github-hosted"):
        raise SystemExit("Designated disposable public runner only")
    record = json.loads((ROOT / "docs/research/experiments/PATCHED-BUILD-RUN-031.json").read_text())
    rows = artifact_rows(record)
    if record["run"] != "RUN-031" or len(record["advisory_matches"]) != 19 or sum(x["binary"] for x in rows) != 18:
        raise ValueError("review changed experiment")
    profiles = json.loads((ROOT / "docs/research/TOOLCHAIN-SPIKE-PROFILES.json").read_text())
    p = next(x for x in profiles["candidate_profiles"] if x["id"] == "TC-A")
    if p["gradle"] != "9.5.1":
        raise ValueError("review changed distribution")
    with tempfile.TemporaryDirectory(prefix="filerion-origin-") as td:
        work = Path(td)
        dist = work / "gradle.zip"
        fetch("https://services.gradle.org/distributions/gradle-9.5.1-bin.zip", dist, MAX_TOTAL, 180)
        verify_sha(dist, p["gradle_bin_sha256_expected"])
        bundled = distribution_matches(dist, rows)
        for item in bundled:
            print("ORIGIN_DIST " + json.dumps(item), flush=True)
        total = 0
        outcomes = []
        for i, row in enumerate(rows):
            path = work / str(i)
            fetch(row["origin_url"], path, min(MAX_ARTIFACT, MAX_TOTAL - total), 45)
            total += path.stat().st_size
            actual = digest(path)
            item = {**row, "retrieved_sha256": actual, "bytes": path.stat().st_size,
                    "matches_previous_observation": actual == row["expected_observed_sha256"]}
            print("ORIGIN_FETCH " + json.dumps(item), flush=True)
            outcomes.append(item)
            path.unlink()
            if total >= MAX_TOTAL and i + 1 < len(rows):
                raise ValueError("download budget exhausted")
        result = {"coordinate_count": len(record["advisory_matches"]), "artifacts": len(rows),
                  "binary_artifacts": sum(x["binary"] for x in rows),
                  "origin_consistency_matches": sum(x["matches_previous_observation"] for x in outcomes),
                  "distribution_exact_matches": sum(x["exact_observed_hash"] for x in bundled),
                  "distribution_named_members": len(bundled), "gradle_zip_verified": True,
                  "independent_binary_trust": False, "class_loading": "not_run",
                  "shaded_or_nested_scan": "not_run", "license_clearance": False, "dependency_adoption": False}
        print("ORIGIN_RESULT " + json.dumps(result), flush=True)
        if result["origin_consistency_matches"] != len(rows):
            raise SystemExit("Artifact mismatch; retain blocker")


if __name__ == "__main__":
    import sys
    if sys.argv[1:] == ["--self-test"]:
        self_test()
    elif not sys.argv[1:]:
        main()
    else:
        raise SystemExit("Unsupported arguments")
