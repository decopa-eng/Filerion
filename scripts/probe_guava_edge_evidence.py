#!/usr/bin/env python3
"""Attribution evidence only. Never admits a candidate or waives the graph guard."""
from collections import Counter
import re

KEYS = {"com.google.guava:guava", "com.google.guava:failureaccess",
        "com.google.code.findbugs:jsr305", "org.checkerframework:checker-qual",
        "com.google.errorprone:error_prone_annotations", "com.google.j2objc:j2objc-annotations",
        "org.jspecify:jspecify"}
GUAVA = "com.google.guava:guava:33.7.2-jre"
COORD = re.compile(r"[A-Za-z0-9_.+~-]+:[A-Za-z0-9_.+~-]+:[A-Za-z0-9_.+~-]+")


def summarize(graphs, edges, rejected, metadata):
    def snapshot(r):
        return (r["stage_started"], r["configuration"], tuple(sorted(r["selected"])),
                r["non_module_count"])
    if (len(graphs) != 52 or len(edges) != 52 or
            Counter(map(snapshot, graphs)) != Counter(map(snapshot, rejected["graph_rows"]))):
        raise ValueError("Candidate graph differs from rejected observation")
    if metadata["run"] != "RUN-073" or metadata["conclusion"] != "success":
        raise ValueError("Missing verified metadata screen")
    candidate = next(r for r in metadata["metadata_rows"] if r["coordinate"] == GUAVA)
    variants = [v for v in candidate["module"]["variants"] if v["name"] in ("jreApiElements", "jreRuntimeElements")]
    expected = [{d["key"] + ":" + d["version"]["requires"] for d in v["dependencies"]
                 if d["kind"] == "dependencies" and d["key"] in KEYS} for v in variants]
    if len(expected) != 2 or expected[0] != expected[1] or len(expected[0]) != 4:
        raise ValueError("Unexpected published Guava declarations")
    desired = expected[0]
    ident = lambda r: (r["stage_started"], r["event"], r["configuration"])
    by_id = {ident(r): r for r in graphs}
    if len(by_id) != 52 or len({ident(r) for r in edges}) != 52 or {ident(r) for r in edges} != set(by_id):
        raise ValueError("Edge coverage mismatch")
    retained_other_parents = set()
    for r in edges:
        selected = set(by_id[ident(r)]["selected"])
        incoming = r["incoming"]
        if not incoming or len(incoming) > 2000:
            raise ValueError("Invalid edge count")
        actual = set()
        covered = set()
        for e in incoming:
            p, s, q = e["parent"], e["selected"], e["requested"]
            if (s not in selected or s.rsplit(":", 1)[0] not in KEYS or
                    (p != "<project-or-other>" and p not in selected) or
                    not (q == "<other>" or isinstance(q, str) and len(q) <= 300) or
                    type(e["constraint"]) is not bool):
                raise ValueError("Invalid incoming edge")
            covered.add(s)
            if p == GUAVA and not e["constraint"]:
                if q != s:
                    raise ValueError("Guava requested/selected declaration drift")
                actual.add(s)
            if s.startswith("com.google.code.findbugs:jsr305:") and p != GUAVA:
                retained_other_parents.add(p)
        if actual != desired or covered != {s for s in selected if s.rsplit(":", 1)[0] in KEYS}:
            raise ValueError("Incomplete or unexpected Guava incoming edges")
    return {"graph_rows": len(graphs), "edge_rows": len(edges),
            "direct_guava_requests": sorted(desired),
            "retained_jsr305_other_parents": sorted(retained_other_parents),
            "candidate_graph_reproduced": True, "strict_comparator_relaxed": False,
            "baseline_edge_attribution_complete": False, "dependency_adoption": False}


def self_test():
    desired = {"com.google.guava:failureaccess:1.0.3", "org.jspecify:jspecify:1.0.1",
               "com.google.errorprone:error_prone_annotations:2.50.0", "com.google.j2objc:j2objc-annotations:3.1"}
    graphs = [{"stage_started": str(stage), "event": i + 1,
               "configuration": f":unified-test-platform-fixture-{i}",
               "selected": sorted(desired | {GUAVA}), "non_module_count": 1}
              for stage in range(1, 5) for i in range(13)]
    edges = [{**r, "incoming": [{"parent": GUAVA, "selected": s, "requested": s, "constraint": False}
                                 for s in sorted(desired)] +
              [{"parent": "<project-or-other>", "selected": GUAVA, "requested": GUAVA, "constraint": False}]}
             for r in graphs]
    deps = [{"key": v.rsplit(":", 1)[0], "version": {"requires": v.rsplit(":", 1)[1]},
             "kind": "dependencies"} for v in sorted(desired)]
    metadata = {"run": "RUN-073", "conclusion": "success", "metadata_rows": [{"coordinate": GUAVA,
        "module": {"variants": [{"name": n, "dependencies": deps} for n in ("jreApiElements", "jreRuntimeElements")]}}]}
    rejected = {"graph_rows": graphs}
    assert summarize(graphs, edges, rejected, metadata)["candidate_graph_reproduced"]
    for invalid in (edges[:-1], edges + [edges[0]],
                    [{**edges[0], "incoming": edges[0]["incoming"][:-1]}] + edges[1:],
                    [{**edges[0], "incoming": [{**edges[0]["incoming"][0], "requested": "wrong"}] + edges[0]["incoming"][1:]}] + edges[1:]):
        try:
            summarize(graphs, invalid, rejected, metadata)
        except ValueError:
            continue
        raise AssertionError("Invalid edge observation accepted")
    print("GUAVA_EDGE_FIXTURES 5 passed", flush=True)

