#!/usr/bin/env python3
"""Passive exact-coordinate evidence only: never execute or extract artifacts."""
import hashlib
import json
import os
import re
import tempfile
import xml.etree.ElementTree as ET
import zipfile
from pathlib import Path

from probe_toolchain import fetch, digest, verify_sha

ROOT = Path(__file__).resolve().parents[1]
CENTRAL = "https://repo.maven.apache.org/maven2"
COORDINATES = ("org.jetbrains:annotations:13.0",
               "org.jetbrains.kotlin:kotlin-stdlib:2.4.20")
UPSTREAM = {
    "MathJVM.kt": "a9cfe97940cc4ad24c2db5e887faccd09c32df9f",
    "UnsignedJVM.kt": "585d420f572daa232ce2814a0f5526398c9e4402",
}
NS = "{http://maven.apache.org/POM/4.0.0}"
MAX_ENTRIES = 16384
MAX_SOURCE = 512 * 1024
MAX_SCAN = 16 * 1024 * 1024

def pom_evidence(path, coordinate):
    raw = path.read_bytes()
    if len(raw) > 128 * 1024 or b"<!DOCTYPE" in raw.upper() or b"<!ENTITY" in raw.upper():
        raise ValueError("Unsupported POM size or XML declaration")
    root = ET.fromstring(raw)
    if root.tag != NS+"project":
        raise ValueError("Unsupported POM root")
    actual = (root.findtext(NS+"groupId") or root.findtext(NS+"parent/"+NS+"groupId"),
              root.findtext(NS+"artifactId"),
              root.findtext(NS+"version") or root.findtext(NS+"parent/"+NS+"version"))
    if actual != tuple(coordinate.split(":")):
        raise ValueError("POM coordinate mismatch")
    licenses = []
    for item in root.findall(NS+"licenses/"+NS+"license"):
        name = item.findtext(NS+"name") or ""
        url = item.findtext(NS+"url") or ""
        if len(licenses) >= 16 or not 0 < len(name) <= 160 or len(url) > 512:
            raise ValueError("Unexpected license metadata")
        licenses.append({"name":name,"url":url})
    return {"bytes":len(raw),"sha256":hashlib.sha256(raw).hexdigest(),
            "coordinate":coordinate,"declared_licenses":licenses,
            "status":"observed" if licenses else "no_direct_license_declaration"}

def bounded_entries(archive):
    entries = archive.infolist()
    if len(entries) > MAX_ENTRIES:
        raise ValueError("Archive entry count exceeds bound")
    names = set()
    for item in entries:
        name = item.filename
        if name in names or len(name) > 512 or name.startswith("/") or "\\" in name or ".." in name.split("/"):
            raise ValueError("Ambiguous or unsafe archive entry")
        names.add(name)
    return [item for item in entries if not item.is_dir()]

def binary_presence(path, kotlin):
    with zipfile.ZipFile(path) as archive:
        entries = bounded_entries(archive)
        names = [item.filename for item in entries if item.filename.endswith(".class")]
        if kotlin:
            return {"classes":len(names),
                    "collections_classes":sum(n.startswith("kotlin/collections/") for n in names),
                    "time_classes":sum(n.startswith("kotlin/time/") for n in names),
                    "math_jvm_facade": "kotlin/math/MathKt__MathJVMKt.class" in names,
                    "unsigned_facade": "kotlin/UnsignedKt.class" in names}
        return {"classes":len(names),
                "jetbrains_annotations_classes":sum(n.startswith("org/jetbrains/annotations/") for n in names),
                "intellij_annotations_classes":sum(n.startswith("org/intellij/lang/annotations/") for n in names)}

