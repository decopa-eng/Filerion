#!/usr/bin/env python3
"""Metadata-only candidate screening; no plugin installation or version override."""
import json
import os
import tempfile
from pathlib import Path
from probe_toolchain import pom
from probe_dependency_advisories import collect

ROOT = Path(__file__).resolve().parents[1]

def main():
    if (os.environ.get("GITHUB_REPOSITORY"), os.environ.get("GITHUB_REF"),
        os.environ.get("RUNNER_ENVIRONMENT")) != ("decopa-eng/Filerion", "refs/heads/main", "github-hosted"):
        raise SystemExit("Designated disposable public runner only")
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
    print(json.dumps({"candidate_count": len(outcomes), "pom_confirmed": sum(x["screened"] for x in outcomes),
                      "no_osv_match_with_pom": sum(x["screened"] and not x["advisories"] for x in outcomes),
                      "osv_matched": sum(bool(x["advisories"]) for x in outcomes),
                      "compatibility_tested": False, "dependency_adoption": False}), flush=True)
    if any(not x["screened"] for x in outcomes):
        raise SystemExit("Candidate metadata unavailable; retain blocker")

if __name__ == "__main__":
    main()
