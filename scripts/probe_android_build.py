#!/usr/bin/env python3
"""Isolated TC-A build spike. No production project, signing or artifact publication."""
import hashlib
import json
import os
import shutil
import subprocess
import tempfile
import zipfile
from pathlib import Path
from probe_toolchain import fetch, verify_sha
from probe_sdk import license_fingerprint, properties

ROOT = Path(__file__).resolve().parents[1]
FIXTURE = ROOT / "docs/research/experiments/android-build-spike"


def main():
    if (os.environ.get("GITHUB_REPOSITORY"), os.environ.get("GITHUB_REF"),
            os.environ.get("RUNNER_ENVIRONMENT")) != ("decopa-eng/Filerion", "refs/heads/main", "github-hosted"):
        raise SystemExit("Designated disposable runner only")
    profiles = json.loads((ROOT / "docs/research/TOOLCHAIN-SPIKE-PROFILES.json").read_text())
    p = profiles["candidate_profiles"][0]
    if (p["id"], p["agp"], p["gradle"], p["kotlin"], p["compose_compiler"], p["compose_bom"], p["compile_sdk_package"]) != (
            "TC-A", "9.3.1", "9.5.1", "2.4.20", "2.4.20", "2026.09.00", "platforms;android-37.0"):
        raise SystemExit("Review changed profile before executing")
    sdk = Path(os.environ["ANDROID_HOME"])
    jar = sdk / "platforms/android-37.0/android.jar"
    props = properties(jar.parent / "source.properties")
    with jar.open("rb") as f:
        actual = hashlib.file_digest(f, "sha256").hexdigest()
    if props.get("Pkg.Revision") != "2" or actual != profiles["observed_sdk_smoke"]["android_jar_sha256_observed"]:
        raise SystemExit("SDK differs from reviewed runner observation")
    before = license_fingerprint(sdk)
    with tempfile.TemporaryDirectory(prefix="filerion-build-spike-") as td:
        work = Path(td)
        proj = work / "project"
        shutil.copytree(FIXTURE, proj)
        java = os.environ["JAVA_HOME_21_X64"]
        env = {**os.environ, "JAVA_HOME": java, "PATH": java + "/bin:" + os.environ["PATH"],
               "GRADLE_USER_HOME": str(work / "gradle-home")}
        dist = work / "gradle.zip"
        fetch("https://services.gradle.org/distributions/gradle-9.5.1-bin.zip", dist, 250_000_000, 180)
        verify_sha(dist, p["gradle_bin_sha256_expected"])
        subprocess.run(["unzip", "-q", str(dist), "-d", str(work)], check=True, timeout=60)
        gradle = work / "gradle-9.5.1/bin/gradle"
        # First-use public repository dependencies are research-only, not trusted
        # production inputs. Capture observed hashes; review independently before admission.
        cmd = [str(gradle), "--no-daemon", "--console=plain", "--stacktrace", "--project-dir", str(proj)]
        outcomes = {}
        for task in ("reportProbeVersions", "assembleDebug", "lintDebug", "assembleRelease"):
            run = subprocess.run(cmd + ["--write-verification-metadata", "sha256", task],
                                 env=env, stdin=subprocess.DEVNULL, timeout=480)
            outcomes[task] = run.returncode
            print(json.dumps({"task": task, "exit": run.returncode}), flush=True)
            if run.returncode:
                break
        for apk in sorted((proj / "build/outputs/apk").rglob("*.apk")):
            with zipfile.ZipFile(apk) as z:
                names = z.namelist()
                assert "AndroidManifest.xml" in names and "classes.dex" in names
            with apk.open("rb") as f:
                digest = hashlib.file_digest(f, "sha256").hexdigest()
            print(json.dumps({"research_apk": apk.name, "bytes": apk.stat().st_size,
                              "sha256_observed": digest, "native_entries": sum(n.startswith("lib/") for n in names)}), flush=True)
        mapping = proj / "build/outputs/mapping/release/mapping.txt"
        meta = proj / "gradle/verification-metadata.xml"
        if meta.is_file():
            import xml.etree.ElementTree as ET
            tree = ET.parse(meta)
            print(json.dumps({"verification_metadata_observed": True,
                              "component_count": sum(e.tag.endswith("}component") for e in tree.iter()),
                              "independently_trusted": False}), flush=True)
        print(json.dumps({"tasks": outcomes, "r8_mapping_present": mapping.is_file(),
                          "product_build": "not_run", "runtime": "not_run",
                          "dependency_adoption": False}), flush=True)
        if license_fingerprint(sdk) != before:
            raise SystemExit("SDK license state unexpectedly changed")
        if len(outcomes) != 4 or any(outcomes.values()) or not mapping.is_file():
            raise SystemExit(1)


if __name__ == "__main__":
    main()
