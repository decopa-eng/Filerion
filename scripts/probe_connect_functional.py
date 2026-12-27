#!/usr/bin/env python3
"""Isolated host-only candidate functional trial; no production dependency import."""
import json
import os
import shutil
import subprocess
import tempfile
import time
import xml.etree.ElementTree as ET
from pathlib import Path
from probe_connect_candidate import fetch as fetch_candidate, CENTRAL, LIMIT, sha
from probe_toolchain import fetch, verify_sha
from probe_sdk import properties, license_fingerprint

ROOT = Path(__file__).resolve().parents[1]
PROBE = ROOT/"docs/quality/probes"
def main():
    if (os.environ.get("GITHUB_REPOSITORY"),os.environ.get("GITHUB_REF"),os.environ.get("RUNNER_ENVIRONMENT")) != (
            "decopa-eng/Filerion","refs/heads/main","github-hosted"):
        raise SystemExit("Designated disposable public runner only")
    passive = json.loads((ROOT/"docs/quality/CONNECT-PASSIVE-52049511447.json").read_text())
    graph = json.loads((ROOT/"docs/quality/CONNECT-GRAPH-52050386951.json").read_text())
    if passive["conclusion"]!="success" or graph["conclusion"]!="success" or graph["osv_queries"]!=10 or graph["matched_coordinates"]!=0:
        raise ValueError("Missing candidate evidence")
    known = {r["coordinate"]:r for r in passive["records"]}
    sdk = Path(os.environ["ANDROID_HOME"])
    profile = json.loads((ROOT/"docs/research/TOOLCHAIN-SPIKE-PROFILES.json").read_text())
    p = profile["candidate_profiles"][0]
    if (p["id"],p["gradle"],p["agp"],p["kotlin"]) != ("TC-A","9.5.1","9.3.1","2.4.20"):
        raise ValueError("Toolchain")
    jar = sdk/"platforms/android-37.0/android.jar"
    if properties(jar.parent/"source.properties").get("Pkg.Revision")!="2":
        raise ValueError("SDK")
    verify_sha(jar,profile["observed_sdk_smoke"]["android_jar_sha256_observed"])
    before = license_fingerprint(sdk)
    with tempfile.TemporaryDirectory(prefix="filerion-dav-host-probe-") as tmp:
        work = Path(tmp)
        proj = work/"project"
        proj.mkdir()
        for name in ("settings.gradle.kts","gradle.properties"):
            shutil.copy2(ROOT/name,proj/name)
        shutil.copytree(ROOT/"app",proj/"app",ignore=shutil.ignore_patterns("build",".gradle"))
        libs = proj/"app"/"probe-libs"
        libs.mkdir()
        for coord in ("com.squareup.okhttp3:okhttp-jvm:5.5.1","com.squareup.okio:okio-jvm:3.18.1"):
            g,a,v = coord.split(":")
            path = libs/f"{a}-{v}.jar"
            rec = known[coord]
            binary = fetch_candidate(f"{CENTRAL}/{g.replace('.','/')}/{a}/{v}/{path.name}",path,LIMIT,time.monotonic()+90)
            if (len(binary),sha(binary)) != (rec["binary_bytes"],rec["binary_sha256"]):
                raise ValueError("Candidate hash drift")
            print("CONNECT_FUNCTIONAL_INPUT "+json.dumps({"coordinate":coord,"sha256":sha(binary),"bytes":len(binary)}),flush=True)
        target = proj/"app/src/test/java/com/decopa/filerion/core"
        for name in ("OkHttpDavProbe.kt","OkHttpDavProbeTest.kt"):
            shutil.copy2(PROBE/name,target/name)
        build = proj/"app/build.gradle.kts"
        build.write_text(build.read_text()+'\ndependencies { add("testImplementation", files("probe-libs/okhttp-jvm-5.5.1.jar","probe-libs/okio-jvm-3.18.1.jar")) }\n')
        java = os.environ["JAVA_HOME_21_X64"]
        env = {**os.environ,"JAVA_HOME":java,"PATH":java+"/bin:"+os.environ["PATH"],
               "GRADLE_USER_HOME":str(work/"gradle-home")}
        dist = work/"gradle.zip"
        fetch("https://services.gradle.org/distributions/gradle-9.5.1-bin.zip",dist,250_000_000,180)
        verify_sha(dist,p["gradle_bin_sha256_expected"])
        subprocess.run(["unzip","-q",str(dist),"-d",str(work)],check=True,timeout=60)
        cmd = [str(work/"gradle-9.5.1/bin/gradle"),"--no-daemon","--console=plain","--project-dir",str(proj),
               ":app:testDebugUnitTest","--tests","com.decopa.filerion.core.OkHttpDavProbeTest"]
        subprocess.run(cmd,env=env,stdin=subprocess.DEVNULL,check=True,timeout=540)
        files = list((proj/"app/build/test-results/testDebugUnitTest").glob("TEST-*.xml"))
        if len(files)!=1:
            raise ValueError("Unexpected test suite count")
        report = ET.parse(files[0]).getroot()
        totals = {k:int(report.attrib.get(k,"0")) for k in ("tests","failures","errors","skipped")}
        if totals!={"tests":10,"failures":0,"errors":0,"skipped":0}:
            raise ValueError("Candidate tests not passed")
    if license_fingerprint(sdk)!=before:
        raise ValueError("SDK license state changed")
    print("CONNECT_FUNCTIONAL_RESULT "+json.dumps({"commit":os.environ["GITHUB_SHA"],"tests":totals,
          "scope":"JVM loopback fixture only","dependency_adoption":False,"android_runtime":"not_run",
          "publisher_trust_verified":False}),flush=True)

if __name__=="__main__":
    main()
