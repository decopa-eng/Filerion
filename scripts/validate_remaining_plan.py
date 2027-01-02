#!/usr/bin/env python3
"""Validate active remaining plan against canonical registers."""
import json
from collections import Counter
from pathlib import Path
ROOT = Path(__file__).resolve().parents[1]
def load(path):
    return json.loads((ROOT / path).read_text(encoding="utf-8"))
def require(ok, message):
    if not ok:
        raise ValueError(message)
def main():
    p = load("docs/project/remaining-work-plan.json")
    req = {r["id"]: r for r in load("docs/product/requirements.json")["requirements"]}
    tests = {t["id"]: t for t in load("docs/quality/tests.json")["tests"]}
    findings = {f["id"]: f for f in load("docs/project/findings.json")["findings"]}
    tasks = {t["id"]: t for t in p["tasks"]}
    require(len(tasks) == len(p["tasks"]) == p["task_count"], "Task count/identity")
    require(Counter(r for t in tasks.values() for r in t["requirement_ids"]) == Counter(req.keys()), "Requirement coverage")
    require(Counter(x["test"] for x in p["criteria"]) == Counter(tests.keys()), "Test coverage")
    require(Counter(x["requirement"] for x in p["criteria"]) == Counter(req.keys()), "Criterion requirement coverage")
    for x in p["criteria"]:
        t, r, a = tests[x["test"]], req[x["requirement"]], tasks[x["task"]]
        require(x["requirement"] in t["req_ids"] and x["test"] in r["test_ids"], "Reciprocal criterion link")
        require(x["requirement"] in a["requirement_ids"] and x["test"] in a["test_ids"], "Task criterion link")
        require(x["criterion"] == t["expected"] and x["fixture"] == t["fixture"] and x["steps"] == t["steps"], "Canonical criterion changed")
        require(x["priority"] == r["priority"] and x["canonical_status"] == t["status"], "Criterion status drift")
    require(Counter(x["finding"] for x in p["findings"]) == Counter(findings.keys()), "Finding coverage")
    for x in p["findings"]:
        f = findings[x["finding"]]
        require(x["status"] == f["status"] and x["severity"] == f["severity"], "Finding drift")
        require(x["requirement"] in tasks[x["task"]]["requirement_ids"] and x["requirement"] in tests[x["test"]]["req_ids"], "Finding owner/test")
        require(all(x["finding"] in tasks[t]["finding_ids"] for t in [x["task"]] + x.get("additional_gates", [])), "Finding gate link")
        if f["severity"] == "critical":
            require(x.get("additional_gates") and x.get("release_rule"), "Critical risk gate absent")
    visited, active = set(), set()
    stages = list(p["stages"])
    def walk(k):
        require(k in tasks and k not in active, "Unknown dependency or cycle")
        if k in visited: return
        active.add(k)
        t = tasks[k]
        require(t["status"] in p["policy"]["statuses"], "Task status")
        require(len(t["steps"]) >= 2 and all(t.get(x) for x in ("acceptance","negative_acceptance","admission","evidence_required","completion_rule")), "Missing task criteria")
        for d in t["depends_on"] + t.get("disposition_dependencies", []):
            require(d in tasks and stages.index(tasks[d]["stage"]) <= stages.index(t["stage"]), "Reverse/unknown stage")
            walk(d)
        active.remove(k)
        visited.add(k)
    for k in tasks: walk(k)
    require(p["next_task"] in tasks and p["next_implementation"] in tasks, "Resume pointer")
    order = p["execution_order"]
    tracks = order["tracks"]
    require([x["order"] for x in tracks] == list(range(1,9)), "Execution track order")
    planned = [t for x in tracks for t in x["tasks"]]
    require(planned == ["RP-%03d" % i for i in range(11,51)], "Execution task order")
    require(order["foundation_residuals"] == ["RP-%03d" % i for i in range(1,11)], "Foundation residual scope")
    require(Counter(planned + order["foundation_residuals"]) == Counter(tasks.keys()), "Execution coverage")
    require(order["current_priority"] in tasks and order["current_ready_implementation"] == p["next_implementation"], "Execution resume pointer")
    require([x["pass"] for x in p["review_history"]][:5] == list(range(1,6)), "Missing review passes")
    doc = (ROOT / "docs/project/REMAINING-WORK-PLAN-v4.md").read_text(encoding="utf-8")
    for t in tasks.values():
        require("### " + t["id"] + " —" in doc and t["acceptance"] in doc and t["negative_acceptance"] in doc, "Human plan mismatch")
    print("Remaining plan valid:", len(tasks), "tasks,", len(tests), "criteria,", len(findings), "findings; no product verdict inferred.")
if __name__ == "__main__":
    main()
