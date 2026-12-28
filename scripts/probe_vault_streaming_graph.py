#!/usr/bin/env python3
"""Resolve exact Android Tink runtime graph and observe source/notice leads.
Disposable public runner only. No candidate execution, APK or adoption.
"""
import json
import os
import shutil
import subprocess
import tempfile
import time
import zipfile
from pathlib import Path

from probe_toolchain import fetch, verify_sha
from probe_sdk import properties, license_fingerprint
from probe_connect_candidate import osv, fetch as fetch_candidate, sha, CENTRAL, GOOGLE, LIMIT, META
from probe_connect_graph import validate, COORD, TASK, artifact_key, content_identity
from probe_smb_graph_license import read_notices, source_header_leads

ROOT = Path(__file__).resolve().parents[1]
ANDROID = "com.google.crypto.tink:tink-android:1.24.0"
JVM = "com.google.crypto.tink:tink:1.24.0"
EVIDENCE = ROOT / "docs/quality/VAULT-TINK-PASSIVE-52221290903.json"


def compare(baseline, candidate, observed):
    old = {artifact_key(a): a for a in baseline["artifacts"]}
    new = {artifact_key(a): a for a in candidate["artifacts"]}
    if any(k not in new or content_identity(new[k]) != content_identity(a)
           for k, a in old.items()):
        raise ValueError("Baseline artifact changed; review conflict")
    root = new.get((ANDROID, "jar"))
    if root is None or content_identity(root) != (observed["jar_bytes"], observed["jar_sha256"]):
        raise ValueError("Exact Android root artifact mismatch")
    if any(n.startswith("com.google.crypto.tink:tink:") for n in candidate["nodes"]):
        raise ValueError("Unexpected JVM sibling in Android graph")
    if not any(e["from"] == "project::app" and e["to"] == ANDROID
               for e in candidate["edges"]):
        raise ValueError("Missing exact direct candidate")
    added = [new[k] for k in sorted(new.keys() - old.keys())]
    if not 1 <= len(added) <= 16:
        raise ValueError("Unexpected added artifact count")
    return added


def inventory(added, work, observed):
    """Observe exact resolved bytes and notice leads, not publisher clearance."""
    records = []
    deadline = time.monotonic() + 180
    for i, a in enumerate(added):
        coord, ext = artifact_key(a)
        group, artifact, version = coord.split(":")
        base = GOOGLE if group.startswith("androidx.") else CENTRAL
        origin = f"{base}/{group.replace('.', '/')}/{artifact}/{version}/{artifact}-{version}"
        folder = work / ("inventory-" + str(i))
        folder.mkdir()
        cache = work / "gradle-home/caches/modules-2/files-2.1" / group / artifact / version
        matches = list(cache.glob("*/" + a["name"]))
        if len(matches) != 1 or (matches[0].stat().st_size, sha(matches[0].read_bytes())) != content_identity(a):
            raise ValueError("Missing exact resolved artifact")
        path = matches[0]
        # POM is descriptive evidence only. Resolve selected versions via Gradle.
        pom = fetch_candidate(origin + ".pom", folder / "selected.pom", META, deadline)
        if b"<!DOCTYPE" in pom.upper() or b"<!ENTITY" in pom.upper() or b"\x00" in pom:
            raise ValueError("POM declaration")
        import xml.etree.ElementTree as ET
        from probe_patch_candidates import coordinates
        model = ET.fromstring(pom)
        if coordinates(model) != (group, artifact, version):
            raise ValueError("Selected POM identity")
        ns = model.tag[:-len("project")]
        licenses = [{k: n.findtext(ns + k) for k in ("name", "url")}
                    for n in model.findall(ns + "licenses/" + ns + "license")]
        if len(licenses) > 32:
            raise ValueError("POM license inventory")
        if coord == ANDROID and sha(pom) != observed["pom_sha256"]:
            raise ValueError("Exact root POM drift")
        notices = read_notices(path, False)
        source = None
        headers = []
        # Only source archives for missing notices; no binary execution.
        if not notices:
            try:
                raw = fetch_candidate(origin + "-sources.jar", folder / "sources.jar", LIMIT, deadline)
                source = {"origin": origin + "-sources.jar", "sha256": sha(raw), "bytes": len(raw)}
                notices = read_notices(folder / "sources.jar", True)
                headers = source_header_leads(folder / "sources.jar")
            except (ValueError, OSError, UnicodeError, zipfile.BadZipFile) as failure:
                source = {"status": "unavailable_or_invalid", "reason": str(failure)[:160]}
                notices = []
                headers = []
        row = {**a, "packaging": ext, "origin": origin,
               "pom_sha256": sha(pom), "license_declarations": licenses,
               "notices": notices, "source_archive": source,
               "source_header_leads": headers, "license_clearance": False}
        records.append(row)
        print("VAULT_TINK_INVENTORY " + json.dumps(row, ensure_ascii=True), flush=True)
    return records


