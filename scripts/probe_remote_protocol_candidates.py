#!/usr/bin/env python3
"""One passive comparison pass: pinned remote-provider artifacts, no code execution."""
import json
import os
import tempfile
import time
import xml.etree.ElementTree as ET
from pathlib import Path

from probe_connect_candidate import CENTRAL, META, LIMIT, fetch, osv, sha, jar_leads
from probe_patch_candidates import coordinates

CANDIDATES = [
    ("com.github.mwiede","jsch","2.28.9"),
    ("com.hierynomus","smbj","0.15.0"),
    ("commons-net","commons-net","3.13.0"),
]

def inspect(coord, folder, deadline):
    group, artifact, version = coord
    stem = artifact+"-"+version
    origin = f"{CENTRAL}/{group.replace('.', '/')}/{artifact}/{version}/{stem}"
    pom = fetch(origin+".pom",folder/"candidate.pom",META,deadline)
    if b"<!DOCTYPE" in pom.upper() or b"<!ENTITY" in pom.upper() or b"\x00" in pom:
        raise ValueError("Rejected POM declaration")
    pom.decode("utf-8",errors="strict")
    root = ET.fromstring(pom)
    if coordinates(root) != coord:
        raise ValueError("POM coordinate mismatch")
    ns = root.tag[:-len("project")]
    def fields(node, names):
        return {k:node.findtext(ns+k) for k in names}
    dependencies = [fields(n,("groupId","artifactId","version","scope","optional","type"))
                    for n in root.findall(ns+"dependencies/"+ns+"dependency")]
    licenses = [fields(n,("name","url")) for n in root.findall(ns+"licenses/"+ns+"license")]
    if len(dependencies)>128 or len(licenses)>32:
        raise ValueError("Metadata inventory exceeds bound")
    binary = fetch(origin+".jar",folder/"candidate.jar",LIMIT,deadline)
    return {"coordinate":":".join(coord),"origin":origin,"pom_sha256":sha(pom),
            "jar_sha256":sha(binary),"jar_bytes":len(binary),
            "license_declarations":licenses,"literal_dependencies":dependencies,
            "parent":fields(root.find(ns+"parent"),("groupId","artifactId","version"))
                if root.find(ns+"parent") is not None else None,
            "jar":jar_leads(folder/"candidate.jar"),
            "effective_graph_resolved":False,"publisher_trust_verified":False}

def main():
    if (os.environ.get("GITHUB_REPOSITORY"),os.environ.get("GITHUB_REF"),
        os.environ.get("RUNNER_ENVIRONMENT")) != ("decopa-eng/Filerion","refs/heads/main","github-hosted"):
        raise SystemExit("Designated disposable public runner only")
    deadline = time.monotonic()+240
    rows = []
    with tempfile.TemporaryDirectory(prefix="filerion-remote-passive-") as tmp:
        for coord in CANDIDATES:
            try:
                row = inspect(coord,Path(tmp),deadline)
                row["status"] = "observed"
            except Exception as failure:
                row = {"coordinate":":".join(coord),"status":"unavailable",
                       "error":str(failure)[:240]}
            rows.append(row)
            print("REMOTE_CANDIDATE "+json.dumps(row,ensure_ascii=True),flush=True)
    advisory = osv(CANDIDATES,time.monotonic()+60)
    print("REMOTE_ADVISORY "+json.dumps(advisory),flush=True)
    print("REMOTE_PASSIVE_RESULT "+json.dumps({
        "commit":os.environ["GITHUB_SHA"],"observed":sum(r["status"]=="observed" for r in rows),
        "requested":len(rows),"direct_advisory_queries":len(advisory),
        "transitive_graph_resolved":False,"publisher_trust_verified":False,
        "candidate_executed":False,"dependency_adoption":False}),flush=True)
    if any(r["status"]!="observed" for r in rows):
        raise SystemExit("One or more exact artifacts unavailable; review partial results")

if __name__=="__main__":
    main()