def baseline_summary(graphs, edges, prior, candidate, metadata):
    """Compare actual requests, not selected versions or inferred causality."""
    def snapshot(r):
        return (r["stage_started"], r["configuration"], tuple(sorted(r["selected"])),
                r["non_module_count"])
    def ident(r):
        return (r["stage_started"], r["event"], r["configuration"])
    def key(r):
        return (r["stage_started"], r["configuration"])
    if (prior["run"] != "RUN-065" or candidate["run"] != "RUN-075" or
            metadata["run"] != "RUN-073" or len(graphs) != 52 or len(edges) != 52 or
            Counter(map(snapshot, graphs)) != Counter(map(snapshot, prior["graph_rows"]))):
        raise ValueError("Old graph not reproduced")
    by_id = {ident(r): r for r in graphs}
    if len(by_id) != 52 or len({ident(r) for r in edges}) != 52 or {ident(r) for r in edges} != set(by_id):
        raise ValueError("Old edge coverage mismatch")
    def declaration(row):
        if row["module"]["observed"]:
            variants = [v for v in row["module"]["variants"] if v["name"] in ("jreApiElements", "jreRuntimeElements")]
            sets = [{d["key"] + ":" + d["version"]["requires"] for d in v["dependencies"]
                     if d["kind"] == "dependencies" and d["key"] in KEYS} for v in variants]
            if len(sets) != 2 or sets[0] != sets[1]:
                raise ValueError("Old module declaration mismatch")
            return sets[0]
        # Only one exact parent and literal versions; no arbitrary property evaluation.
        managed = {d["key"]: d["version_literal"] for d in row["parent_observed"]["dependencies"]
                   if d["kind"] == "managed"}
        result = set()
        for d in row["dependencies"]:
            if d["kind"] != "direct" or d["key"] not in KEYS:
                continue
            v = d["version_literal"] or managed.get(d["key"])
            if not isinstance(v, str) or not COORD.fullmatch(d["key"] + ":" + v):
                raise ValueError("Unresolved old POM declaration")
            result.add(d["key"] + ":" + v)
        return result
    expected = {r["coordinate"]: declaration(r) for r in metadata["metadata_rows"]
                if r["coordinate"] in {"com.google.guava:guava:32.0.1-jre", "com.google.guava:guava:33.4.0-jre"}}
    if len(expected) != 2 or any(len(v) != 5 for v in expected.values()):
        raise ValueError("Unexpected old Guava declarations")
    def non_guava_requests(r):
        return {(e["parent"], e["requested"], e["constraint"]) for e in r["incoming"]
                if not e["parent"].startswith("com.google.guava:guava:")}
    candidate_by_key = {key(r): r for r in candidate["edge_rows"]}
    if len(candidate_by_key) != 52 or len({key(r) for r in edges}) != 52 or set(candidate_by_key) != {key(r) for r in edges}:
        raise ValueError("Candidate edge comparison coverage mismatch")
    changes = []
    old_requests = {}
    for r in edges:
        selected = set(by_id[ident(r)]["selected"])
        guavas = {v for v in selected if v.startswith("com.google.guava:guava:")}
        if len(guavas) != 1 or not guavas <= set(expected) or not 1 <= len(r["incoming"]) <= 2000:
            raise ValueError("Invalid old Guava scope")
        guava = next(iter(guavas))
        direct = set()
        covered = set()
        for e in r["incoming"]:
            p, v, q = e["parent"], e["selected"], e["requested"]
            if (v not in selected or v.rsplit(":", 1)[0] not in KEYS or
                    (p != "<project-or-other>" and p not in selected) or
                    not isinstance(q, str) or len(q) > 300 or type(e["constraint"]) is not bool):
                raise ValueError("Invalid old incoming edge")
            covered.add(v)
            if p == guava and not e["constraint"]:
                if q.rsplit(":", 1)[0] != v.rsplit(":", 1)[0]:
                    raise ValueError("Old Guava request identity mismatch")
                direct.add(q)
        if direct != expected[guava] or covered != {v for v in selected if v.rsplit(":", 1)[0] in KEYS}:
            raise ValueError("Old declared request or edge coverage mismatch")
        old_requests[guava] = sorted(direct)
        before = non_guava_requests(r)
        after = non_guava_requests(candidate_by_key[key(r)])
        changes.append({"stage_started": r["stage_started"], "configuration": r["configuration"],
                        "removed_other_requests": sorted(before - after),
                        "added_other_requests": sorted(after - before)})
    return {"graph_rows": len(graphs), "edge_rows": len(edges),
            "old_direct_requests": old_requests, "other_request_deltas": changes,
            "other_requests_unchanged": all(not r["removed_other_requests"] and not r["added_other_requests"] for r in changes),
            "baseline_graph_reproduced": True, "strict_comparator_relaxed": False,
            "dependency_adoption": False}


def baseline_self_test():
    # Exercise the actual evidence structures without treating fixtures as executed device tests.
    from copy import deepcopy
    from pathlib import Path
    import json
    root = Path(__file__).resolve().parents[1] / "docs/research/experiments"
    prior = json.loads((root / "UTP-NETTY-RUN-065.json").read_text())
    candidate = json.loads((root / "UTP-GUAVA-EDGES-RUN-075.json").read_text())
    meta = json.loads((root / "GUAVA-METADATA-RUN-073.json").read_text())
    # Negative cases run with empty edges; positive verification requires actual Gradle evidence.
    for graphs, edges in (([], []), (prior["graph_rows"], []),
                          (prior["graph_rows"][:-1], candidate["edge_rows"])):
        try:
            baseline_summary(graphs, edges, prior, candidate, meta)
        except ValueError:
            continue
        raise AssertionError("Incomplete baseline accepted")
    print("GUAVA_BASELINE_FIXTURES 3 passed", flush=True)
