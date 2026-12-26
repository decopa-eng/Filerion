#!/usr/bin/env python3
"""Read-only OSV advisory lead scan of public research coordinates, not security clearance."""
import json
import os
import re
import urllib.request
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
INVENTORY = ROOT / "docs/research/experiments/ANDROID-BUILD-RUN-018-INVENTORY.json"
ENDPOINT = "https://api.osv.dev/v1/querybatch"


def post(queries):
    request = urllib.request.Request(ENDPOINT, data=json.dumps({"queries": queries}).encode(),
                                     headers={"Content-Type": "application/json"}, method="POST")
    with urllib.request.urlopen(request, timeout=60) as response:
        if response.geturl() != ENDPOINT:
            raise ValueError("Unexpected OSV endpoint")
        data = response.read(10_000_001)
    if len(data) > 10_000_000:
        raise ValueError("Oversized response")
    result = json.loads(data)
    rows = result.get("results")
    if not isinstance(rows, list) or len(rows) != len(queries):
        raise ValueError("OSV response count mismatch")
    return rows


def collect(queries, send=post):
    pending = [(i, q, set()) for i, q in enumerate(queries)]
    matches = {i: {} for i in range(len(queries))}
    for _ in range(20):
        if not pending:
            return matches
        following = []
        for start in range(0, len(pending), 50):
            batch = pending[start:start + 50]
            rows = send([q for _, q, _ in batch])
            if len(rows) != len(batch):
                raise ValueError("Response count mismatch")
            for (i, q, seen), row in zip(batch, rows):
                if not isinstance(row, dict) or set(row) - {"vulns", "next_page_token"}:
                    raise ValueError("Unexpected OSV response")
                vulns = row.get("vulns", [])
                if not isinstance(vulns, list):
                    raise ValueError("Invalid vulnerability list")
                for v in vulns:
                    if not isinstance(v, dict) or not isinstance(v.get("id"), str) or not v["id"]:
                        raise ValueError("Invalid advisory ID")
                    matches[i][v["id"]] = v.get("modified")
                token = row.get("next_page_token")
                if token:
                    if not isinstance(token, str) or token in seen:
                        raise ValueError("Repeated or invalid pagination token")
                    following.append((i, {**q, "page_token": token}, seen | {token}))
        pending = following
    raise ValueError("OSV pagination budget exceeded")


def self_test():
    q = [{"package": {"name": "example:sample", "ecosystem": "Maven"}, "version": "1.0"}]
    def fixture(qs):
        if "page_token" not in qs[0]:
            return [{"vulns": [{"id": "TEST-1"}], "next_page_token": "p2"}]
        return [{"vulns": [{"id": "TEST-2"}]}]
    assert sorted(collect(q, fixture)[0]) == ["TEST-1", "TEST-2"]
    for bad in (lambda qs: [], lambda qs: [{"error": "bad"}],
                lambda qs: [{"next_page_token": "same"}]):
        try:
            collect(q, bad)
        except ValueError:
            continue
        raise AssertionError("Invalid response accepted")
    print("Advisory pagination and fail-closed fixture checks: 4/4", flush=True)


def main():
    if (os.environ.get("GITHUB_REPOSITORY"), os.environ.get("GITHUB_REF"),
            os.environ.get("RUNNER_ENVIRONMENT")) != ("decopa-eng/Filerion", "refs/heads/main", "github-hosted"):
        raise SystemExit("Designated disposable public runner only")
    self_test()
    inventory = json.loads(INVENTORY.read_text())
    components = inventory["components"]
    keys = sorted({(x["group"], x["name"], x["version"]) for x in components})
    if len(keys) != len(components) or len(keys) != 469 or any(
            not all(re.fullmatch(r"[A-Za-z0-9_.+~-]+", a) for a in k) for k in keys):
        raise ValueError("Unexpected inventory coordinates")
    runtime = set(inventory["runtime_resolution"])
    queries = [{"package": {"name": f"{g}:{a}", "ecosystem": "Maven"}, "version": v}
               for g, a, v in keys]
    results = collect(queries)
    hits = []
    for i, k in enumerate(keys):
        if results[i]:
            row = {"coordinate": ":".join(k), "runtime_resolution": ":".join(k) in runtime,
                   "advisories": results[i]}
            hits.append(row)
            print("OSV_MATCH " + json.dumps(row, sort_keys=True), flush=True)
    print(json.dumps({"queries_completed": len(keys), "matched_coordinates": len(hits),
                      "distinct_advisory_ids": len({a for row in hits for a in row["advisories"]}),
                      "runtime_matched_coordinates": sum(x["runtime_resolution"] for x in hits),
                      "coverage": "observed Maven metadata components, not packaged SBOM",
                      "security_clearance": False, "dependency_adoption": False}), flush=True)


if __name__ == "__main__":
    main()
