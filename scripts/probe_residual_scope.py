#!/usr/bin/env python3
"""Validate passive residual resolution rows; observations are not reachability."""
import json
import re

COORD = re.compile(r"[A-Za-z0-9_.+~-]+:[A-Za-z0-9_.+~-]+:[A-Za-z0-9_.+~-]+")
STAGES = {"1", "2", "3", "4", "5"}


def summarize(watched, rows, fresh, positive_control="com.google.guava:guava:33.4.0-jre"):
    if len(watched) != 19 or any(not COORD.fullmatch(c) for c in watched):
        raise ValueError("Review changed residual coordinates")
    if not rows or len(rows) > 2000:
        raise ValueError("Missing/excessive residual observations")
    selected = set()
    identities = set()
    for row in rows:
        key = (row["stage_started"], row["event"])
        if (key[0] not in STAGES or not isinstance(key[1], int) or not 1 <= key[1] <= 2000 or
                key in identities or not isinstance(row["configuration"], str) or
                not row["configuration"] or not 1 <= row["component_count"] <= 10000):
            raise ValueError("Invalid resolution identity")
        identities.add(key)
        values = row["selected"]
        if not values or len(values) != len(set(values)) or not set(values) <= watched:
            raise ValueError("Invalid selected coordinate")
        if len(row["incoming"]) > 200 or any(
                edge["selected"] not in values or not (
                    edge["parent"] == "<project-or-other>" or COORD.fullmatch(edge["parent"]))
                for edge in row["incoming"]):
            raise ValueError("Invalid incoming edge")
        selected.update(values)
    old = "com.google.guava:guava:33.4.0-jre"
    if positive_control not in watched or not any(positive_control in r["selected"] and r["configuration"].startswith(":unified-test-platform-") for r in rows):
        raise ValueError("Missing known UTP positive control")
    if any(old in r["selected"] and r["configuration"] == ":androidLintTool" for r in rows):
        raise ValueError("Old Lint selection regressed")
    return {"watched_coordinates": len(watched), "resolution_rows": len(rows),
            "observed_selected_coordinates": sorted(selected),
            "not_observed_selected_coordinates": sorted(watched - selected),
            "fresh_osv_selected_matches": sorted(selected & fresh),
            "fresh_osv_unwatched_matches": sorted(fresh - watched),
            "negative_reachability_proven": False, "device_runtime": "not_run",
            "dependency_adoption": False}


def self_test():
    old = "com.google.guava:guava:33.4.0-jre"
    watched = {old} | {f"example:lib-{i}:1" for i in range(18)}
    row = {"stage_started": "1", "event": 1, "configuration": ":unified-test-platform-test",
           "selected": [old], "incoming": [{"parent": "example:parent:1", "selected": old}],
           "component_count": 2}
    result = summarize(watched, [row], {old, "example:new:1"})
    assert result["observed_selected_coordinates"] == [old]
    assert len(result["not_observed_selected_coordinates"]) == 18
    assert result["fresh_osv_unwatched_matches"] == ["example:new:1"]
    for invalid in ([], [row, row], [{**row, "selected": ["example:unknown:1"]}],
                    [{**row, "configuration": ":androidLintTool"}],
                    [{**row, "incoming": [{"parent": "example:parent:1", "selected": "example:unknown:1"}]}]):
        try:
            summarize(watched, invalid, {old})
        except ValueError:
            pass
        else:
            raise AssertionError("Invalid residual observation accepted")
    print("RESIDUAL_SCOPE_FIXTURES 8 passed", flush=True)


if __name__ == "__main__":
    self_test()
