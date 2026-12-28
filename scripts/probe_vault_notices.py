#!/usr/bin/env python3
"""Passive exact archive inventory; not a publisher or license clearance."""
import collections
import json
import os
import re
import tempfile
import time
import zipfile
from pathlib import Path
from probe_connect_candidate import fetch, sha, LIMIT, META, osv
from probe_vault_streaming_fixture import EVIDENCE, EXPECTED
from probe_smb_graph_license import read_notices

ROOT = Path(__file__).resolve().parents[1]
MAX_MEMBERS = 50000
MAX_EXPANDED = 128 * 1024 * 1024
COMMENT = re.compile(r"\A\s*(?:(/\*.*?\*/)|((?://[^\n]*(?:\n|$))+))", re.S)
NOTICE = re.compile(r"copyright|licen[cs]e|redistribution|spdx", re.I)


def inventory(archive):
    members = archive.infolist()
    names = [m.filename for m in members]
    if not 1 <= len(names) <= MAX_MEMBERS or len(set(names)) != len(names):
        raise ValueError("Archive inventory")
    if sum(m.file_size for m in members) > MAX_EXPANDED:
        raise ValueError("Expanded size bound")
    if any(not n or len(n) > 1024 or n.startswith("/") or "\\" in n
           or ".." in n.split("/") or any(ord(c) < 32 for c in n) for n in names):
        raise ValueError("Archive path")
    if any(m.flag_bits & 1 for m in members):
        raise ValueError("Encrypted member")
    return members


def scan_source(path):
    groups = {}
    no_header = []
    count = 0
    with zipfile.ZipFile(path) as z:
        for m in inventory(z):
            if m.is_dir() or not m.filename.endswith((".java", ".kt")):
                continue
            count += 1
            with z.open(m) as stream:
                head = stream.read(8192).decode("utf-8", errors="replace").lstrip("\ufeff")
            match = COMMENT.match(head)
            comment = (match.group(1) or match.group(2)) if match else ""
            if not comment or "\ufffd" in comment or not NOTICE.search(comment):
                no_header.append(m.filename)
                continue
            key = sha(comment.encode("utf-8"))
            if key not in groups:
                if len(groups) >= 512:
                    raise ValueError("Header group bound")
                groups[key] = {"sha256":key, "text":comment, "members":[]}
            groups[key]["members"].append(m.filename)
    if not count:
        raise ValueError("No source files")
    return {"source_files":count, "header_groups":list(groups.values()),
            "unclassified_leading_headers":no_header}


def scan_binary(path):
    packages = collections.Counter()
    with zipfile.ZipFile(path) as z:
        members = inventory(z)
        for m in members:
            if m.filename.endswith(".class"):
                packages[m.filename.rsplit("/", 1)[0] if "/" in m.filename else "(root)"] += 1
        return {"members":len(members), "classes":sum(packages.values()),
                "packages":dict(sorted(packages.items())),
                "nested_archives":[m.filename for m in members if m.filename.endswith((".jar",".zip",".aar"))],
                "native_members":[m.filename for m in members if m.filename.endswith((".so",".dll",".dylib"))],
                "signature_markers":[m.filename for m in members if re.match(r"^META-INF/[^/]+\.(SF|RSA|DSA|EC)$",m.filename,re.I)]}


def main():
    if (os.environ.get("GITHUB_REPOSITORY"),os.environ.get("GITHUB_REF"),os.environ.get("RUNNER_ENVIRONMENT")) != (
        "decopa-eng/Filerion","refs/heads/main","github-hosted"):
        raise SystemExit("Designated disposable public runner only")
    evidence = json.loads(EVIDENCE.read_text())
    rows = evidence["records"]
    if evidence["conclusion"] != "success" or evidence["run_id"] != 52221546696 or len(rows) != 5 or {r["coordinate"] for r in rows} != EXPECTED:
        raise ValueError("Graph evidence mismatch")
    deadline = time.monotonic()+300
    counts = []
    with tempfile.TemporaryDirectory(prefix="filerion-vault-notices-") as tmp:
        work = Path(tmp)
        for i,row in enumerate(rows):
            jar = work/(str(i)+".jar")
            src = work/(str(i)+"-sources.jar")
            raw = fetch(row["origin"]+".jar",jar,LIMIT,deadline)
            if (len(raw),sha(raw)) != (row["bytes"],row["sha256"]):
                raise ValueError("Binary drift")
            raw = fetch(row["origin"]+"-sources.jar",src,LIMIT,deadline)
            source = row["source_archive"]
            if (len(raw),sha(raw)) != (source["bytes"],source["sha256"]):
                raise ValueError("Source drift")
            b = scan_binary(jar)
            s = scan_source(src)
            item = {"coordinate":row["coordinate"],"jar_sha256":row["sha256"],
                    "source_sha256":source["sha256"],"binary":b,"source":s,
                    "notices":read_notices(jar,False)+read_notices(src,True)}
            print("VAULT_NOTICE_INVENTORY "+json.dumps(item,ensure_ascii=True),flush=True)
            counts.append({"coordinate":row["coordinate"],"classes":b["classes"],
                           "source_files":s["source_files"],
                           "unclassified":len(s["unclassified_leading_headers"]),
                           "header_groups":len(s["header_groups"])})
    # The release build pins Protobuf 33.6 and shades its Java runtime;
    # screen the embedded version independently of Gradle's resolved graph.
    queries = osv([("com.google.protobuf","protobuf-javalite","4.33.6"),
                   ("com.google.protobuf","protobuf-java","4.33.6")],time.monotonic()+60)
    print("VAULT_EMBEDDED_ADVISORY "+json.dumps(queries),flush=True)
    print("VAULT_NOTICE_RESULT "+json.dumps({"commit":os.environ["GITHUB_SHA"],
          "exact_artifacts":5,"counts":counts,"embedded_advisory_queries":len(queries),
          "embedded_advisory_matches":sum(bool(x["advisories"]) for x in queries),
          "license_clearance":False,"publisher_trust_verified":False,
          "candidate_executed":False,"dependency_adoption":False}),flush=True)


if __name__ == "__main__":
    main()
