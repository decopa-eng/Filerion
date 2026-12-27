#!/usr/bin/env python3
"""Build actual debug application on the designated free runner; no release or upload."""
import hashlib
import json
import os
import shutil
import subprocess
import tempfile
import xml.etree.ElementTree as ET
from pathlib import Path
from probe_toolchain import fetch, verify_sha
from probe_sdk import properties, license_fingerprint

ROOT = Path(__file__).resolve().parents[1]

def main():
    if (os.environ.get("GITHUB_REPOSITORY"), os.environ.get("GITHUB_REF"),
            os.environ.get("RUNNER_ENVIRONMENT")) != ("decopa-eng/Filerion", "refs/heads/main", "github-hosted"):
        raise SystemExit("Designated disposable public runner only")
    profile = json.loads((ROOT/"docs/research/TOOLCHAIN-SPIKE-PROFILES.json").read_text())
    p = profile["candidate_profiles"][0]
    if (p["id"], p["gradle"], p["agp"], p["kotlin"]) != ("TC-A","9.5.1","9.3.1","2.4.20"):
        raise ValueError("Unexpected evaluation profile")
    sdk = Path(os.environ["ANDROID_HOME"])
    jar = sdk/"platforms/android-37.0/android.jar"
    if properties(jar.parent/"source.properties").get("Pkg.Revision")!="2":
        raise ValueError("Unexpected SDK revision")
    verify_sha(jar, profile["observed_sdk_smoke"]["android_jar_sha256_observed"])
    before = license_fingerprint(sdk)
    with tempfile.TemporaryDirectory(prefix="filerion-foundation-") as tmp:
        work = Path(tmp)
        proj = work/"project"
        proj.mkdir()
        for name in ("settings.gradle.kts","gradle.properties"):
            shutil.copy2(ROOT/name, proj/name)
        shutil.copytree(ROOT/"app", proj/"app", ignore=shutil.ignore_patterns("build",".gradle"))
        java = os.environ["JAVA_HOME_21_X64"]
        env = {**os.environ,"JAVA_HOME":java,"PATH":java+"/bin:"+os.environ["PATH"],
               "GRADLE_USER_HOME":str(work/"gradle-home")}
        dist=work/"gradle.zip"
        fetch("https://services.gradle.org/distributions/gradle-9.5.1-bin.zip",dist,250_000_000,180)
        verify_sha(dist,p["gradle_bin_sha256_expected"])
        subprocess.run(["unzip","-q",str(dist),"-d",str(work)],check=True,timeout=60)
        cmd=[str(work/"gradle-9.5.1/bin/gradle"),"--no-daemon","--console=plain","--stacktrace",
             "--project-dir",str(proj),"--write-verification-metadata","sha256"]
        for task in (":app:assembleDebug",":app:testDebugUnitTest",":app:lintDebug"):
            subprocess.run(cmd+[task],env=env,stdin=subprocess.DEVNULL,check=True,timeout=420)
            print("FOUNDATION_TASK "+json.dumps({"task":task,"result":"success"}),flush=True)
            if task == ":app:testDebugUnitTest":
                results=list((proj/"app/build/test-results/testDebugUnitTest").glob("TEST-*.xml"))
                totals={k:0 for k in ("tests","failures","errors","skipped")}
                for file in results:
                    root=ET.parse(file).getroot()
                    for k in totals: totals[k]+=int(root.attrib.get(k,"0"))
                if totals["tests"]!=335 or any(totals[k] for k in ("failures","errors","skipped")):
                    raise ValueError("Missing or failing Foundation tests")
                print("FOUNDATION_UNIT_TESTS "+json.dumps(totals),flush=True)
        apks=list((proj/"app/build/outputs/apk/debug").glob("*.apk"))
        if len(apks)!=1: raise ValueError("Expected one debug APK")
        apk=apks[0]
        badging=subprocess.check_output([str(sdk/"build-tools/36.0.0/aapt"),"dump","badging",str(apk)],text=True,timeout=30)
        if "package: name='com.decopa.filerion'" not in badging or "sdkVersion:'29'" not in badging or any(line.startswith("uses-permission") for line in badging.splitlines()):
            raise ValueError("Unexpected APK identity or permissions")
        subprocess.run([str(sdk/"build-tools/36.0.0/apksigner"),"verify",str(apk)],check=True,timeout=30)
        if license_fingerprint(sdk)!=before: raise ValueError("SDK license state changed")
        print("FOUNDATION_RESULT "+json.dumps({"commit":os.environ["GITHUB_SHA"],"apk_sha256":hashlib.sha256(apk.read_bytes()).hexdigest(),"apk_bytes":apk.stat().st_size,"unit_tests":totals,"permissions":0,"debug_signature_verified":True,"device_runtime":"not_run","release":"not_run","dependency_adoption":False}),flush=True)

if __name__=="__main__":
    main()
