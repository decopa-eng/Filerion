#!/usr/bin/env python3
"""Disposable hosted SDK feasibility; never accept a new license."""
import hashlib
import json
import os
import re
import subprocess
import tempfile
import zipfile
from pathlib import Path

PACKAGE = "platforms;android-37.0"


def properties(path):
    return dict(tuple(x.strip() for x in line.split("=", 1)) for line in path.read_text().splitlines()
                if "=" in line and not line.startswith("#"))


def license_fingerprint(root):
    directory = root / "licenses"
    if not directory.is_dir():
        return {}
    return {p.name: hashlib.sha256(p.read_bytes()).hexdigest()
            for p in sorted(directory.iterdir()) if p.is_file()}


def stable_rows(output):
    rows = []
    section = ""
    for line in output.splitlines():
        stripped = line.strip()
        if stripped in ("Installed packages:", "Available Packages:", "Available Updates:"):
            section = stripped
        cells = [x.strip() for x in line.split("|")]
        if section in ("Installed packages:", "Available Packages:") and len(cells) >= 3:
            if cells[0].startswith("platforms;android-37") or cells[0].startswith("build-tools;37."):
                rows.append({"section": section, "path": cells[0], "version": cells[1],
                             "description": cells[2], "location": cells[3] if len(cells) >= 4 else None})
    return rows


def invoke(manager, root, args, timeout):
    # No input accepted from CI: do not pass yes, --licenses or license text.
    return subprocess.run([str(manager), "--sdk_root=" + str(root), *args],
                          stdin=subprocess.DEVNULL, stdout=subprocess.PIPE,
                          stderr=subprocess.STDOUT, text=True, timeout=timeout,
                          env={**os.environ, "LC_ALL": "C", "LANG": "C"})


