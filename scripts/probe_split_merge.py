#!/usr/bin/env python3
"""Exact isolated split/merge source probe; no candidate integration or APK."""
import hashlib
import json
import os
import shutil
import subprocess
import tempfile
from pathlib import Path
from junit_evidence import collect
from probe_toolchain import fetch, verify_sha
from probe_sdk import properties, license_fingerprint

ROOT = Path(__file__).resolve().parents[1]
SOURCE = "a9e3cba6d19a33229d2d6c627c22cb8823041bf7"
BLOBS = {
    "app/src/main/java/com/decopa/filerion/core/SplitMerge.kt": "6c43bd6e2549eb03566a10566a005bc6cbbab0df",
    "app/src/test/java/com/decopa/filerion/core/SplitMergeTest.kt": "85e00fa4ead44c57ba72d932f956ee74accb9d69",
}
METHODS = {
    "exactRoundTripIncludesEmptyAndUnevenFinalPart",
    "rejectsManifestSyntaxOrderAndBudgetBeforeOpeningStages",
    "rejectsCorruptionTruncationExcessReadbackAndCancellation",
}
def main():
    if (os.environ.get("GITHUB_REPOSITORY"), os.environ.get("GITHUB_REF"),
        os.environ.get("RUNNER_ENVIRONMENT")) != ("decopa-eng/Filerion","refs/heads/main","github-hosted"):
        raise SystemExit("Designated disposable public runner only")
    profile = json.loads((ROOT/"docs/research/TOOLCHAIN-SPIKE-PROFILES.json").read_text())
    p = profile["candidate_profiles"][0]
    security = json.loads((ROOT/"docs/quality/GRADLE-SECURITY-52285672861.json").read_text())
    graph = json.loads((ROOT/"docs/quality/PATCHED-GRADLE-GRAPH-52287893680.json").read_text())
    version = "9.9.4"
    checksum = "b2e9488498a2495d12f499d55c9a16fc48b1961ef051d384e13276e333de9f9b"
    if ((p["id"],p["gradle"],p["agp"],p["kotlin"]) != ("TC-A","9.5.1","9.3.1","2.4.20")
        or security["conclusion"] != "success" or security["gradle"] != version
        or security["gradle_zip_sha256_verified"] != checksum
        or security["agp"] != p["agp"] or security["kotlin"] != p["kotlin"]
        or graph["conclusion"] != "success" or graph["gradle"] != version
        or graph["app_source"] != security["app_source"]
        or not graph["runtime_graph_and_artifacts_equal"] or graph["matched_coordinates"] != 0):
        raise ValueError("Missing development toolchain evidence")
    sdk = Path(os.environ["ANDROID_HOME"])
    jar = sdk/"platforms/android-37.0/android.jar"
    if properties(jar.parent/"source.properties").get("Pkg.Revision") != "2":
        raise ValueError("SDK revision")
    verify_sha(jar,profile["observed_sdk_smoke"]["android_jar_sha256_observed"])
    before = license_fingerprint(sdk)
    subprocess.run(["git","-c","credential.helper=","fetch","--no-tags","--depth=1",
                    "https://github.com/decopa-eng/Filerion.git",SOURCE],cwd=ROOT,check=True,timeout=90,
                   env={**os.environ,"GIT_TERMINAL_PROMPT":"0"})
    if subprocess.check_output(["git","rev-parse","FETCH_HEAD"],cwd=ROOT,text=True).strip() != SOURCE:
        raise ValueError("Candidate commit mismatch")
    with tempfile.TemporaryDirectory(prefix="filerion-split-probe-") as tmp:
        work = Path(tmp)
        proj = work/"project"
        proj.mkdir()
        for name in ("settings.gradle.kts","gradle.properties"):
            shutil.copy2(ROOT/name,proj/name)
        shutil.copytree(ROOT/"app",proj/"app",ignore=shutil.ignore_patterns("build",".gradle"))
        for path,blob in BLOBS.items():
            data = subprocess.check_output(["git","show",SOURCE+":"+path],cwd=ROOT,timeout=20)
            actual = hashlib.sha1(b"blob "+str(len(data)).encode("ascii")+b"\x00"+data).hexdigest()
            if actual != blob or len(data)>32768 or (proj/path).exists():
                raise ValueError("Unexpected candidate blob or path collision")
            (proj/path).write_bytes(data)
        java = os.environ["JAVA_HOME_21_X64"]
        env = {**os.environ,"JAVA_HOME":java,"PATH":java+"/bin:"+os.environ["PATH"],
               "GRADLE_USER_HOME":str(work/"gradle-home")}
        dist = work/"gradle.zip"
        fetch(f"https://services.gradle.org/distributions/gradle-{version}-bin.zip",dist,250_000_000,180)
        verify_sha(dist,checksum)
        subprocess.run(["unzip","-q",str(dist),"-d",str(work)],check=True,timeout=60)
        cmd = [str(work/f"gradle-{version}/bin/gradle"),"--no-daemon","--console=plain","--stacktrace",
               "--project-dir",str(proj),"--write-verification-metadata","sha256",
               ":app:testDebugUnitTest","--tests","com.decopa.filerion.core.SplitMergeTest"]
        subprocess.run(cmd,env=env,stdin=subprocess.DEVNULL,check=True,timeout=720)
        reports = list((proj/"app/build/test-results/testDebugUnitTest").glob("TEST-*.xml"))
        totals,cases = collect(reports)
        if (len(reports)!=1 or totals!={"tests":3,"failures":0,"errors":0,"skipped":0}
            or len(cases)!=3 or {c["method"] for c in cases}!=METHODS
            or any(c["class"]!="com.decopa.filerion.core.SplitMergeTest" or c["status"]!="passed" for c in cases)):
            raise ValueError("Missing exact targeted tests")
    if license_fingerprint(sdk)!=before:
        raise ValueError("SDK license state changed")
    print("SPLIT_MERGE_PROBE_RESULT "+json.dumps({"commit":os.environ["GITHUB_SHA"],
        "candidate":SOURCE,"blobs":BLOBS,"run_id":os.environ["GITHUB_RUN_ID"],
        "gradle":version,"kotlin":p["kotlin"],"tests":totals,"cases":cases,
        "scope":"isolated targeted host class only","integration":"not_run",
        "android_runtime":"not_run","release":"not_run","dependency_adoption":False}),flush=True)

if __name__=="__main__":
    main()
