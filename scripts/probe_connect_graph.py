#!/usr/bin/env python3
"""Resolve candidate and baseline in temporary copies. No app build or candidate execution."""
import json
import os
import re
import shutil
import subprocess
import tempfile
import time
from pathlib import Path
from probe_toolchain import fetch, verify_sha
from probe_sdk import properties, license_fingerprint
from probe_connect_candidate import osv, fetch as fetch_candidate, aar_leads, jar_leads, sha, CENTRAL, GOOGLE, LIMIT

ROOT = Path(__file__).resolve().parents[1]
EVIDENCE = ROOT / "docs/quality/CONNECT-PASSIVE-52049511447.json"
TASK = ROOT / "docs/quality/probes/ConnectGraphProbe.gradle.kts"
FIRST_GRAPH = ROOT / "docs/quality/CONNECT-GRAPH-52049919262-FAILURE.json"
COORD = re.compile(r"[A-Za-z0-9_.+-]+:[A-Za-z0-9_.+-]+:[A-Za-z0-9_.+-]+")
HASH = re.compile(r"[0-9a-f]{64}")


def validate(data):
    nodes = data["nodes"]
    edges = data["edges"]
    artifacts = data["artifacts"]
    if not 1 <= len(nodes) <= 64 or len(set(nodes)) != len(nodes) or nodes.count("project::app") != 1:
        raise ValueError("Unexpected graph nodes")
    if any(n != "project::app" and not COORD.fullmatch(n) for n in nodes):
        raise ValueError("Invalid module identity")
    if len(edges) > 512 or any(e["from"] not in nodes or e["to"] not in nodes for e in edges):
        raise ValueError("Graph edge mismatch")
    if not 1 <= len(artifacts) <= 64:
        raise ValueError("Artifact count")
    seen = set()
    for a in artifacts:
        c = a["coordinate"]
        n = a["name"]
        if (not COORD.fullmatch(c) or not re.fullmatch(r"[A-Za-z0-9_.+-]+\.(?:jar|aar)",n)
                or c not in nodes or (c,Path(n).suffix) in seen or not HASH.fullmatch(a["sha256"]) or not 0 < a["bytes"] <= 24_000_000):
            raise ValueError("Artifact metadata")
        seen.add((c,Path(n).suffix))
    return data


def artifact_key(a):
    return a["coordinate"], Path(a["name"]).suffix[1:]


def content_identity(a):
    return a["bytes"], a["sha256"]


def passive_index(records):
    known = {}
    for rec in records:
        k = rec["coordinate"],rec["metadata"]["packaging"]
        if k in known or k[1] not in ("jar","aar") or not COORD.fullmatch(k[0]):
            raise ValueError("Passive identity")
        known[k] = (rec["binary_bytes"],rec["binary_sha256"])
    return known


def delta(baseline,candidate,known):
    old = {artifact_key(a):a for a in baseline["artifacts"]}
    new = {artifact_key(a):a for a in candidate["artifacts"]}
    for k in old.keys() & new.keys():
        if content_identity(old[k]) != content_identity(new[k]):
            raise ValueError("Unchanged coordinate artifact drift")
    checked = []
    for k,a in new.items():
        if k in known:
            if content_identity(a) != known[k]:
                raise ValueError("Passive artifact hash or length mismatch")
            checked.append({"coordinate":k[0],"packaging":k[1],"resolved_name":a["name"]})
    required = {
        ("com.squareup.okhttp3:okhttp-android:5.5.1","aar"),
        ("com.squareup.okio:okio-jvm:3.18.1","jar"),
        ("androidx.startup:startup-runtime:1.2.0","aar"),
        ("androidx.annotation:annotation-jvm:1.10.0","jar"),
    }
    if not required <= { (x["coordinate"],x["packaging"]) for x in checked } or any(
            a["coordinate"].startswith("com.squareup.okhttp3:okhttp-jvm:") for a in candidate["artifacts"]):
        raise ValueError("Unexpected Android variant")
    return {"added_nodes":sorted(set(candidate["nodes"])-set(baseline["nodes"])),
            "removed_nodes":sorted(set(baseline["nodes"])-set(candidate["nodes"])),
            "added_artifacts":[new[k] for k in sorted(new.keys()-old.keys())],
            "removed_artifacts":[old[k] for k in sorted(old.keys()-new.keys())],
            "matched_passive_files":sorted(checked,key=lambda x:x["coordinate"])}


