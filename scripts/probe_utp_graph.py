#!/usr/bin/env python3
"""Validate bounded selected Maven module snapshots; not device execution."""
import re
from collections import Counter, defaultdict

COORD = re.compile(r"[A-Za-z0-9_.+~-]+:[A-Za-z0-9_.+~-]+:[A-Za-z0-9_.+~-]+")
CONFIG = re.compile(r":unified-test-platform-[A-Za-z0-9_-]{1,150}")
STAGES = {"1", "2", "3", "4", "5"}


def summarize(rows, prior_rows, watched, allow_empty_projection=False):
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
    if (not expected and not allow_empty_projection) or Counter(projection) != Counter(expected):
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

# Netty-only candidate guard: exact graph snapshots, not device runtime.
NETTY_TARGETS = {":unified-test-platform-core",
                 ":unified-test-platform-android-test-plugin-host-emulator-control"}


def netty_trial(rows, prior, desired):
    if len(desired) != 11 or any(not v.startswith("io.netty:") or
                                  not v.endswith(":4.1.137.Final") for v in desired):
        raise ValueError("Unexpected candidate family")
    def transform(records, candidate):
        output = []
        counts = Counter()
        for r in records:
            name = r["configuration"]
            values = set(r["selected"])
            netty = {v for v in values if v.startswith("io.netty:")}
            if name in NETTY_TARGETS:
                counts[name] += 1
                if candidate and netty != desired:
                    raise ValueError("Candidate Netty family mismatch")
                if not candidate and {v.rsplit(":", 1)[0] for v in netty} != {
                        v.rsplit(":", 1)[0] for v in desired}:
                    raise ValueError("Baseline Netty family mismatch")
                values -= netty
            output.append((r["stage_started"], name, tuple(sorted(values)), r["non_module_count"]))
        if set(counts) != NETTY_TARGETS or any(n != 4 for n in counts.values()):
            raise ValueError("Missing exact Netty scope observations")
        return Counter(output)
    if transform(rows, True) != transform(prior, False):
        raise ValueError("Unrelated selected graph changed")
    return {"exact_target_family": True, "unrelated_graph_unchanged": True,
            "target_configurations": sorted(NETTY_TARGETS), "device_runtime": "not_run",
            "dependency_adoption": False}



def lazy_netty_block(patches):
    if len(patches) != 11 or any(not re.fullmatch(r"io\.netty:netty-[a-z0-9-]+", k) or
                                  k == "io.netty:netty-parent" or v != "4.1.137.Final"
                                  for k, v in patches.items()):
        raise ValueError("Invalid exact Netty override")
    names = ", ".join('"' + n.removeprefix(":") + '"' for n in sorted(NETTY_TARGETS))
    return ('\nconfigurations.configureEach {\n' +
            '    if (name in setOf(' + names + ')) {\n' +
            "".join(f'        resolutionStrategy.force("{k}:{v}")\n'
                    for k, v in sorted(patches.items())) +
            '        println("UTP_NETTY_CONFIGURED :" + name)\n    }\n}\n')


def verify_netty_callbacks(callbacks, rows):
    expected = {(r["stage_started"], r["configuration"]) for r in rows
                if r["configuration"] in NETTY_TARGETS}
    observed = set(callbacks)
    if (not expected or not expected <= observed or len(observed) != len(callbacks) or
            any(stage not in STAGES or name not in NETTY_TARGETS for stage, name in observed)):
        raise ValueError("Missing, duplicate or out-of-scope lazy Netty callback")


def netty_self_test():
    desired = {f"io.netty:netty-test-{i}:4.1.137.Final" for i in range(11)}
    baseline = [{"stage_started": str(stage), "event": 1, "configuration": name,
                 "selected": sorted({v.rsplit(":", 1)[0] + ":4.1.93.Final" for v in desired} |
                                    {"example:other:1"}), "non_module_count": 1}
                for stage in range(1, 5) for name in sorted(NETTY_TARGETS)]
    candidate = [{**r, "selected": sorted(desired | {"example:other:1"})} for r in baseline]
    assert netty_trial(candidate, baseline, desired)["exact_target_family"]
    for bad in (candidate[:-1], [{**candidate[0], "selected": ["example:other:1"]}] + candidate[1:],
                [{**candidate[0], "selected": candidate[0]["selected"] + ["example:new:1"]}] + candidate[1:]):
        try:
            netty_trial(bad, baseline, desired)
        except ValueError:
            continue
        raise AssertionError("Invalid Netty trial accepted")
    patches = dict(v.rsplit(":", 1) for v in desired)
    block = lazy_netty_block(patches)
    assert "configurations.configureEach" in block and "configurations.named" not in block
    assert block.count("resolutionStrategy.force(") == 11 and all(n.removeprefix(":") in block for n in NETTY_TARGETS)
    callbacks = [(r["stage_started"], r["configuration"]) for r in candidate]
    verify_netty_callbacks(callbacks, candidate)
    for bad in (callbacks[:-1], callbacks + [callbacks[0]], callbacks + [("1", ":androidLintTool")]):
        try:
            verify_netty_callbacks(bad, candidate)
        except ValueError:
            continue
        raise AssertionError("Invalid callback observation accepted")
    try:
        lazy_netty_block({**patches, "io.netty:netty-parent": "4.1.137.Final"})
    except ValueError:
        pass
    else:
        raise AssertionError("Parent force accepted")
    print("UTP_NETTY_FIXTURES 11 passed", flush=True)