def source_evidence(path, kotlin):
    total = 0
    selected = 0
    apache_headers = 0
    copyright_headers = 0
    other_notice_leads = 0
    exact = {name:[] for name in UPSTREAM} if kotlin else {}
    with zipfile.ZipFile(path) as archive:
        entries = bounded_entries(archive)
        for item in entries:
            name = item.filename
            leaf = name.rsplit("/",1)[-1]
            # Inspect only relevant source slices. The rest of the archive
            # is neither extracted nor represented as reviewed.
            if kotlin:
                admitted = name.endswith(".kt") and (
                    leaf in UPSTREAM or "/kotlin/collections/" in "/"+name or
                    "/kotlin/time/" in "/"+name)
            else:
                admitted = name.endswith(".java") and (
                    "/org/jetbrains/annotations/" in "/"+name or
                    "/org/intellij/lang/annotations/" in "/"+name)
            if not admitted:
                continue
            if not 0 < item.file_size <= MAX_SOURCE or total+item.file_size > MAX_SCAN:
                raise ValueError("Source scan exceeds bound")
            with archive.open(item) as stream:
                data = stream.read(item.file_size+1)
            if len(data) != item.file_size:
                raise ValueError("Source entry length mismatch")
            total += len(data)
            selected += 1
            # Count textual leads, not a license detector or legal conclusion.
            header = data[:8192].lower()
            apache_headers += b"apache" in header and b"2.0" in header
            copyright_headers += b"copyright" in header
            other_notice_leads += any(x in data.lower() for x in
                (b"threeten",b"colebourne",b"boost software license",b"guava authors",b"google inc."))
            if leaf in exact:
                blob = hashlib.sha1(b"blob "+str(len(data)).encode("ascii")+b"\0"+data).hexdigest()
                exact[leaf].append({"entry":name,"git_blob_sha1":blob,
                                    "matches_pinned_upstream_blob":blob==UPSTREAM[leaf]})
    return {"bytes":path.stat().st_size,"sha256":digest(path),
            "selected_source_files":selected,"selected_uncompressed_bytes":total,
            "apache_header_leads":apache_headers,"copyright_header_leads":copyright_headers,
            "other_notice_leads":other_notice_leads,"pinned_source_blob_comparisons":exact,
            "source_license_audit_complete":False}

def main():
    if (os.environ.get("GITHUB_REPOSITORY"),os.environ.get("GITHUB_REF"),
            os.environ.get("RUNNER_ENVIRONMENT")) != ("decopa-eng/Filerion","refs/heads/main","github-hosted"):
        raise SystemExit("Designated disposable public runner only")
    graph = json.loads((ROOT/"docs/quality/PATCHED-GRADLE-GRAPH-52287893680.json").read_text())
    expected = {x["coordinate"]:x for x in graph["runtime_graph"]["artifacts"]}
    if set(expected) != set(COORDINATES) or len(graph["runtime_graph"]["artifacts"]) != 2:
        raise ValueError("Unexpected historical runtime input set")
    with tempfile.TemporaryDirectory(prefix="filerion-license-") as tmp:
        work = Path(tmp)
        for coordinate in COORDINATES:
            group,module,version = coordinate.split(":")
            stem = module+"-"+version
            base = CENTRAL+"/"+group.replace(".","/")+"/"+module+"/"+version+"/"
            jar,pom,sources = [work/(stem+suffix) for suffix in (".jar",".pom","-sources.jar")]
            old = expected[coordinate]
            if old["name"] != jar.name:
                raise ValueError("Historical JAR name mismatch")
            fetch(base+jar.name,jar,4_000_000,45)
            if jar.stat().st_size != old["bytes"]:
                raise ValueError("Historical JAR length mismatch")
            verify_sha(jar,old["sha256"])
            fetch(base+pom.name,pom,128*1024,30)
            fetch(base+sources.name,sources,12_000_000,45)
            kotlin = group == "org.jetbrains.kotlin"
            record = {"commit":os.environ["GITHUB_SHA"],"run_id":os.environ["GITHUB_RUN_ID"],
                      "coordinate":coordinate,"origin":base,"historical_run":graph["run_id"],
                      "jar_bytes":old["bytes"],"jar_sha256_verified":old["sha256"],
                      "pom":pom_evidence(pom,coordinate),
                      "binary_presence":binary_presence(jar,kotlin),
                      "sources":source_evidence(sources,kotlin),
                      "publisher_trust_verified":False,"source_binary_equivalence_verified":False,
                      "license_clearance":False,"release":"not_run"}
            print("RUNTIME_LICENSE_SOURCE_EVIDENCE "+json.dumps(record),flush=True)
    print("RUNTIME_LICENSE_SOURCE_SCOPE "+json.dumps({
        "coordinates":len(COORDINATES),"build":"not_run","artifact_execution":"not_run",
        "artifacts_retained":False,"release":"not_run"}),flush=True)

if __name__ == "__main__":
    main()
