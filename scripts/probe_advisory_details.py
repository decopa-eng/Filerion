#!/usr/bin/env python3
"""Retrieve public OSV advisory metadata, without executing vulnerable code."""
import json
import os
import re
import urllib.request
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path
ROOT = Path(__file__).resolve().parents[1]
INPUT = ROOT / "docs/research/experiments/DEPENDENCY-ADVISORY-RUN-020.json"
BASE = "https://api.osv.dev/v1/vulns/"


def retrieve(advisory_id):
    if not re.fullmatch(r"GHSA-[a-z0-9]{4}-[a-z0-9]{4}-[a-z0-9]{4}", advisory_id):
        raise ValueError("Invalid advisory identity")
    url = BASE + advisory_id
    with urllib.request.urlopen(url, timeout=40) as response:
        if response.geturl() != url:
            raise ValueError("Unexpected advisory endpoint")
        raw = response.read(2_000_001)
    if len(raw) > 2_000_000:
        raise ValueError("Oversized advisory")
    data = json.loads(raw)
    if data.get("id") != advisory_id or not isinstance(data.get("affected"), list):
        raise ValueError("Unexpected advisory identity or schema")
    return {k: data[k] for k in ("id", "aliases", "summary", "published", "modified",
            "withdrawn", "severity", "database_specific", "affected", "references") if k in data}


def classify(data, coordinate):
    group, artifact, version = coordinate.split(":")
    affected = [x for x in data["affected"] if x.get("package", {}).get("ecosystem") == "Maven"
                and x.get("package", {}).get("name") == group + ":" + artifact]
    if not affected:
        raise ValueError("Matched query without corresponding advisory package")
    return {"coordinate": coordinate, "id": data["id"],
            "fixed_events": sorted({e["fixed"] for a in affected for r in a.get("ranges", [])
                                     for e in r.get("events", []) if "fixed" in e}),
            "explicit_version_list_match": any(version in a.get("versions", []) for a in affected),
            "ranges": [r for a in affected for r in a.get("ranges", [])],
            "severity_label": data.get("database_specific", {}).get("severity", "UNKNOWN"),
            "withdrawn": bool(data.get("withdrawn")),
            "disposition": "requires_compatible_candidate_and_scope_review"}


def main():
    if (os.environ.get("GITHUB_REPOSITORY"), os.environ.get("GITHUB_REF"),
        os.environ.get("RUNNER_ENVIRONMENT")) != ("decopa-eng/Filerion", "refs/heads/main", "github-hosted"):
        raise SystemExit("Designated disposable public runner only")
    matches = json.loads(INPUT.read_text())["matches"]
    ids = sorted({i for row in matches for i in row["advisories"]})
    if len(ids) != 52:
        raise ValueError("Unexpected baseline inventory")
    with ThreadPoolExecutor(max_workers=6) as pool:
        records = dict(zip(ids, pool.map(retrieve, ids)))
    for record in records.values():
        print("ADVISORY_RECORD " + json.dumps(record, sort_keys=True, separators=(",", ":")), flush=True)
    pairs = [classify(records[i], row["coordinate"]) for row in matches for i in row["advisories"]]
    for pair in pairs:
        print("ADVISORY_PAIR " + json.dumps(pair, sort_keys=True, separators=(",", ":")), flush=True)
    labels = {}
    for record in records.values():
        label = record.get("database_specific", {}).get("severity", "UNKNOWN")
        labels[label] = labels.get(label, 0) + 1
    print(json.dumps({"advisory_records": len(records), "coordinate_advisory_pairs": len(pairs),
                      "severity_labels": labels, "pairs_with_fixed_events": sum(bool(x["fixed_events"]) for x in pairs),
                      "withdrawn_records": sum(bool(x.get("withdrawn")) for x in records.values()),
                      "scope_assessed": False, "dependency_adoption": False}), flush=True)


if __name__ == "__main__":
    main()
