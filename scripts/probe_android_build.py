#!/usr/bin/env python3
"""Isolated TC-A build spike. No production project, signing or artifact publication."""
import hashlib
import json
import os
import shutil
import struct
import subprocess
import tempfile
import zipfile
from pathlib import Path
from probe_toolchain import fetch, verify_sha
from probe_sdk import license_fingerprint, properties

ROOT = Path(__file__).resolve().parents[1]
FIXTURE = ROOT / "docs/research/experiments/android-build-spike"


def elf_alignment(data):
    if len(data) < 64 or data[:4] != b"\x7fELF" or data[5] != 1:
        raise ValueError("Unsupported ELF header")
    if data[4] == 2:
        offset = struct.unpack_from("<Q", data, 32)[0]
        size, count = struct.unpack_from("<HH", data, 54)
        fmt, align_index = "<IIQQQQQQ", 7
    elif data[4] == 1:
        offset = struct.unpack_from("<I", data, 28)[0]
        size, count = struct.unpack_from("<HH", data, 42)
        fmt, align_index = "<IIIIIIII", 7
    else:
        raise ValueError("Unknown ELF class")
    if size < struct.calcsize(fmt) or count == 0 or offset + size * count > len(data):
        raise ValueError("Invalid ELF program header table")
    loads = [struct.unpack_from(fmt, data, offset + i * size) for i in range(count)]
    alignments = [x[align_index] for x in loads if x[0] == 1]
    if not alignments:
        raise ValueError("No ELF LOAD segment")
    return {"elf_class": data[4], "machine": struct.unpack_from("<H", data, 18)[0],
            "load_alignments": alignments,
            "load_alignment_16k": all(a >= 16384 and a & (a - 1) == 0 for a in alignments)}


def apk_inventory(apk):
    with zipfile.ZipFile(apk) as z:
        names = z.namelist()
        if len(names) != len(set(names)) or "classes.dex" not in names or "AndroidManifest.xml" not in names:
            raise ValueError("Invalid research APK")
        payload = {x.filename: hashlib.sha256(z.read(x)).hexdigest()
                   for x in z.infolist() if not x.is_dir()}
        libraries = []
        for x in z.infolist():
            if x.filename.startswith("lib/") and x.filename.endswith(".so") and not x.is_dir():
                data = z.read(x)
                libraries.append({"entry": x.filename, "bytes": len(data), "sha256": payload[x.filename],
                                  "compression": x.compress_type, **elf_alignment(data)})
    with apk.open("rb") as f:
        digest = hashlib.file_digest(f, "sha256").hexdigest()
    return {"apk": apk.name, "bytes": apk.stat().st_size, "sha256": digest,
            "libraries": libraries, "payload": payload}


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
        if len(outcomes) != 4 or any(outcomes.values()):
            raise SystemExit("Initial research tasks failed")
        releases = list((proj / "build/outputs/apk/release").glob("*.apk"))
        if len(releases) != 1:
            raise SystemExit("Expected one unsigned release APK")
        first = apk_inventory(releases[0])
        alignment = subprocess.run([str(sdk / "build-tools/36.0.0/zipalign"), "-c", "-P", "16", "4", str(releases[0])],
                                   stdin=subprocess.DEVNULL, timeout=60)
        print(json.dumps({"native_inventory": first["libraries"], "zipalign_exit": alignment.returncode}), flush=True)
        meta = proj / "gradle/verification-metadata.xml"
        import xml.etree.ElementTree as ET
        tree = ET.parse(meta)
        observed_hash = hashlib.sha256(meta.read_bytes()).hexdigest()
        components = [e for e in tree.iter() if e.tag.rsplit("}", 1)[-1] == "component"]
        print(json.dumps({"verification_metadata_sha256_observed": observed_hash,
                          "component_count": len(components), "independently_trusted": False}), flush=True)
        # Record complete checksum inventory from the generated XML, not an admission ledger.
        for c in components:
            items = []
            for a in c:
                if a.tag.rsplit("}", 1)[-1] == "artifact":
                    items.append({"name": a.get("name"), "sha256": [x.get("value") for x in a if x.tag.rsplit("}", 1)[-1] == "sha256"]})
            print("OBSERVED_COMPONENT " + json.dumps({"group": c.get("group"), "name": c.get("name"), "version": c.get("version"), "artifacts": items}), flush=True)
        replay = subprocess.run(cmd + ["--offline", "--dependency-verification", "strict",
                                        "--no-build-cache", "clean", "assembleRelease"],
                                env=env, stdin=subprocess.DEVNULL, timeout=480)
        print(json.dumps({"offline_strict_replay_exit": replay.returncode}), flush=True)
        if replay.returncode:
            raise SystemExit("Offline strict replay failed")
        second = apk_inventory(releases[0])
        changed = sorted(k for k in first["payload"].keys() | second["payload"].keys()
                         if first["payload"].get(k) != second["payload"].get(k))
        unchanged_metadata = hashlib.sha256(meta.read_bytes()).hexdigest() == observed_hash
        print(json.dumps({"release_first": first["sha256"], "release_replay": second["sha256"],
                          "byte_identical": first["sha256"] == second["sha256"],
                          "payload_changed_entries": changed, "metadata_unchanged": unchanged_metadata,
                          "same_environment_only": True}), flush=True)
        mapping = proj / "build/outputs/mapping/release/mapping.txt"
        if not unchanged_metadata or alignment.returncode or any(not x["load_alignment_16k"] for x in first["libraries"]):
            raise SystemExit("Static alignment or metadata integrity failed")
        print(json.dumps({"tasks": outcomes, "r8_mapping_present": mapping.is_file(),
                          "product_build": "not_run", "runtime": "not_run",
                          "dependency_adoption": False}), flush=True)
        if license_fingerprint(sdk) != before:
            raise SystemExit("SDK license state unexpectedly changed")
        if len(outcomes) != 4 or any(outcomes.values()) or not mapping.is_file():
            raise SystemExit(1)


if __name__ == "__main__":
    main()