def main():
    if os.environ.get("GITHUB_REPOSITORY") != "decopa-eng/Filerion" or os.environ.get("GITHUB_REF") != "refs/heads/main" or os.environ.get("RUNNER_ENVIRONMENT") != "github-hosted":
        raise SystemExit("Only the designated disposable hosted main runner is allowed")
    raw = os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT")
    if not raw:
        raise SystemExit("SDK root unavailable")
    root = Path(raw).resolve()
    manager = root / "cmdline-tools/latest/bin/sdkmanager"
    if not manager.is_file():
        raise SystemExit("Runner SDK manager missing")
    # Check parser against the decimal package and avoid matching preview/minor alternatives.
    fixture = "Installed packages:\nplatforms;android-37.0 | 2 | Android SDK Platform 37.0 | platforms/android-37.0\nAvailable Packages:\nplatforms;android-37.1 | 1 | Android SDK Platform 37.1\nplatforms;android-37 | 1 | Legacy name\n"
    assert [x["path"] for x in stable_rows(fixture)] == [PACKAGE, "platforms;android-37.1", "platforms;android-37"]
    before = license_fingerprint(root)
    print(json.dumps({"sdkmanager": str(manager.relative_to(root)),
                      "existing_license_files_count": len(before)}), flush=True)
    result = invoke(manager, root, ["--list", "--channel=0"], 120)
    rows = stable_rows(result.stdout)
    print(json.dumps({"stable_package_rows": rows, "list_exit": result.returncode}), flush=True)
    if result.returncode:
        print(result.stdout[-3000:], flush=True)
        raise SystemExit("SDK list failed")
    platform = root / "platforms/android-37.0"
    if not (platform / "android.jar").is_file():
        if not any(x["path"] == PACKAGE and x["section"] == "Available Packages:" for x in rows):
            raise SystemExit("Exact stable platform not listed")
        if not before:
            raise SystemExit("No existing SDK license state; installation not attempted")
        # SDK manager itself enforces the required accepted license. EOF denies new terms.
        result = invoke(manager, root, ["--install", PACKAGE, "--channel=0"], 240)
        print(result.stdout[-5000:], flush=True)
        if license_fingerprint(root) != before:
            raise SystemExit("License state changed unexpectedly; reject result")
        if result.returncode:
            raise SystemExit("SDK install blocked or failed; no license acceptance supplied")
    if license_fingerprint(root) != before:
        raise SystemExit("License state changed unexpectedly")
    props = properties(platform / "source.properties")
    import xml.etree.ElementTree as ET
    package = ET.parse(platform / "package.xml").getroot()
    paths = [x.get("path") for x in package.iter() if x.tag.rsplit("}", 1)[-1] == "localPackage"]
    if paths != [PACKAGE]:
        raise SystemExit("Exact installed package identity not confirmed")
    details = {x.tag.rsplit("}", 1)[-1]: (x.text or "").strip()
               for x in package.iter()
               if x.tag.rsplit("}", 1)[-1] in ("api-level", "minor-api-level", "codename")}
    selected_props = {k: v for k, v in props.items()
                      if k.startswith("AndroidVersion.") or k == "Pkg.Revision"}
    print(json.dumps({"sdk_properties": selected_props, "package_api_metadata": details}), flush=True)
    jar = platform / "android.jar"
    # SDK 37 introduced decimal major/minor package identifiers. Reconcile metadata,
    # never use a directory alias, beta or different minor version to pass the check.
    api = props.get("AndroidVersion.ApiLevel", details.get("api-level", ""))
    minor = props.get("AndroidVersion.MinorApiLevel", details.get("minor-api-level", "0"))
    if not jar.is_file() or api not in ("37", "37.0") or minor != "0":
        raise SystemExit("Installed package API metadata is inconsistent with 37.0")
    if details.get("api-level", "37") not in ("37", "37.0") or details.get("minor-api-level", "0") != "0":
        raise SystemExit("Package XML API metadata is inconsistent")
    # Some platform packages retain the development codename. Record, do not
    # equate that property alone with a preview; require exact installed and
    # available non-preview package id and revision in manager listing.
    installed = [x for x in rows if x["path"] == PACKAGE and x["section"] == "Installed packages:"]
    available = [x for x in rows if x["path"] == PACKAGE and x["section"] == "Available Packages:"]
    if len(installed) != 1 or len(available) != 1 or installed[0]["version"] != props.get("Pkg.Revision") or available[0]["version"] != installed[0]["version"]:
        raise SystemExit("SDK package revision/list metadata not confirmed")
    with zipfile.ZipFile(jar) as archive:
        if "android/app/Activity.class" not in archive.namelist():
            raise SystemExit("SDK jar missing Android API stub")
    with jar.open("rb") as stream:
        sha = hashlib.file_digest(stream, "sha256").hexdigest()
    print(json.dumps({"sdk_platform": PACKAGE, "revision": props.get("Pkg.Revision"),
                      "api": api, "minor_api": minor, "codename_observed": props.get("AndroidVersion.CodeName"), "android_jar_sha256_observed": sha,
                      "android_jar_bytes": jar.stat().st_size,
                      "license_state_unchanged": True,
                      "build_tools_36_present": (root / "build-tools/36.0.0/aapt2").is_file(),
                      "product_build": "not_run", "dependency_adoption": False}), flush=True)
    java = Path(os.environ["JAVA_HOME_21_X64"]) / "bin/javac"
    d8 = root / "build-tools/36.0.0/d8"
    with tempfile.TemporaryDirectory(prefix="filerion-sdk-smoke-") as tmp:
        work = Path(tmp)
        source = work / "Probe.java"
        source.write_text("package research; public final class Probe { public static int api() { return android.os.Build.VERSION.SDK_INT; } }\n")
        classes = work / "classes"
        classes.mkdir()
        subprocess.run([str(java), "--release", "17", "-classpath", str(jar), "-d", str(classes), str(source)], check=True, timeout=30)
        compiled = classes / "research/Probe.class"
        if compiled.read_bytes()[:4] != b"\xca\xfe\xba\xbe":
            raise SystemExit("Expected class file missing")
        output = work / "dex"
        output.mkdir()
        subprocess.run([str(d8), "--lib", str(jar), "--min-api", "29", "--output", str(output), str(compiled)], check=True, timeout=60)
        dex = output / "classes.dex"
        if not dex.read_bytes().startswith(b"dex\n"):
            raise SystemExit("Expected DEX output missing")
        print(json.dumps({"sdk_java17_compile": "passed", "d8_min_api29": "passed", "dex_bytes": dex.stat().st_size, "product_build": "not_run", "agp_build": "not_run", "runtime": "not_run"}), flush=True)


if __name__ == "__main__":
    main()