def inspect_remaining(candidate,known,folder):
    # Re-fetch exact coordinates not in first passive inventory. No package execution.
    result = []
    deadline = time.monotonic()+120
    for a in candidate["artifacts"]:
        key = artifact_key(a)
        if key in known:
            continue
        g,name,v = key[0].split(":")
        ext = key[1]
        base = GOOGLE if g.startswith("androidx.") else CENTRAL
        origin = f"{base}/{g.replace('.','/')}/{name}/{v}/{name}-{v}.{ext}"
        path = folder / ("selected."+ext)
        data = fetch_candidate(origin,path,LIMIT,deadline)
        if (len(data),sha(data)) != content_identity(a):
            raise ValueError("Selected artifact differs from repository bytes")
        leads = aar_leads(data,folder) if ext == "aar" else jar_leads(path)
        result.append({"coordinate":key[0],"packaging":ext,"origin":origin,
                       "sha256":sha(data),"bytes":len(data),"archive":leads,
                       "publisher_signature_verified":False})
    return result


def self_test():
    def reject(fn):
        try:
            fn()
        except ValueError:
            return
        raise AssertionError("Expected rejection")
    a = {"coordinate":"g:a:1","name":"a-1.jar","bytes":1,"sha256":"0"*64}
    b = {"nodes":["project::app","g:a:1"],"edges":[{"from":"project::app","to":"g:a:1"}],"artifacts":[a]}
    assert validate(b) == b
    reject(lambda: validate({**b,"nodes":b["nodes"]+["g:a:1"]}))
    reject(lambda: validate({**b,"edges":[{"from":"project::app","to":"unknown"}]}))
    reject(lambda: validate({**b,"artifacts":[{**a,"name":"../a.jar"}]}))
    reject(lambda: delta(b,{**b,"artifacts":[{**a,"sha256":"1"*64}]},{}))
    reject(lambda: delta(b,b,{}))
    # Replay actual Gradle artifact alias, not an invented naming assumption.
    evidence = json.loads(FIRST_GRAPH.read_text())
    raw = json.loads(EVIDENCE.read_text())
    old,new = [validate(g) for g in evidence["graphs"]]
    known = passive_index(raw["records"])
    change = delta(old,new,known)
    assert len(change["matched_passive_files"]) == 4 and len(change["added_artifacts"]) == 5
    assert any(a["resolved_name"]=="okhttp.aar" for a in change["matched_passive_files"])
    changed = {**new,"artifacts":[{**a,"sha256":"1"*64} if a["name"]=="okhttp.aar" else a
                                  for a in new["artifacts"]]}
    reject(lambda: delta(old,changed,known))
    swapped = {**new,"artifacts":[{**a,"coordinate":"com.squareup.okhttp3:okhttp-jvm:5.5.1"}
                                  if a["name"]=="okhttp.aar" else a for a in new["artifacts"]]}
    reject(lambda: delta(old,swapped,known))
    reject(lambda: validate({**new,"artifacts":new["artifacts"]+[{
        **new["artifacts"][0],"name":"another.jar"}]}))
    reject(lambda: validate({**b,"artifacts":[{**a,"coordinate":"g:other:1"}]}))
    print("CONNECT_GRAPH_FIXTURES 12/12 passed",flush=True)


