#!/usr/bin/env python3
"""Exercise the actual validator against disposable copies of planning inputs."""
import contextlib
import io
import json
import shutil
import tempfile
from pathlib import Path
import validate_project as validator

ROOT = Path(__file__).resolve().parents[1]


def run(root, expected=None):
    old = validator.ROOT
    validator.ROOT = root
    try:
        with contextlib.redirect_stdout(io.StringIO()):
            validator.main()
    except ValueError as exc:
        if expected is None or expected not in str(exc):
            raise
    else:
        if expected is not None:
            raise AssertionError(f"Mutation was not rejected: {expected}")
    finally:
        validator.ROOT = old


def mutate(root, registry, row_id, change):
    path, key = validator.FILES[registry]
    p = root / path
    data = json.loads(p.read_text(encoding="utf-8"))
    row = next(x for x in data[key] if x["id"] == row_id)
    change(row)
    p.write_text(json.dumps(data), encoding="utf-8")


def main():
    run(ROOT)
    cases = [
        ("wp", "WP-01", lambda r: r.update(status="typo"), "Invalid status"),
        ("wp", "WP-04", lambda r: r.update(depends_on=["WP-03"]), "SafeCore must follow"),
        
        
        ("r", "R-10", lambda r: r.pop("closure_record"), "Missing closure record"),
        ("r", "R-10", lambda r: r.update(review_record="../outside.md"), "Invalid review record"),
        ("r", "R-10", lambda r: r.update(closure_record="missing.md"), "Invalid closure record"),
        ("src", "SRC-001", lambda r: r["topics"].append("R-99"), "SRC-001"),
        ("r", "R-16", lambda r: r["evidence"].remove("SRC-380"), "Missing reciprocal evidence: SRC-380 / R-16"),
        ("r", "R-21", lambda r: r["evidence"].append("SRC-381"), "Missing reciprocal topic: R-21 / SRC-381"),
        ("dep", "DEP-001", lambda r: r.update(adopted="false"), "Invalid adoption flag"),
        ("dep", "DEP-001", lambda r: r.update(license_review_sources=["SRC-999999"]), "Unknown license evidence"),
        ("dep", "DEP-001", lambda r: r["root_license_evidence"].update(blob_sha="0" * 40), "License blob mismatch"),
        ("dep", "DEP-006", lambda r: r.update(adopted=True), "Blocked release adoption"),
        ("dep", "DEP-006", lambda r: r["release_candidate"].update(sources=["SRC-999999"]), "Unknown release evidence"),
    ]
    # Create the invalid prerequisite explicitly; do not skip after discovery.
    research = validator.load(*validator.FILES["r"])
    cases.extend([
        ("multi", "wp-discovery", None, "WP-01 accepted before discovery closure"),
        ("multi", "r-prerequisite", None, "Unaccepted research prerequisite"),
    ])
    for registry, row_id, change, expected in cases:
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory) / "repo"
            root.mkdir()
            paths = {p for p, _ in validator.FILES.values()} | {"PROJECT-STATE.md", "docs/product/features.json"}
            for row in research.values():
                paths.update(row[k] for k in ("review_record", "closure_record") if row.get(k))
            for path in paths:
                dest = root / path
                dest.parent.mkdir(parents=True, exist_ok=True)
                shutil.copyfile(ROOT / path, dest)
            (root.parent / "outside.md").write_text("outside", encoding="utf-8")
            if registry == "multi":
                mutate(root, "r", "R-21", lambda r: r.update(status="pending"))
                if row_id == "wp-discovery":
                    mutate(root, "r", "R-20", lambda r: r.update(status="pending"))
                    mutate(root, "wp", "WP-01", lambda r: r.update(status="accepted"))
                else:
                    mutate(root, "r", "R-20", lambda r: r.update(status="in_progress"))
            else:
                mutate(root, registry, row_id, change)
            run(root, expected)
    print(f"Validator regression: baseline + {len(cases)} rejected mutations")


if __name__ == "__main__":
    main()
