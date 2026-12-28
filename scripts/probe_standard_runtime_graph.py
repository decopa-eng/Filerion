#!/usr/bin/env python3
"""Resolve exact standard runtime graph and query current advisory index.
No APK build, new dependency, candidate execution, install or release."""
import json
import os
import shutil
import subprocess
import tempfile
import time
from pathlib import Path

from probe_toolchain import fetch, verify_sha
from probe_sdk import properties, license_fingerprint
from probe_connect_graph import validate
from probe_connect_candidate import osv, fetch as fetch_candidate, CENTRAL, LIMIT, META, sha
from probe_candidate_origin_license import jar_leads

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
    prior=json.loads((ROOT/"docs/quality/VAULT-TINK-GRAPH-52221546696.json").read_text())
    if prior["conclusion"]!="success" or prior["dependency_adoption"] is not False:
        raise ValueError("Unexpected prior graph evidence")
    baseline=validate(prior["graphs"][0])
    if set(baseline["nodes"]) != EXPECTED | {"project::app"}:
        raise ValueError("Baseline graph drift")
    registry=json.loads((ROOT/"docs/project/third-party.json").read_text())
    if any(x["adopted"] is not False for x in registry["components"]):
        raise ValueError("Candidate adoption requires separate review")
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
    with tempfile.TemporaryDirectory(prefix="filerion-standard-graph-") as tmp:
        work=Path(tmp)
        proj=work/"project"
        proj.mkdir()
        for name in ("settings.gradle.kts","gradle.properties"):
            shutil.copy2(ROOT/name,proj/name)
        shutil.copytree(ROOT/"app",proj/"app",ignore=shutil.ignore_patterns("build",".gradle"))
        build=proj/"app/build.gradle.kts"
        build.write_text(build.read_text()+"\n"+(ROOT/"docs/quality/probes/ConnectGraphProbe.gradle.kts").read_text())
        java=os.environ["JAVA_HOME_21_X64"]
        env={**os.environ,"JAVA_HOME":java,"PATH":java+"/bin:"+os.environ["PATH"],
             "GRADLE_USER_HOME":str(work/"gradle-home")}
        dist=work/"gradle.zip"
        fetch("https://services.gradle.org/distributions/gradle-9.5.1-bin.zip",dist,250_000_000,180)
        verify_sha(dist,p["gradle_bin_sha256_expected"])
        subprocess.run(["unzip","-q",str(dist),"-d",str(work)],check=True,timeout=60)
        cmd=[str(work/"gradle-9.5.1/bin/gradle"),"--no-daemon","--no-configuration-cache",
             "--console=plain","--project-dir",str(proj),":app:connectGraphProbe"]
        proc=subprocess.run(cmd,env=env,stdin=subprocess.DEVNULL,capture_output=True,text=True,timeout=300)
        if proc.returncode:
            print(proc.stdout[-12000:],proc.stderr[-12000:],flush=True)
            raise ValueError("Resolution failed")
        lines=[x for x in proc.stdout.splitlines() if x.startswith("CONNECT_GRAPH ")]
        if len(lines)!=1:
            raise ValueError("Missing graph")
        graph=validate(json.loads(lines[0].split(" ",1)[1]))
        # Compare complete graph identities, not merely count or version.
        def canonical(g):
            return (sorted(g["nodes"]),
                    sorted(json.dumps(x,sort_keys=True) for x in g["edges"]),
                    sorted(json.dumps(x,sort_keys=True) for x in g["artifacts"]))
        print("STANDARD_RUNTIME_GRAPH "+json.dumps(graph),flush=True)
        if canonical(graph)!=canonical(baseline):
            raise ValueError("Runtime graph differs from prior evidence")
        if {a["coordinate"] for a in graph["artifacts"]}!=EXPECTED or len(graph["artifacts"])!=2:
            raise ValueError("Unexpected artifact set")
        records=[]
        deadline=time.monotonic()+120
        for a in graph["artifacts"]:
            group,name,version=a["coordinate"].split(":")
            origin=f"{CENTRAL}/{group.replace('.','/')}/{name}/{version}/{name}-{version}"
            path=work/"selected.jar"
            raw=fetch_candidate(origin+".jar",path,LIMIT,deadline)
            if (len(raw),sha(raw))!=(a["bytes"],a["sha256"]):
                raise ValueError("Repository bytes differ from Gradle artifact")
            pom=fetch_candidate(origin+".pom",work/"selected.pom",META,deadline)
            if b"<!DOCTYPE" in pom.upper() or b"<!ENTITY" in pom.upper() or b"\x00" in pom:
                raise ValueError("POM declaration")
            import xml.etree.ElementTree as ET
            from probe_patch_candidates import coordinates
            model=ET.fromstring(pom)
            if coordinates(model)!=(group,name,version):
                raise ValueError("POM identity")
            ns=model.tag[:-len("project")]
            licenses=[{k:x.findtext(ns+k) for k in ("name","url")}
                      for x in model.findall(ns+"licenses/"+ns+"license")]
            if len(licenses)>32:
                raise ValueError("POM license inventory")
            record={**a,"origin":origin+".jar","pom_sha256":sha(pom),
                    "license_declarations":licenses,"archive":jar_leads(path),
                    "publisher_signature_verified":False}
            records.append(record)
            print("STANDARD_RUNTIME_ARTIFACT "+json.dumps(record),flush=True)
        advisory=osv([tuple(x.split(":")) for x in sorted(EXPECTED)],time.monotonic()+60)
        if license_fingerprint(sdk)!=before:
            raise ValueError("SDK license drift")
        matches=sum(bool(x["advisories"]) for x in advisory)
        print("STANDARD_RUNTIME_RESULT "+json.dumps({
            "commit":os.environ["GITHUB_SHA"],"app_source":SOURCE,
            "foundation_run":52274602448,"graph":graph,"prior_graph_equal":True,
            "records":records,"advisory":advisory,"matched_coordinates":matches,
            "scope":"debugRuntimeClasspath resolution, not APK class attribution",
            "standard_apk_permissions":e["permissions"],"candidate_components_adopted":0,
            "build_tool_advisory_refresh":"not_run","publisher_trust_verified":False,
            "license_clearance":False,"apk_built":False,"runtime":"not_run",
            "release":"not_run","dependency_adoption":False}),flush=True)
        if matches:
            raise ValueError("Advisory review required")

if __name__=="__main__":
    main()