# Guava-only follow-up on successful Netty baseline.
GUAVA_PATCHES = {"com.google.guava:guava": "33.7.2-jre",
                 "com.google.guava:failureaccess": "1.0.3"}


def guava_targets(prior):
    targets = set()
    for r in prior:
        name = r["configuration"]
        if not CONFIG.fullmatch(name):
            raise ValueError("Invalid Guava scope")
        pair = {v.rsplit(":", 1)[0] for v in r["selected"]
                if v.rsplit(":", 1)[0] in GUAVA_PATCHES}
        if pair != set(GUAVA_PATCHES):
            raise ValueError("Missing original Guava pair")
        targets.add(name)
    if len(prior) != 52 or len(targets) != 13:
        raise ValueError("Unexpected baseline Guava scope")
    return targets


def lazy_guava_block(targets):
    if len(targets) != 13 or any(not CONFIG.fullmatch(n) for n in targets):
        raise ValueError("Invalid exact Guava target list")
    names = ", ".join('"' + n.removeprefix(":") + '"' for n in sorted(targets))
    return ('\nconfigurations.configureEach {\n' +
            '    if (name in setOf(' + names + ')) {\n' +
            "".join(f'        resolutionStrategy.force("{k}:{v}")\n'
                    for k, v in sorted(GUAVA_PATCHES.items())) +
            '        println("UTP_GUAVA_CONFIGURED :" + name)\n    }\n}\n')


def guava_trial(rows, prior, callbacks):
    targets = guava_targets(prior)
    desired = {k + ":" + v for k, v in GUAVA_PATCHES.items()}
    def projection(records, candidate):
        result = []
        for r in records:
            if r["configuration"] not in targets:
                raise ValueError("Unexpected Guava configuration")
            values = set(r["selected"])
            pair = {v for v in values if v.rsplit(":", 1)[0] in GUAVA_PATCHES}
            if candidate and pair != desired:
                raise ValueError("Guava pair mismatch")
            result.append((r["stage_started"], r["configuration"],
                           tuple(sorted(values - pair)), r["non_module_count"]))
        return Counter(result)
    if projection(rows, True) != projection(prior, False):
        raise ValueError("Unrelated Guava trial graph changed")
    expected = {(r["stage_started"], r["configuration"]) for r in rows}
    observed = set(callbacks)
    if (not expected or not expected <= observed or len(observed) != len(callbacks) or
            any(stage not in STAGES or name not in targets for stage, name in observed)):
        raise ValueError("Missing, duplicate or out-of-scope Guava callback")
    return {"exact_guava_pair": True, "unrelated_graph_unchanged": True,
            "target_configurations": sorted(targets), "configuration_callbacks": sorted(callbacks),
            "device_runtime": "not_run", "dependency_adoption": False}


def guava_self_test():
    targets = {f":unified-test-platform-fixture-{i}" for i in range(13)}
    old = {"com.google.guava:guava:32.0.1-jre", "com.google.guava:failureaccess:1.0.1"}
    new = {k + ":" + v for k, v in GUAVA_PATCHES.items()}
    prior = [{"stage_started": str(stage), "event": 1, "configuration": name,
              "selected": sorted(old | {"example:other:1"}), "non_module_count": 1}
             for stage in range(1, 5) for name in sorted(targets)]
    rows = [{**r, "selected": sorted(new | {"example:other:1"})} for r in prior]
    callbacks = [(r["stage_started"], r["configuration"]) for r in rows]
    assert guava_trial(rows, prior, callbacks)["exact_guava_pair"]
    block = lazy_guava_block(targets)
    assert block.count("resolutionStrategy.force(") == 2 and "configurations.configureEach" in block
    for bad_rows, bad_callbacks in ((rows[:-1], callbacks),
                                    ([{**rows[0], "selected": sorted(old)}] + rows[1:], callbacks),
                                    ([{**rows[0], "selected": rows[0]["selected"] + ["example:new:1"]}] + rows[1:], callbacks),
                                    (rows, callbacks[:-1]), (rows, callbacks + [callbacks[0]]),
                                    (rows, callbacks + [("1", ":androidLintTool")])):
        try:
            guava_trial(bad_rows, prior, bad_callbacks)
        except ValueError:
            continue
        raise AssertionError("Invalid Guava trial accepted")
    print("UTP_GUAVA_FIXTURES 8 passed", flush=True)
