#!/usr/bin/env python3
"""WP-08-D: observe exact Tink Android/JVM artifacts; no candidate execution."""
import json
import os
import tempfile
import time
from pathlib import Path

from probe_remote_protocol_candidates import inspect
from probe_connect_candidate import osv

CANDIDATES = [
    ("com.google.crypto.tink", "tink-android", "1.24.0"),
    ("com.google.crypto.tink", "tink", "1.24.0"),
]


def main():
    if (os.environ.get("GITHUB_REPOSITORY"), os.environ.get("GITHUB_REF"),
        os.environ.get("RUNNER_ENVIRONMENT")) != (
            "decopa-eng/Filerion", "refs/heads/main", "github-hosted"):
        raise SystemExit("Designated disposable public runner only")
    rows = []
    deadline = time.monotonic() + 240
    with tempfile.TemporaryDirectory(prefix="filerion-vault-tink-") as tmp:
        for i, coordinate in enumerate(CANDIDATES):
            folder = Path(tmp) / str(i)
            folder.mkdir()
            try:
                row = inspect(coordinate, folder, deadline)
                row["status"] = "observed"
            except Exception as failure:
                row = {"coordinate": ":".join(coordinate),
                       "status": "unavailable", "error": str(failure)[:240]}
            rows.append(row)
            print("VAULT_TINK_ARTIFACT " + json.dumps(row, ensure_ascii=True), flush=True)
    advisory = osv(CANDIDATES, time.monotonic() + 60)
    print("VAULT_TINK_ADVISORY " + json.dumps(advisory), flush=True)
    observed = sum(r["status"] == "observed" for r in rows)
    matches = sum(len(r["advisories"]) for r in advisory)
    print("VAULT_TINK_RESULT " + json.dumps({
        "commit": os.environ["GITHUB_SHA"], "observed": observed,
        "requested": len(CANDIDATES), "direct_advisory_queries": len(advisory),
        "advisory_matches": matches, "effective_graph_resolved": False,
        "publisher_trust_verified": False, "candidate_executed": False,
        "dependency_adoption": False
    }), flush=True)
    if observed != len(CANDIDATES) or matches:
        raise SystemExit("Incomplete observations or advisory review required")


if __name__ == "__main__":
    main()
