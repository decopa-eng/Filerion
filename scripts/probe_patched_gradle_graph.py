#!/usr/bin/env python3
"""Compare patched Gradle resolution with the verified baseline; query only new coordinates.
No APK build, test execution, production pin change or adoption."""
import json
import re
import os
import shutil
import subprocess
import tempfile
import time
from pathlib import Path

from probe_toolchain import fetch, verify_sha
from probe_sdk import properties, license_fingerprint
from probe_dependency_advisories import collect
from probe_connect_graph import validate

ROOT = Path(__file__).resolve().parents[1]
SOURCE = "b3334b23d829bdc82cf94932f12be0471ef89539"
EXPECTED = {"org.jetbrains.kotlin:kotlin-stdlib:2.4.20",
            "org.jetbrains:annotations:13.0"}

def main():
    if (os.environ.get("GITHUB_REPOSITORY"), os.environ.get("GITHUB_REF"),
        os.environ.get("RUNNER_ENVIRONMENT")) != (
            "decopa-eng/Filerion", "refs/heads/main", "github-hosted"):
        raise SystemExit("Designated disposable public runner only")
    subprocess.run(["git","diff","--quiet",SOURCE,"HEAD","--","app",
                    "settings.gradle.kts","gradle.properties"],cwd=ROOT,check=True,timeout=30)
    e=json.loads((ROOT/"docs/quality/QUALIFICATION-BUILD-52274602448.json").read_text())
    if (e["commit"]!=SOURCE or e["conclusion"]!="success" or
        e["unit_tests"]!={"tests":696,"failures":0,"errors":0,"skipped":0} or
        e["permissions"]!=0 or not e["debug_signature_verified"]):
        raise ValueError("Missing verified app evidence")
    prior=json.loads((ROOT/"docs/quality/STANDARD-RUNTIME-52276982708.json").read_text())
    if (prior["app_source"]!=SOURCE or prior["conclusion"]!="success" or
        prior["matched_coordinates"]!=0 or {x["coordinate"] for x in prior["advisory"]}!=EXPECTED or
        any(x["advisories"] for x in prior["advisory"])):
        raise ValueError("Unexpected prior runtime evidence")
    candidate=json.loads((ROOT/"docs/quality/GRADLE-SECURITY-52285672861.json").read_text())
    old=json.loads((ROOT/"docs/quality/STANDARD-BUILD-52282668084.json").read_text())
    if (candidate["app_source"]!=SOURCE or candidate["conclusion"]!="success" or
        candidate["gradle"]!="9.9.4" or candidate["toolchain_adoption"] is not False or
        old["app_source"]!=SOURCE or old["conclusion"]!="success" or
        old["matched_coordinates"]!=0 or len(old["coordinate_scopes"])!=126 or
        old["fresh_queries"]+len(old["reused_runtime_queries"])!=126):
        raise ValueError("Comparison evidence mismatch")
    profile=json.loads((ROOT/"docs/research/TOOLCHAIN-SPIKE-PROFILES.json").read_text())
    p=profile["candidate_profiles"][0]
    if (p["id"],p["gradle"],p["agp"],p["kotlin"])!=("TC-A","9.5.1","9.3.1","2.4.20"):
        raise ValueError("Toolchain drift")
    sdk=Path(os.environ["ANDROID_HOME"])
    jar=sdk/"platforms/android-37.0/android.jar"
    if properties(jar.parent/"source.properties").get("Pkg.Revision")!="2":
        raise ValueError("SDK revision drift")
    verify_sha(jar,profile["observed_sdk_smoke"]["android_jar_sha256_observed"])
    before=license_fingerprint(sdk)
    with tempfile.TemporaryDirectory(prefix="filerion-build-graph-") as tmp:
        work=Path(tmp)
        proj=work/"project"
        proj.mkdir()
        for name in ("settings.gradle.kts","gradle.properties"):
            shutil.copy2(ROOT/name,proj/name)
        shutil.copytree(ROOT/"app",proj/"app",ignore=shutil.ignore_patterns("build",".gradle"))
        build=proj/"app/build.gradle.kts"
        build.write_text(build.read_text()+"\n"+(ROOT/"docs/quality/probes/StandardBuildGraphProbe.gradle.kts").read_text()+
                         "\n"+(ROOT/"docs/quality/probes/ConnectGraphProbe.gradle.kts").read_text())
        java=os.environ["JAVA_HOME_21_X64"]
        env={**os.environ,"JAVA_HOME":java,"PATH":java+"/bin:"+os.environ["PATH"],
             "GRADLE_USER_HOME":str(work/"gradle-home")}
        dist=work/"gradle.zip"
        fetch("https://services.gradle.org/distributions/gradle-9.9.4-bin.zip",dist,250_000_000,180)
        verify_sha(dist,"b2e9488498a2495d12f499d55c9a16fc48b1961ef051d384e13276e333de9f9b")
        subprocess.run(["unzip","-q",str(dist),"-d",str(work)],check=True,timeout=60)
        cmd=[str(work/"gradle-9.9.4/bin/gradle"),"--no-daemon","--no-configuration-cache",
             "--console=plain","--stacktrace","--project-dir",str(proj),":app:standardBuildGraphProbe",":app:connectGraphProbe"]
        proc=subprocess.run(cmd,env=env,stdin=subprocess.DEVNULL,capture_output=True,text=True,timeout=300)
        if proc.returncode:
            # Preserve completed scope markers even if a later scope fails.
            for line in proc.stdout.splitlines():
                if line.startswith("STANDARD_BUILD_GRAPH "):
                    print(line,flush=True)
            print(proc.stdout[-4000:],proc.stderr[-16000:],flush=True)
            raise ValueError("Resolution failed")
        lines=[x for x in proc.stdout.splitlines() if x.startswith("STANDARD_BUILD_GRAPH ")]
        if len(lines)!=3:
            raise ValueError("Missing graph scopes")
        graphs=[json.loads(x.split(" ",1)[1]) for x in lines]
        names={"buildscript","lint","unitTestRuntime"}
        if {g["scope"] for g in graphs}!=names:
            raise ValueError("Unexpected graph scopes")
        coords={}
        for graph in graphs:
            scope=graph["scope"]
            nodes=graph["nodes"]
            if (len(nodes)!=len(set(nodes)) or not 2<=len(nodes)<=600 or
                nodes.count("root")!=1 or len(graph["edges"])>4000 or
                any(n!="root" and not re.fullmatch(r"[A-Za-z0-9_.+-]+:[A-Za-z0-9_.+-]+:[A-Za-z0-9_.+-]+",n) for n in nodes) or
                any(e["from"] not in nodes or e["to"] not in nodes for e in graph["edges"])):
                raise ValueError("Invalid graph: "+scope)
            for n in nodes:
                if n!="root":
                    coords.setdefault(n,[]).append(scope)
            print("STANDARD_BUILD_SCOPE "+json.dumps(graph),flush=True)
        selected={g["scope"]:set(g["nodes"]) for g in graphs}
        if not {"com.android.tools.build:gradle:9.3.1",
                "org.jetbrains.kotlin:kotlin-gradle-plugin:2.4.20"} <= selected["buildscript"]:
            raise ValueError("Buildscript positive control missing")
        if not any(x.startswith("com.android.tools.lint:lint:") or
                   x.startswith("com.android.tools.lint:lint-cli:") for x in selected["lint"]):
            raise ValueError("Lint positive control missing")
        if not EXPECTED | {"junit:junit:4.13.2"} <= selected["unitTestRuntime"]:
            raise ValueError("Test runtime positive control missing")
        runtime_lines=[x for x in proc.stdout.splitlines() if x.startswith("CONNECT_GRAPH ")]
        if len(runtime_lines)!=1:
            raise ValueError("Missing runtime graph")
        runtime=validate(json.loads(runtime_lines[0].split(" ",1)[1]))
        def canonical(g,fields):
            return tuple(sorted(json.dumps(x,sort_keys=True) for x in g[k]) for k in fields)
        runtime_equal=canonical(runtime,("nodes","edges","artifacts"))==canonical(prior["graph"],("nodes","edges","artifacts"))
        print("PATCHED_RUNTIME_GRAPH "+json.dumps(runtime),flush=True)
        old_graphs={g["scope"]:g for g in old["graphs"]}
        if set(old_graphs)!=names:
            raise ValueError("Baseline scope drift")
        comparison={}
        for g in graphs:
            previous=old_graphs[g["scope"]]
            comparison[g["scope"]]={"added":sorted(set(g["nodes"])-set(previous["nodes"])),
                                    "removed":sorted(set(previous["nodes"])-set(g["nodes"])),
                                    "edges_equal":canonical(g,("edges",))==canonical(previous,("edges",))}
        for coordinate in {a["coordinate"] for a in runtime["artifacts"]}:
            coords.setdefault(coordinate,[]).append("debugRuntimeClasspath")
        previous_coords=set(old["coordinate_scopes"])|EXPECTED
        keys=sorted(set(coords)-previous_coords)
        reused=sorted(set(coords)&previous_coords)
        if len(keys)>700 or not coords or len(coords)>700:
            raise ValueError("Advisory query bound")
        queries=[{"package":{"name":k.rsplit(":",1)[0],"ecosystem":"Maven"},
                  "version":k.rsplit(":",1)[1]} for k in keys]
        observed=collect(queries) if queries else {}
        if set(observed)!=set(range(len(keys))):
            raise ValueError("Incomplete advisory coverage")
        hits=[{"coordinate":k,"scopes":coords[k],"advisories":observed[i]}
              for i,k in enumerate(keys) if observed[i]]
        if license_fingerprint(sdk)!=before:
            raise ValueError("SDK license drift")
        print("PATCHED_GRADLE_GRAPH_RESULT "+json.dumps({
            "commit":os.environ["GITHUB_SHA"],"app_source":SOURCE,
            "scope_counts":{k:len(v)-1 for k,v in selected.items()},
            "gradle":"9.9.4","coordinate_scopes":coords,"fresh_queries":len(keys),
            "new_coordinates":keys,"reused_coordinates":reused,
            "removed_coordinates":sorted(previous_coords-set(coords)),
            "scope_delta":comparison,"runtime_graph_and_artifacts_equal":runtime_equal,
            "baseline_build_evidence":"STANDARD-BUILD-52282668084.json",
            "runtime_evidence":"STANDARD-RUNTIME-52276982708.json",
            "matches":hits,"matched_coordinates":len(hits),
            "coverage":"three selected build/test graphs and exact runtime JAR graph; no build artifact variant hashes or complete execution SBOM",
            "gradle_distribution_advisory":"not_run","jdk_advisory":"not_run",
            "sdk_build_tools_advisory":"not_run","publisher_trust_verified":False,
            "license_clearance":False,"apk_built":False,"unit_tests":"not_run",
            "runtime":"not_run","release":"not_run","dependency_adoption":False,
            "toolchain_adoption":False}),flush=True)
        if hits or not runtime_equal:
            raise ValueError("New advisory or runtime artifact change requires review")

if __name__=="__main__":
    main()
