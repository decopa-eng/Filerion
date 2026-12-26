#!/usr/bin/env python3
"""Metadata-only candidate screening; no plugin installation or version override."""
import json
import os
import tempfile
from pathlib import Path
import xml.etree.ElementTree as ET
from probe_toolchain import fetch, digest
from probe_dependency_advisories import collect

ROOT = Path(__file__).resolve().parents[1]

def coordinates(root):
    if root.tag not in ("project", "{http://maven.apache.org/POM/4.0.0}project"):
        raise ValueError("Unexpected POM root")
    ns = root.tag[:-len("project")]
    def field(node, name):
        if node is None:
            return None
        values = node.findall(ns + name)
        if len(values) > 1:
            raise ValueError("Duplicate POM field")
        return values[0].text.strip() if values and values[0].text else None
    parents = root.findall(ns + "parent")
    if len(parents) > 1:
        raise ValueError("Duplicate parent")
    parent = parents[0] if parents else None
    return (field(root, "groupId") or field(parent, "groupId"),
            field(root, "artifactId"), field(root, "version") or field(parent, "version"))

def pom(base, group, artifact, version, directory):
    path = directory / (artifact + "-" + version + ".pom")
    url = f"{base}/{group.replace('.', '/')}/{artifact}/{version}/{path.name}"
    fetch(url, path, 2_000_000, 45)
    actual = coordinates(ET.parse(path).getroot())
    if actual != (group, artifact, version):
        raise ValueError(f"POM coordinate mismatch: {actual}")
    return {"coordinate": ":".join(actual), "sha256_observed": digest(path),
            "bytes": path.stat().st_size, "origin": url, "trusted_artifact_verified": False}

def self_test():
    for ns in ("", ' xmlns="http://maven.apache.org/POM/4.0.0"'):
        xml = f"<project{ns}><groupId>g</groupId><artifactId>a</artifactId><version>1</version></project>"
        assert coordinates(ET.fromstring(xml)) == ("g", "a", "1")
    assert coordinates(ET.fromstring("<project><parent><groupId>g</groupId><version>1</version></parent><artifactId>a</artifactId></project>")) == ("g", "a", "1")
    for invalid in ("<html/>", "<project><groupId>g</groupId><groupId>x</groupId></project>", '<project xmlns="urn:unknown"/>'):
        try:
            coordinates(ET.fromstring(invalid))
        except ValueError:
            continue
        raise AssertionError("Invalid POM accepted")
    print("POM parser fixtures: 6/6", flush=True)

def main(utp_family=False):
    if (os.environ.get("GITHUB_REPOSITORY"), os.environ.get("GITHUB_REF"),
        os.environ.get("RUNNER_ENVIRONMENT")) != ("decopa-eng/Filerion", "refs/heads/main", "github-hosted"):
        raise SystemExit("Designated disposable public runner only")
    self_test()
    if utp_family:
        manifest = json.loads((ROOT / "docs/research/experiments/UTP-NETTY-FAMILY-CANDIDATES.json").read_text())
        evidence = json.loads((ROOT / "docs/research/experiments/LINT-FULL-RUN-054.json").read_text())
        rows = manifest["candidates"]
        observed = {r["coordinate"].split(":")[1] for r in evidence["netty_inventory"]}
        if (manifest["source_run"] != "RUN-054" or evidence["run"] != "RUN-054" or
                len(rows) != 12 or {r["artifact"] for r in rows} != observed or
                any(r["group"] != "io.netty" or r["version"] != "4.1.137.Final" or
                    r["kind"] != ("metadata_parent" if r["artifact"] == "netty-parent" else "binary_candidate")
                    for r in rows)):
            raise ValueError("Unexpected Netty family inventory")
    else:
        rows = json.loads((ROOT / "docs/research/experiments/DEPENDENCY-PATCH-CANDIDATES.json").read_text())["candidates"]
        if len(rows) != 13:
            raise ValueError("Unexpected candidate inventory")
    queries = [{"package": {"name": x["group"] + ":" + x["artifact"], "ecosystem": "Maven"},
                "version": x["version"]} for x in rows]
    matches = collect(queries)
    outcomes = []
    with tempfile.TemporaryDirectory() as tmp:
        for i, row in enumerate(rows):
            try:
                directory = Path(tmp) / str(i)
                directory.mkdir()
                observed = pom("https://repo.maven.apache.org/maven2", row["group"], row["artifact"], row["version"], directory)
                entry = {**row, "pom_observed": observed, "advisories": matches[i],
                         "screened": True, "adopted": False}
            except Exception as exc:
                entry = {**row, "pom_observed": None, "advisories": matches[i],
                         "screened": False, "error": str(exc), "adopted": False}
            outcomes.append(entry)
            print("PATCH_CANDIDATE " + json.dumps(entry, sort_keys=True), flush=True)
    print(json.dumps({"scope": "utp_netty_family" if utp_family else "original_candidates", "candidate_count": len(outcomes), "pom_confirmed": sum(x["screened"] for x in outcomes),
                      "no_osv_match_with_pom": sum(x["screened"] and not x["advisories"] for x in outcomes),
                      "osv_matched": sum(bool(x["advisories"]) for x in outcomes),
                      "compatibility_tested": False, "dependency_adoption": False}), flush=True)
    if any(not x["screened"] for x in outcomes):
        raise SystemExit("Candidate metadata unavailable; retain blocker")
    if utp_family and any(x["advisories"] for x in outcomes):
        raise SystemExit("Candidate advisory match; retain blocker")

if __name__ == "__main__":
    import sys
    if sys.argv[1:] not in ([], ["--utp-family"]):
        raise SystemExit("Unsupported arguments")
    main(utp_family=sys.argv[1:] == ["--utp-family"])