def self_test():
    def reject(fn):
        try:
            fn()
        except ValueError:
            return
        raise AssertionError("Unsafe graph admitted")
    base = {"coordinate": "g:a:1", "name": "a-1.jar", "bytes": 2, "sha256": "1"*64}
    root = {"coordinate": ANDROID, "name": "tink-android-1.24.0.jar", "bytes": 3, "sha256": "2"*64}
    old = {"nodes": ["project::app", "g:a:1"], "edges": [], "artifacts": [base]}
    new = {"nodes": old["nodes"]+[ANDROID], "edges": [{"from": "project::app", "to": ANDROID}], "artifacts": [base, root]}
    proof = {"jar_bytes": 3, "jar_sha256": "2"*64}
    assert compare(old, new, proof) == [root]
    reject(lambda: compare(old, {**new, "artifacts": [root]}, proof))
    reject(lambda: compare(old, {**new, "artifacts": [base, {**root, "sha256": "3"*64}]}, proof))
    reject(lambda: compare(old, {**new, "nodes": new["nodes"]+[JVM]}, proof))
    reject(lambda: compare(old, {**new, "edges": []}, proof))
    print("VAULT_TINK_GRAPH_FIXTURES 5/5 passed", flush=True)


def main():
    if (os.environ.get("GITHUB_REPOSITORY"), os.environ.get("GITHUB_REF"),
        os.environ.get("RUNNER_ENVIRONMENT")) != (
            "decopa-eng/Filerion", "refs/heads/main", "github-hosted"):
        raise SystemExit("Designated disposable public runner only")
    self_test()
    evidence = json.loads(EVIDENCE.read_text())
    if evidence["conclusion"] != "success" or evidence["commit"] != "143e39cbaa40109ce20abfbd219d1d7ec831d795":
        raise ValueError("Exact passive evidence missing")
    known = {r["coordinate"]: r for r in evidence["records"]}
    if set(known) != {ANDROID, JVM} or any(r["status"] != "observed" for r in known.values()):
        raise ValueError("Unexpected candidate inventory")
    profile = json.loads((ROOT/"docs/research/TOOLCHAIN-SPIKE-PROFILES.json").read_text())
    p = profile["candidate_profiles"][0]
    if (p["id"],p["gradle"],p["agp"],p["kotlin"]) != ("TC-A","9.5.1","9.3.1","2.4.20"):
        raise ValueError("Unexpected toolchain")
    sdk = Path(os.environ["ANDROID_HOME"])
    jar = sdk/"platforms/android-37.0/android.jar"
    if properties(jar.parent/"source.properties").get("Pkg.Revision")!="2":
        raise ValueError("Unexpected SDK revision")
    verify_sha(jar,profile["observed_sdk_smoke"]["android_jar_sha256_observed"])
    before = license_fingerprint(sdk)
    with tempfile.TemporaryDirectory(prefix="filerion-vault-graph-") as tmp:
        work = Path(tmp)
        proj = work/"project"
        proj.mkdir()
        for name in ("settings.gradle.kts","gradle.properties"):
            shutil.copy2(ROOT/name,proj/name)
        shutil.copytree(ROOT/"app",proj/"app",ignore=shutil.ignore_patterns("build",".gradle"))
        java = os.environ["JAVA_HOME_21_X64"]
        env = {**os.environ,"JAVA_HOME":java,"PATH":java+"/bin:"+os.environ["PATH"],
               "GRADLE_USER_HOME":str(work/"gradle-home")}
        dist = work/"gradle.zip"
        fetch("https://services.gradle.org/distributions/gradle-9.5.1-bin.zip",dist,250_000_000,180)
        verify_sha(dist,p["gradle_bin_sha256_expected"])
        subprocess.run(["unzip","-q",str(dist),"-d",str(work)],check=True,timeout=60)
        cmd = [str(work/"gradle-9.5.1/bin/gradle"),"--no-daemon","--no-configuration-cache",
               "--console=plain","--project-dir",str(proj),":app:connectGraphProbe"]
        build = proj/"app/build.gradle.kts"
        original = build.read_text()
        task = TASK.read_text()
        def resolve(label,addition):
            build.write_text(original+"\n"+addition+"\n"+task)
            proc = subprocess.run(cmd,env=env,stdin=subprocess.DEVNULL,capture_output=True,text=True,timeout=300)
            if proc.returncode:
                print(proc.stdout[-12000:],proc.stderr[-12000:],flush=True)
                raise ValueError("Resolution failed: "+label)
            lines = [line for line in proc.stdout.splitlines() if line.startswith("CONNECT_GRAPH ")]
            if len(lines)!=1:
                raise ValueError("Missing graph result")
            data = validate(json.loads(lines[0].split(" ",1)[1]))
            print("VAULT_TINK_RESOLVED_GRAPH "+json.dumps({"scope":label,**data}),flush=True)
            return data
        baseline = resolve("baseline","")
        candidate = resolve("candidate", 'dependencies { add("implementation", "' + ANDROID + '") }')
        added = compare(baseline, candidate, known[ANDROID])
        print("VAULT_TINK_GRAPH_DELTA " + json.dumps({
            "added_artifacts": added, "added_compressed_bytes": sum(a["bytes"] for a in added)
        }), flush=True)
        records = inventory(added, work, known[ANDROID])
        coords = sorted({c for c in candidate["nodes"] if COORD.fullmatch(c)} |
                        {a["coordinate"] for a in candidate["artifacts"]})
        if len(coords) > 64:
            raise ValueError("Advisory query bound")
        advisory = osv([tuple(c.split(":")) for c in coords], time.monotonic()+60)
        print("VAULT_TINK_GRAPH_ADVISORY " + json.dumps(advisory), flush=True)
    if license_fingerprint(sdk) != before:
        raise ValueError("SDK license state changed")
    matches = sum(bool(x["advisories"]) for x in advisory)
    print("VAULT_TINK_GRAPH_RESULT " + json.dumps({
        "commit": os.environ["GITHUB_SHA"], "baseline_artifacts": len(baseline["artifacts"]),
        "candidate_artifacts": len(candidate["artifacts"]), "added_artifacts": len(added),
        "added_compressed_bytes": sum(a["bytes"] for a in added),
        "inventory_records": len(records), "notice_records": sum(bool(x["notices"]) for x in records),
        "osv_queries": len(advisory), "matched_coordinates": matches,
        "effective_graph_resolved": True, "publisher_trust_verified": False,
        "license_clearance": False, "candidate_executed": False, "dependency_adoption": False
    }), flush=True)
    if matches:
        raise ValueError("Advisory review required")


if __name__ == "__main__":
    main()
