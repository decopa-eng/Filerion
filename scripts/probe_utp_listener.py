#!/usr/bin/env python3
"""Exact six-coordinate UTP listener trial; isolated fixture only."""
from collections import Counter
from copy import deepcopy
import json
from pathlib import Path

TARGET = ":unified-test-platform-android-test-plugin-result-listener-gradle"
PATCHES = {
    "org.apache.commons:commons-lang3": "3.18.0",
    "org.apache.httpcomponents:httpclient": "4.5.14",
    "org.apache.httpcomponents:httpmime": "4.5.14",
    "org.bouncycastle:bcpkix-jdk18on": "1.85",
    "org.bouncycastle:bcprov-jdk18on": "1.85",
    "org.bouncycastle:bcutil-jdk18on": "1.85"
}
OLD = {
    "org.apache.commons:commons-lang3": "3.16.0",
    "org.apache.httpcomponents:httpclient": "4.5.6",
    "org.apache.httpcomponents:httpmime": "4.5.6",
    "org.bouncycastle:bcpkix-jdk18on": "1.79",
    "org.bouncycastle:bcprov-jdk18on": "1.79",
    "org.bouncycastle:bcutil-jdk18on": "1.79"
}
RESIDUALS = {"org.apache.commons:commons-lang3:3.16.0", "org.apache.httpcomponents:httpclient:4.5.6", "org.bouncycastle:bcpkix-jdk18on:1.79", "org.bouncycastle:bcprov-jdk18on:1.79"}
ROOT = Path(__file__).resolve().parents[1] / "docs/research/experiments"


def load():
    evidence = json.loads((ROOT / "UTP-GUAVA-EXACT-RUN-080.json").read_text())
    if (evidence["run"] != "RUN-080" or evidence["conclusion"] != "success" or
            set(evidence["remaining_advisory_configurations"]) != RESIDUALS or
            any(v != [TARGET] for v in evidence["remaining_advisory_configurations"].values())):
        raise ValueError("Invalid listener baseline")
    return evidence


def lazy_block():
    return ('\nconfigurations.configureEach {\n' +
            '    if (name == "' + TARGET.removeprefix(":") + '") {\n' +
            "".join(f'        resolutionStrategy.force("{k}:{v}")\n'
                    for k, v in sorted(PATCHES.items())) +
            '        println("UTP_LISTENER_CONFIGURED :" + name)\n    }\n}\n')


def validate(rows, prior, callbacks):
    def index(records):
        if len(records) != 52:
            raise ValueError("Missing graph snapshots")
        out = {}
        for r in records:
            key = (r["stage_started"], r["configuration"])
            if key in out or len(r["selected"]) != len(set(r["selected"])):
                raise ValueError("Duplicate graph identity or coordinate")
            out[key] = r
        return out
    before, after = index(prior["graph_rows"]), index(rows)
    if set(before) != set(after):
        raise ValueError("Changed graph scope")
    expected_keys = {(str(i), TARGET) for i in range(1, 5)}
    if {k for k in before if k[1] == TARGET} != expected_keys:
        raise ValueError("Unexpected listener scope")
    observed = set(callbacks)
    if (not expected_keys <= observed or len(callbacks) != len(observed) or
            any(s not in {"1","2","3","4","5"} or n != TARGET for s,n in observed)):
        raise ValueError("Missing or invalid listener callback")
    old = {k + ":" + v for k,v in OLD.items()}
    new = {k + ":" + v for k,v in PATCHES.items()}
    projected = []
    for k,r in after.items():
        a,b = set(before[k]["selected"]),set(r["selected"])
        if r["non_module_count"] != before[k]["non_module_count"]:
            raise ValueError("Nonmodule graph drift")
        if k[1] == TARGET:
            if a-b != old or b-a != new:
                raise ValueError("Unexpected listener delta")
            b = (b-new)|old
        elif a != b:
            raise ValueError("Unrelated listener graph drift")
        projected.append({**r,"selected":sorted(b)})
    return projected, {"exact_listener_rows":4,"total_graph_rows":52,
                       "callback_count":len(callbacks),"unexpected_delta_count":0,
                       "old_coordinates":sorted(old),"new_coordinates":sorted(new),
                       "device_runtime":"not_run","dependency_adoption":False}


def self_test():
    prior=load()
    rows=deepcopy(prior["graph_rows"])
    old={k+":"+v for k,v in OLD.items()}
    new={k+":"+v for k,v in PATCHES.items()}
    for r in rows:
        if r["configuration"]==TARGET:
            r["selected"]=sorted((set(r["selected"])-old)|new)
    callbacks=[(str(i),TARGET) for i in range(1,6)]
    assert validate(rows,prior,callbacks)[1]["unexpected_delta_count"]==0
    assert lazy_block().count("resolutionStrategy.force(")==6
    for mode in ("extra","missing","wrong_version","other_scope","callback","duplicate"):
        g,c=deepcopy(rows),list(callbacks)
        t=next(r for r in g if r["configuration"]==TARGET)
        if mode=="extra": t["selected"].append("example:new:1")
        elif mode=="missing": g.pop()
        elif mode=="wrong_version": t["selected"].remove(sorted(new)[0]); t["selected"].append(sorted(old)[0])
        elif mode=="other_scope": next(r for r in g if r["configuration"]!=TARGET)["selected"].append("example:new:1")
        elif mode=="callback": c.pop(0)
        else: c.append(c[0])
        try: validate(g,prior,c)
        except ValueError: continue
        raise AssertionError("Invalid listener trial accepted: "+mode)
    print("UTP_LISTENER_FIXTURES 8 passed",flush=True)
