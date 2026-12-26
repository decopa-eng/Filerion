#!/usr/bin/env python3
"""Validate bounded selected Maven module snapshots; not device execution."""
import re
from collections import Counter, defaultdict

COORD = re.compile(r"[A-Za-z0-9_.+~-]+:[A-Za-z0-9_.+~-]+:[A-Za-z0-9_.+~-]+")
CONFIG = re.compile(r":unified-test-platform-[A-Za-z0-9_-]{1,150}")
STAGES = {"1", "2", "3", "4", "5"}


def summarize(rows, prior_rows, watched):
    if not rows or len(rows) > 2000:
        raise ValueError("Missing/excessive UTP observations")
    seen = set()
    selection = set()
    families = defaultdict(set)
    projection = []
    for r in rows:
        stage, event, name = r["stage_started"], r["event"], r["configuration"]
        values = r["selected"]
        if (stage not in STAGES or type(event) is not int or not 1 <= event <= 2000 or
                (stage, event) in seen or not CONFIG.fullmatch(name) or
                not values or len(values) > 2000 or len(values) != len(set(values)) or
                any(not COORD.fullmatch(v) for v in values) or
                type(r["non_module_count"]) is not int or not 0 <= r["non_module_count"] <= 10000):
            raise ValueError("Invalid UTP graph row")
        seen.add((stage, event))
        selection.update(values)
        residual = sorted(set(values) & watched)
        if residual:
            projection.append((stage, name, tuple(residual)))
        families[name].update(v for v in values if v.startswith("io.netty:"))
    expected = [(r["stage_started"], r["configuration"], tuple(sorted(r["selected"])))
                for r in prior_rows if CONFIG.fullmatch(r["configuration"])]
    if not expected or Counter(projection) != Counter(expected):
        raise ValueError("UTP watched projection drift")
    if not any(families.values()):
        raise ValueError("Missing Netty positive control")
    if len(selection) > 2000:
        raise ValueError("UTP coordinate budget exceeded")
    return {"configuration_count": len(families), "row_count": len(rows),
            "selected_coordinates": sorted(selection),
            "netty_by_configuration": {k: sorted(v) for k, v in sorted(families.items())},
            "watched_projection_unchanged": True,
            "device_runtime": "not_run", "dependency_adoption": False}


def self_test():
    old = "io.netty:netty-codec:4.1.93.Final"
    row = {"stage_started": "1", "event": 1, "configuration": ":unified-test-platform-core",
           "selected": [old, "example:other:1"], "non_module_count": 1}
    prior = [{**row, "selected": [old]}]
    out = summarize([row], prior, {old})
    assert out["selected_coordinates"] == sorted(row["selected"])
    assert out["netty_by_configuration"][row["configuration"]] == [old]
    for bad in ([], [row, row], [{**row, "configuration": ":androidLintTool"}],
                [{**row, "selected": ["example:other:1"]}],
                [{**row, "selected": [old, old]}], [{**row, "selected": [old, "invalid"]}]):
        try:
            summarize(bad, prior, {old})
        except ValueError:
            continue
        raise AssertionError("Invalid UTP graph accepted")
    print("UTP_GRAPH_FIXTURES 8 passed", flush=True)


if __name__ == "__main__":
    self_test()
