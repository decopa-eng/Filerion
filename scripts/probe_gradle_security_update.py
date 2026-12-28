#!/usr/bin/env python3
"""One-variable free Gradle security update diagnostic, not adoption."""
import json
import os
import shutil
import subprocess
import tempfile
from pathlib import Path
from probe_toolchain import digest
from probe_sdk import properties, license_fingerprint

ROOT=Path(__file__).resolve().parents[1]
SOURCE="b3334b23d829bdc82cf94932f12be0471ef89539"
VERSION="9.9.4"
SHA="b2e9488498a2495d12f499d55c9a16fc48b1961ef051d384e13276e333de9f9b"

def main():
    if (os.environ.get("GITHUB_REPOSITORY"),os.environ.get("GITHUB_REF"),
        os.environ.get("RUNNER_ENVIRONMENT"))!=(
            "decopa-eng/Filerion","refs/heads/main","github-hosted"):
        raise SystemExit("Designated disposable public runner only")
    subprocess.run(["git","diff","--quiet",SOURCE,"HEAD","--","app",
                    "settings.gradle.kts","gradle.properties","scripts/build_foundation.py",
                    "scripts/probe_sdk.py","scripts/probe_toolchain.py"],
                   cwd=ROOT,check=True,timeout=30)
    evidence=json.loads((ROOT/"docs/quality/QUALIFICATION-BUILD-52274602448.json").read_text())
    if (evidence["commit"]!=SOURCE or evidence["conclusion"]!="success" or
        evidence["unit_tests"]!={"tests":696,"failures":0,"errors":0,"skipped":0} or
        evidence["permissions"]!=0 or evidence["debug_signature_verified"] is not True):
        raise ValueError("Accepted source evidence mismatch")
    profile=json.loads((ROOT/"docs/research/TOOLCHAIN-SPIKE-PROFILES.json").read_text())
    pin=profile["candidate_profiles"][0]
    if (pin["id"],pin["gradle"],pin["agp"],pin["kotlin"])!=("TC-A","9.5.1","9.3.1","2.4.20"):
        raise ValueError("Baseline pin drift")
    sdk=Path(os.environ["ANDROID_HOME"]).resolve()
    jdk=Path(os.environ["JAVA_HOME_21_X64"]).resolve()
    before=license_fingerprint(sdk)
    def record(root,path):
        item=root/path
        if not item.is_file():
            raise ValueError("Missing tool input: "+path)
        return {"path":path,"bytes":item.stat().st_size,"sha256_observed":digest(item),
                "external_link":not item.resolve().is_relative_to(root)}
    release=properties(jdk/"release")
    version=release.get("JAVA_VERSION","").strip('"')
    if not version.startswith("21."):
        raise ValueError("Unexpected JDK major")
    observed={"jdk_version":version,
        "jdk_runtime_version":release.get("JAVA_RUNTIME_VERSION","").strip('"'),
        "jdk_vendor":release.get("IMPLEMENTOR","").strip('"'),
        "jdk_files":[record(jdk,x) for x in ("release","bin/java","lib/modules","lib/security/cacerts")],
        "sdk_build_tools_revision":properties(sdk/"build-tools/36.0.0/source.properties").get("Pkg.Revision"),
        "sdk_files":[record(sdk,x) for x in ("platforms/android-37.0/android.jar",
            "build-tools/36.0.0/aapt","build-tools/36.0.0/aapt2",
            "build-tools/36.0.0/apksigner","build-tools/36.0.0/lib/apksigner.jar",
            "build-tools/36.0.0/d8","build-tools/36.0.0/lib/d8.jar")]}
    if observed["sdk_build_tools_revision"]!="36.0.0":
        raise ValueError("SDK build tools revision drift")
    print("GRADLE_SECURITY_TOOL_INPUTS "+json.dumps(observed),flush=True)
    with tempfile.TemporaryDirectory(prefix="filerion-gradle-security-") as tmp:
        project=Path(tmp)
        for name in ("settings.gradle.kts","gradle.properties"):
            shutil.copy2(ROOT/name,project/name)
        shutil.copytree(ROOT/"app",project/"app",ignore=shutil.ignore_patterns("build",".gradle"))
        (project/"scripts").mkdir()
        for name in ("probe_sdk.py","probe_toolchain.py"):
            shutil.copy2(ROOT/"scripts"/name,project/"scripts"/name)
        harness=(ROOT/"scripts/build_foundation.py").read_text()
        if harness.count("9.5.1")!=3 or "EXPECTED_UNIT_TESTS = 696" not in harness:
            raise ValueError("Review changed harness before override")
        (project/"scripts/build_foundation.py").write_text(harness.replace("9.5.1",VERSION))
        pin["gradle"]=VERSION
        pin["gradle_bin_sha256_expected"]=SHA
        (project/"docs/research").mkdir(parents=True)
        (project/"docs/research/TOOLCHAIN-SPIKE-PROFILES.json").write_text(json.dumps(profile))
        print("GRADLE_SECURITY_CANDIDATE "+json.dumps({
            "app_source":SOURCE,"gradle":VERSION,"gradle_zip_sha256_expected":SHA,
            "agp":"9.3.1","kotlin":"2.4.20","documented_full_kgp_support":False,
            "toolchain_adoption":False}),flush=True)
        result=subprocess.run(["python3","-B",str(project/"scripts/build_foundation.py")],
            cwd=project,stdin=subprocess.DEVNULL,stdout=subprocess.PIPE,
            stderr=subprocess.STDOUT,text=True,timeout=780)
        print(result.stdout,flush=True)
        if result.returncode:
            raise ValueError("Candidate Foundation harness failed")
        def marker(name):
            rows=[json.loads(x[len(name)+1:]) for x in result.stdout.splitlines()
                  if x.startswith(name+" ")]
            if len(rows)!=1:
                raise ValueError("Missing candidate evidence "+name)
            return rows[0]
        a=marker("FOUNDATION_RESULT")
        b=marker("CONNECT_UI_CANDIDATE")
        n=marker("FOUNDATION_UNIT_TEST_OBSERVED")
        if (a["commit"]!=os.environ["GITHUB_SHA"] or b["commit"]!=a["commit"] or
            a["unit_tests"]!={"tests":696,"failures":0,"errors":0,"skipped":0} or
            n["tests"]!=696 or any(n[k] for k in ("failures","errors","skipped")) or
            a["permissions"]!=0 or not a["debug_signature_verified"] or
            b["package"]!="com.decopa.filerion.connecttest" or
            b["permissions"]!=["android.permission.INTERNET","android.permission.ACCESS_LOCAL_NETWORK"] or
            not b["debug_signature_verified"] or b["lint"]!="passed" or
            any(x["device_runtime"]!="not_run" or x["release"]!="not_run" or
                x["dependency_adoption"] is not False for x in (a,b)) or
            license_fingerprint(sdk)!=before):
            raise ValueError("Candidate boundary drift")
        print("GRADLE_SECURITY_RESULT "+json.dumps({
            "commit":os.environ["GITHUB_SHA"],"app_source":SOURCE,"gradle":VERSION,
            "gradle_zip_sha256_verified":SHA,"agp":"9.3.1","kotlin":"2.4.20",
            "tool_inputs":observed,"foundation":a,"connect_candidate":b,
            "unit_test_reports":n["reports"],"lint":"passed",
            "documented_full_kgp_support":False,"publisher_trust_verified":False,
            "jdk_sdk_advisory_clearance":False,"toolchain_adoption":False,
            "runtime":"not_run","release":"not_run"}),flush=True)

if __name__=="__main__":
    main()