def main():
    self_test()
    if (os.environ.get("GITHUB_REPOSITORY"),os.environ.get("GITHUB_REF"),os.environ.get("RUNNER_ENVIRONMENT")) != (
            "decopa-eng/Filerion","refs/heads/main","github-hosted"):
        raise SystemExit("Designated disposable public runner only")
    observed = json.loads(EVIDENCE.read_text())
    if observed["commit"]!="7ae34a18b48957716873e39b7d2d365dbd181d8a" or observed["conclusion"]!="success" or len(observed["records"])!=6:
        raise ValueError("Unexpected passive evidence")
    known = passive_index(observed["records"])
    profile = json.loads((ROOT/"docs/research/TOOLCHAIN-SPIKE-PROFILES.json").read_text())
    p = profile["candidate_profiles"][0]
    if (p["id"],p["gradle"],p["agp"],p["kotlin"]) != ("TC-A","9.5.1","9.3.1","2.4.20"):
        raise ValueError("Unexpected toolchain")
    sdk = Path(os.environ["ANDROID_HOME"])
    jar = sdk/"platforms/android-37.0/android.jar"
    if properties(jar.parent/"source.properties").get("Pkg.Revision")!="2":
        raise ValueError("Unexpected SDK revision")
    verify_sha(jar,profile["observed_sdk_smoke"]["android_jar_sha256_observed"])
    before = license_fingerprint(sdk)
    with tempfile.TemporaryDirectory(prefix="filerion-connect-graph-") as tmp:
        work = Path(tmp)
        proj = work/"project"
        proj.mkdir()
        for name in ("settings.gradle.kts","gradle.properties"):
            shutil.copy2(ROOT/name,proj/name)
        shutil.copytree(ROOT/"app",proj/"app",ignore=shutil.ignore_patterns("build",".gradle"))
        java = os.environ["JAVA_HOME_21_X64"]
        env = {**os.environ,"JAVA_HOME":java,"PATH":java+"/bin:"+os.environ["PATH"],
               "GRADLE_USER_HOME":str(work/"gradle-home")}
        dist = work/"gradle.zip"
        fetch("https://services.gradle.org/distributions/gradle-9.5.1-bin.zip",dist,250_000_000,180)
        verify_sha(dist,p["gradle_bin_sha256_expected"])
        subprocess.run(["unzip","-q",str(dist),"-d",str(work)],check=True,timeout=60)
        cmd = [str(work/"gradle-9.5.1/bin/gradle"),"--no-daemon","--no-configuration-cache",
               "--console=plain","--project-dir",str(proj),":app:connectGraphProbe"]
        build = proj/"app/build.gradle.kts"
        original = build.read_text()
        task = TASK.read_text()
        def resolve(label,addition):
            build.write_text(original+"\n"+addition+"\n"+task)
            proc = subprocess.run(cmd,env=env,stdin=subprocess.DEVNULL,capture_output=True,text=True,timeout=300)
            if proc.returncode:
                print(proc.stdout[-12000:],proc.stderr[-12000:],flush=True)
                raise ValueError("Resolution failed: "+label)
            lines = [line for line in proc.stdout.splitlines() if line.startswith("CONNECT_GRAPH ")]
            if len(lines)!=1:
                raise ValueError("Missing graph result")
            data = validate(json.loads(lines[0].split(" ",1)[1]))
            print("CONNECT_RESOLVED_GRAPH "+json.dumps({"scope":label,**data}),flush=True)
            return data
        baseline = resolve("baseline","")
        candidate = resolve("candidate",'dependencies { add("implementation", "com.squareup.okhttp3:okhttp:5.5.1") }')
        change = delta(baseline,candidate,known)
        print("CONNECT_GRAPH_DELTA "+json.dumps(change),flush=True)
        remaining = inspect_remaining(candidate,known,work)
        print("CONNECT_SELECTED_INVENTORY "+json.dumps(remaining),flush=True)
        coords = sorted({c for c in candidate["nodes"] if COORD.fullmatch(c)} |
                        {a["coordinate"] for a in candidate["artifacts"]})
        if len(coords)>64:
            raise ValueError("Advisory query bound")
        advisory = osv([tuple(c.split(":")) for c in coords],time.monotonic()+60)
        print("CONNECT_GRAPH_ADVISORY "+json.dumps(advisory),flush=True)
    if license_fingerprint(sdk)!=before:
        raise ValueError("SDK license state changed")
    print("CONNECT_GRAPH_RESULT "+json.dumps({"commit":os.environ["GITHUB_SHA"],
        "baseline_artifacts":len(baseline["artifacts"]),"candidate_artifacts":len(candidate["artifacts"]),
        "matched_passive_files":len(change["matched_passive_files"]),"remaining_artifacts_observed":len(remaining),"osv_queries":len(advisory),
        "matched_coordinates":sum(bool(x["advisories"]) for x in advisory),
        "publisher_trust_verified":False,"candidate_executed":False,"dependency_adoption":False}),flush=True)


if __name__=="__main__":
    main()
