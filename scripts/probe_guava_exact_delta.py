#!/usr/bin/env python3
"""Evidence-bound exact delta, no family-wide exclusions or production admission."""
from collections import Counter
from copy import deepcopy
import json
from pathlib import Path
from probe_guava_edge_evidence import KEYS, summarize, baseline_summary

ROOT = Path(__file__).resolve().parents[1] / "docs/research/experiments"
PAIR = {"com.google.guava:guava", "com.google.guava:failureaccess"}


def key(r):
    return r["stage_started"], r["configuration"]


def index(rows):
    if len(rows) != 52 or len({key(r) for r in rows}) != 52:
        raise ValueError("Exact delta row coverage mismatch")
    if any(len(r["selected"]) != len(set(r["selected"])) for r in rows):
        raise ValueError("Duplicate selected coordinate")
    return {key(r): r for r in rows}


def edge_signature(rows):
    if len(rows) != 52 or len({key(r) for r in rows}) != 52:
        raise ValueError("Exact edge coverage mismatch")
    result = {}
    for r in rows:
        sig = [(e["parent"], e["selected"], e["requested"], e["constraint"]) for e in r["incoming"]]
        if len(sig) != len(set(sig)):
            raise ValueError("Duplicate watched edge")
        result[key(r)] = Counter(sig)
    return result


def load():
    names = ("UTP-NETTY-RUN-065.json", "UTP-GUAVA-RUN-068-FAILURE.json",
             "UTP-GUAVA-EDGES-RUN-075.json", "UTP-GUAVA-BASELINE-RUN-078.json",
             "GUAVA-METADATA-RUN-073.json")
    return [json.loads((ROOT / n).read_text()) for n in names]


def normalize(graphs, edges, prior, rejected, candidate, baseline, metadata, fresh_advisories):
    if (prior["run"], rejected["run"], candidate["run"], baseline["run"], metadata["run"]) != (
            "RUN-065", "RUN-068", "RUN-075", "RUN-078", "RUN-073"):
        raise ValueError("Invalid evidence identities")
    if baseline["conclusion"] != "success" or candidate["conclusion"] != "failure":
        raise ValueError("Invalid evidence status")
    old_evidence = baseline_summary(baseline["graph_rows"], baseline["edge_rows"],
                                    prior, candidate, metadata)
    if not old_evidence["other_requests_unchanged"]:
        raise ValueError("Other watched requests changed")
    summarize(graphs, edges, rejected, metadata)
    if edge_signature(edges) != edge_signature(candidate["edge_rows"]):
        raise ValueError("Candidate watched edges changed")
    before, after = index(prior["graph_rows"]), index(graphs)
    expected = {(r["stage"], r["configuration"]): r for r in rejected["exact_deltas"]}
    if len(rejected["exact_deltas"]) != 52 or set(before) != set(after) or set(before) != set(expected):
        raise ValueError("Exact delta scope mismatch")
    projected = []
    added_union = set()
    for k, r in after.items():
        original, d = before[k], expected[k]
        a, b = set(original["selected"]), set(r["selected"])
        removed, added = a - b, b - a
        if (removed != set(d["removed"]) or added != set(d["added"]) or
                not d["non_module_equal"] or original["non_module_count"] != r["non_module_count"] or
                any(v.rsplit(":", 1)[0] not in KEYS for v in removed | added)):
            raise ValueError("Unexpected exact coordinate delta")
        added_union.update(added)
        # Reverse only evidence-bound annotation deltas. Pair stays patched for existing comparator.
        projected.append({**r, "selected": sorted(
            (b - {v for v in added if v.rsplit(":", 1)[0] not in PAIR}) |
            {v for v in removed if v.rsplit(":", 1)[0] not in PAIR})})
    if added_union != set(metadata["summary"]["added_advisories"]) or added_union & set(fresh_advisories):
        raise ValueError("Added-coordinate evidence or fresh advisory mismatch")
    return projected, {"exact_delta_rows": 52, "exact_watched_edge_rows": 52,
                       "added_coordinates": sorted(added_union),
                       "unexpected_delta_count": 0, "other_watched_requests_unchanged": True,
                       "device_runtime": "not_run", "dependency_adoption": False}


def self_test():
    prior, rejected, candidate, baseline, metadata = load()
    graphs, edges = candidate["graph_rows"], candidate["edge_rows"]
    args = (prior, rejected, candidate, baseline, metadata)
    out, evidence = normalize(graphs, edges, *args, {})
    assert len(out) == 52 and evidence["unexpected_delta_count"] == 0
    for mutation in ("extra", "missing", "wrong_edge", "wrong_manifest", "fresh_advisory", "duplicate"):
        g, e, r = deepcopy(graphs), deepcopy(edges), deepcopy(rejected)
        advisories = {}
        if mutation == "extra":
            g[0]["selected"].append("example:unexpected:1")
        elif mutation == "missing":
            g.pop()
        elif mutation == "wrong_edge":
            e[0]["incoming"][0]["requested"] = "example:wrong:1"
        elif mutation == "wrong_manifest":
            r["exact_deltas"][0]["removed"].pop()
        elif mutation == "fresh_advisory":
            advisories["org.jspecify:jspecify:1.0.1"] = {"TEST": {}}
        else:
            g[0]["selected"].append(g[0]["selected"][0])
        try:
            normalize(g, e, prior, r, candidate, baseline, metadata, advisories)
        except ValueError:
            continue
        raise AssertionError("Unexpected exact delta accepted: " + mutation)
    print("GUAVA_EXACT_DELTA_FIXTURES 7 passed", flush=True)


if __name__ == "__main__":
    self_test()
