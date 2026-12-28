#!/usr/bin/env python3
"""Compile and test isolated Tink adapter against actual Android app core.
No production dependency, APK, install, release, or real user data.
"""
import json
import os
import shutil
import subprocess
import tempfile
import time
import xml.etree.ElementTree as ET
from pathlib import Path

from probe_toolchain import fetch as fetch_toolchain, verify_sha
from probe_sdk import properties, license_fingerprint
from probe_connect_candidate import fetch, sha, LIMIT
from probe_vault_streaming_fixture import EVIDENCE, EXPECTED

ROOT = Path(__file__).resolve().parents[1]
PROBES = ROOT / "docs/quality/probes"
TEST = "com.decopa.filerion.core.TinkVaultBackupCandidateTest"


def run(cmd, **kwargs):
    return subprocess.run(cmd, check=True, stdin=subprocess.DEVNULL,
                          timeout=kwargs.pop("timeout", 420), **kwargs)


def main():
    if (os.environ.get("GITHUB_REPOSITORY"), os.environ.get("GITHUB_REF"),
        os.environ.get("RUNNER_ENVIRONMENT")) != (
            "decopa-eng/Filerion", "refs/heads/main", "github-hosted"):
        raise SystemExit("Designated disposable public runner only")
    evidence = json.loads(EVIDENCE.read_text())
    rows = evidence["records"]
    if (evidence["conclusion"] != "success" or evidence["commit"] != "3996cd59ebc56ab7d3c32dbb80fe6e8d88c4ea73"
        or len(rows) != len(EXPECTED) or {r["coordinate"] for r in rows} != EXPECTED
        or evidence["matched_coordinates"] != 0):
        raise ValueError("Missing exact graph evidence")
    profile = json.loads((ROOT / "docs/research/TOOLCHAIN-SPIKE-PROFILES.json").read_text())
    p = profile["candidate_profiles"][0]
    if (p["id"],p["gradle"],p["agp"],p["kotlin"]) != ("TC-A","9.5.1","9.3.1","2.4.20"):
        raise ValueError("Toolchain drift")
    sdk = Path(os.environ["ANDROID_HOME"])
    android_jar = sdk / "platforms/android-37.0/android.jar"
    if properties(android_jar.parent / "source.properties").get("Pkg.Revision") != "2":
        raise ValueError("SDK revision drift")
    verify_sha(android_jar, profile["observed_sdk_smoke"]["android_jar_sha256_observed"])
    before = license_fingerprint(sdk)
    with tempfile.TemporaryDirectory(prefix="filerion-vault-adapter-") as tmp:
        work = Path(tmp)
        proj = work / "project"
        proj.mkdir()
        for name in ("settings.gradle.kts","gradle.properties"):
            shutil.copy2(ROOT/name, proj/name)
        shutil.copytree(ROOT/"app",proj/"app",ignore=shutil.ignore_patterns("build",".gradle"))
        app = proj/"app"
        libs = app/"candidate-libs"
        libs.mkdir()
        manifest = ET.parse(app/"src/main/AndroidManifest.xml").getroot()
        if any(x.tag.startswith("uses-permission") for x in manifest):
            raise ValueError("Baseline permission drift")
        jar_paths = []
        hashes = {}
        deadline = time.monotonic()+180
        for i, row in enumerate(rows):
            if row["packaging"] != "jar":
                raise ValueError("Unexpected artifact type")
            path = libs/(str(i)+".jar")
            raw = fetch(row["origin"]+".jar",path,LIMIT,deadline)
            if (len(raw),sha(raw)) != (row["bytes"],row["sha256"]):
                raise ValueError("Artifact identity mismatch")
            hashes[row["coordinate"]] = sha(raw)
            jar_paths.append("candidate-libs/"+path.name)
        src = app/"src/main/java/com/decopa/filerion/core"
        shutil.copy2(PROBES/"TinkVaultObjectCipherCandidate.kt",src/"TinkVaultObjectCipherCandidate.kt")
        tests = app/"src/test/java/com/decopa/filerion/core"
        shutil.copy2(PROBES/"TinkVaultBackupCandidateTest.kt",tests/"TinkVaultBackupCandidateTest.kt")
        build = app/"build.gradle.kts"
        original = build.read_text()
        old_id = 'applicationId = "com.decopa.filerion"'
        if original.count(old_id) != 1:
            raise ValueError("Application ID drift")
        build.write_text(original.replace(old_id,'applicationId = "com.decopa.filerion.vaultcandidate"')+
            '\ndependencies { add("implementation", files('+', '.join(json.dumps(p) for p in jar_paths)+')) }\n')
        java = os.environ["JAVA_HOME_21_X64"]
        env = {**os.environ,"JAVA_HOME":java,"PATH":java+"/bin:"+os.environ["PATH"],
               "GRADLE_USER_HOME":str(work/"gradle-home")}
        dist = work/"gradle.zip"
        fetch_toolchain("https://services.gradle.org/distributions/gradle-9.5.1-bin.zip",dist,250_000_000,180)
        verify_sha(dist,p["gradle_bin_sha256_expected"])
        run(["unzip","-q",str(dist),"-d",str(work)],timeout=60)
        cmd = [str(work/"gradle-9.5.1/bin/gradle"),"--no-daemon","--console=plain",
               "--stacktrace","--project-dir",str(proj),"--no-configuration-cache"]
        run(cmd+[":app:testDebugUnitTest","--tests",TEST],env=env)
        reports = list((app/"build/test-results/testDebugUnitTest").glob("TEST-*.xml"))
        if len(reports) != 1:
            raise ValueError("Unexpected test report inventory")
        root = ET.parse(reports[0]).getroot()
        observed = {k:int(root.attrib.get(k,"0")) for k in ("tests","failures","errors","skipped")}
        if root.attrib.get("name") != TEST or observed != {
                "tests":3,"failures":0,"errors":0,"skipped":0}:
            raise ValueError("Candidate test mismatch")
        if list((app/"build/outputs").rglob("*.apk")):
            raise ValueError("Unexpected APK output")
        if license_fingerprint(sdk)!=before:
            raise ValueError("SDK license state changed")
        print("VAULT_BACKUP_INTEGRATION_RESULT "+json.dumps({
            "commit":os.environ["GITHUB_SHA"],"jar_sha256":hashes,
            "test_class":TEST,**observed,"segment_bytes":4096,
            "configuration":"StreamingAeadConfig2026","legacy_interop":"passed",
            "android_compile":"passed","apk":"not_built","android_runtime":"not_run",
            "dependency_adoption":False,"license_clearance":False,
            "publisher_trust_verified":False
        }),flush=True)


if __name__ == "__main__":
    main()
