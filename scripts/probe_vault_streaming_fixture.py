#!/usr/bin/env python3
"""Run the exact Android Tink JAR closure on disposable JVM synthetic data only."""
import json
import os
import subprocess
import tempfile
import time
from pathlib import Path

from probe_connect_candidate import fetch, sha, LIMIT

ROOT = Path(__file__).resolve().parents[1]
EVIDENCE = ROOT / "docs/quality/VAULT-TINK-GRAPH-52221546696.json"
EXPECTED = {
    "androidx.annotation:annotation-jvm:1.8.2",
    "com.google.code.findbugs:jsr305:3.0.2",
    "com.google.code.gson:gson:2.13.2",
    "com.google.crypto.tink:tink-android:1.24.0",
    "com.google.errorprone:error_prone_annotations:2.41.0",
}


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
    with tempfile.TemporaryDirectory(prefix="filerion-vault-stream-") as temp:
        work = Path(temp)
        jars = []
        deadline = time.monotonic()+180
        for i, row in enumerate(rows):
            path = work / (str(i)+".jar")
            if row["packaging"] != "jar":
                raise ValueError("Unexpected artifact type")
            raw = fetch(row["origin"]+".jar", path, LIMIT, deadline)
            if (len(raw), sha(raw)) != (row["bytes"], row["sha256"]):
                raise ValueError("Artifact identity mismatch")
            jars.append(path)
        java = Path(os.environ["JAVA_HOME_21_X64"]) / "bin"
        cp = os.pathsep.join(map(str, jars))
        classes = work / "classes"
        classes.mkdir()
        # Do not execute annotation processors. No credentials or inherited Java options.
        env = {"PATH": str(java)+":/usr/bin:/bin", "HOME": str(work), "LANG": "C.UTF-8"}
        subprocess.run([str(java/"javac"), "-proc:none", "-cp", cp, "-d", str(classes),
            str(ROOT/"docs/quality/probes/VaultStreamingProbe.java")],
            check=True, timeout=45, env=env, cwd=work)
        profiles = []
        for segment in (4096, 1048576):
            folder = work / str(segment)
            folder.mkdir()
            rss = folder / "rss.txt"
            p = subprocess.run(["/usr/bin/time", "-f", "%M", "-o", str(rss),
                str(java/"java"), "-Xms16m", "-Xmx32m", "-cp", str(classes)+os.pathsep+cp,
                "VaultStreamingProbe", str(segment), str(folder)], cwd=folder,
                env=env, capture_output=True, text=True, timeout=120)
            if p.returncode:
                print(p.stdout[-4000:], p.stderr[-4000:], flush=True)
                raise ValueError("Streaming fixture failed")
            lines = [line for line in p.stdout.splitlines() if line.startswith("VAULT_STREAM_PROFILE ")]
            if len(lines) != 1:
                raise ValueError("Missing profile")
            row = json.loads(lines[0].split(" ", 1)[1])
            if (row["segment_bytes"] != segment or row["plaintext_bytes"] != 64*1024*1024
                or row["checks"] != 11 or not 0 < row["max_java_heap_bytes"] <= 32*1024*1024):
                raise ValueError("Profile evidence mismatch")
            row["host_peak_rss_kib"] = int(rss.read_text().strip())
            profiles.append(row)
            print("VAULT_STREAM_PROFILE_RESULT "+json.dumps(row), flush=True)
    print("VAULT_STREAM_RESULT "+json.dumps({
        "commit": os.environ["GITHUB_SHA"], "profiles": profiles, "checks": 22,
        "exact_android_artifacts": 5, "android_runtime": "not_run",
        "production_adoption": False, "publisher_trust_verified": False,
        "license_clearance": False}), flush=True)


if __name__ == "__main__":
    main()
