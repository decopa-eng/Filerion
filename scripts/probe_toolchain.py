#!/usr/bin/env python3
"""TC-A isolated artifact and environment preflight. No product build or adoption."""
import hashlib
import json
import os
import re
import subprocess
import tempfile
import xml.etree.ElementTree as ET
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]


def run(args, **kw):
    return subprocess.run([str(x) for x in args], check=True, **kw)


def digest(path):
    with path.open("rb") as stream:
        return hashlib.file_digest(stream, "sha256").hexdigest()


def fetch(url, path, limit, timeout):
    # Fixed official URLs; no authentication, no plaintext or non-HTTPS redirects.
    run(["curl", "--fail", "--silent", "--show-error", "--location",
         "--proto", "=https", "--proto-redir", "=https", "--max-redirs", "5",
         "--connect-timeout", "15", "--max-time", str(timeout),
         "--max-filesize", str(limit), "--output", path, url], timeout=timeout + 5)
    if not 0 < path.stat().st_size <= limit:
        raise ValueError("invalid download size")


def verify_sha(path, expected):
    if not re.fullmatch(r"[0-9a-f]{64}", expected) or digest(path) != expected:
        raise ValueError(f"checksum mismatch: {path.name}")
    return expected


def pom(base, group, artifact, version, directory):
    path = directory / (artifact + "-" + version + ".pom")
    url = f"{base}/{group.replace('.', '/')}/{artifact}/{version}/{path.name}"
    fetch(url, path, 2_000_000, 45)
    root = ET.parse(path).getroot()
    ns = "{http://maven.apache.org/POM/4.0.0}"
    actual = (
        root.findtext(ns + "groupId") or root.findtext(ns + "parent/" + ns + "groupId"),
        root.findtext(ns + "artifactId"),
        root.findtext(ns + "version") or root.findtext(ns + "parent/" + ns + "version"),
    )
    if actual != (group, artifact, version):
        raise ValueError(f"POM coordinate mismatch: {actual}")
    return {"coordinate": ":".join(actual), "sha256_observed": digest(path),
            "bytes": path.stat().st_size, "origin": url,
            "trusted_artifact_verified": False}


def main():
    data = json.loads((ROOT / "docs/research/TOOLCHAIN-SPIKE-PROFILES.json").read_text())
    p = next(x for x in data["candidate_profiles"] if x["id"] == "TC-A")
    if (p["agp"], p["gradle"], p["kotlin"], p["compose_compiler"], p["compose_bom"],
            p["ksp_if_needed"], p["compile_sdk"], p["build_tools"], p["gradle_runtime_jdk_major"]) != (
            "9.3.1", "9.5.1", "2.4.20", "2.4.20", "2026.09.00", "2.3.15", 37, "36.0.0", 21):
        raise ValueError("review changed TC-A pins before running")
    sdk = os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT")
    java = os.environ.get("JAVA_HOME_21_X64")
    sdk_platform = bool(sdk and (Path(sdk) / "platforms/android-37.0/android.jar").is_file())
    sdk_build_tools = bool(sdk and (Path(sdk) / "build-tools/36.0.0/aapt2").is_file())
    print(json.dumps({"sdk_platform_37_0_present": sdk_platform,
                      "sdk_build_tools_36_present": sdk_build_tools,
                      "jdk21_path_present": bool(java and (Path(java) / "bin/java").is_file())}), flush=True)
    failures = []
    if not sdk_platform:
        failures.append("compile SDK package android-37.0 not found")
    if not sdk_build_tools:
        failures.append("SDK Build Tools 36.0.0 not installed")
    with tempfile.TemporaryDirectory(prefix="filerion-tca-") as temp:
        work = Path(temp)
        google = "https://dl.google.com/dl/android/maven2"
        central = "https://repo.maven.apache.org/maven2"
        candidates = [
            (google, "com.android.tools.build", "gradle", p["agp"]),
            (central, "org.jetbrains.kotlin", "kotlin-gradle-plugin", p["kotlin"]),
            (central, "org.jetbrains.kotlin", "compose-compiler-gradle-plugin", p["compose_compiler"]),
            (google, "androidx.compose", "compose-bom", p["compose_bom"]),
            (central, "com.google.devtools.ksp", "symbol-processing-gradle-plugin", p["ksp_if_needed"]),
        ]
        for base, group, artifact, version in candidates:
            try:
                print(json.dumps(pom(base, group, artifact, version, work)), flush=True)
            except (OSError, ValueError, subprocess.SubprocessError, ET.ParseError) as exc:
                failures.append(f"POM {group}:{artifact}:{version}: {exc}")
        try:
            if not java or not (Path(java) / "bin/java").is_file():
                raise ValueError("JDK 21 unavailable")
            env = {**os.environ, "JAVA_HOME": java,
                   "PATH": str(Path(java) / "bin") + os.pathsep + os.environ["PATH"],
                   "GRADLE_USER_HOME": str(work / "gradle-home")}
            run([Path(java) / "bin/java", "-version"], env=env, timeout=20)
            dist = work / "gradle-9.5.1-bin.zip"
            # The expected value is pinned in the research register, not derived from this download.
            fetch("https://services.gradle.org/distributions/gradle-9.5.1-bin.zip", dist, 250_000_000, 180)
            print("Gradle ZIP verified SHA-256:", verify_sha(dist, p["gradle_bin_sha256_expected"]), flush=True)
            run(["unzip", "-q", dist, "-d", work], timeout=60)
            gradle = work / "gradle-9.5.1/bin/gradle"
            run([gradle, "--version"], env=env, timeout=45)
            empty = work / "empty"
            empty.mkdir()
            (empty / "settings.gradle").write_text("rootProject.name = 'filerion-preflight'\n")
            run([gradle, "--offline", "--no-daemon", "--project-dir", empty,
                 "wrapper", "--gradle-version", "9.5.1", "--distribution-type", "bin"],
                env=env, timeout=90)
            wrapper = empty / "gradle/wrapper/gradle-wrapper.jar"
            print("Generated Wrapper JAR verified SHA-256:", verify_sha(wrapper, p["wrapper_jar_sha256_expected"]), flush=True)
        except (OSError, ValueError, subprocess.SubprocessError) as exc:
            failures.append(f"Gradle/JDK preflight: {exc}")
    print(json.dumps({"failures": failures, "product_build": "not_run",
                      "dependency_adoption": False,
                      "metadata_only_not_binary_clearance": True}), flush=True)
    if failures:
        raise SystemExit(1)


if __name__ == "__main__":
    main()
