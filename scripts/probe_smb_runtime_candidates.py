#!/usr/bin/env python3
"""Inspect the four previously observed SMBJ runtime dependencies without execution.
Literal POM inventory, artifact hashes, notice leads and direct advisory results;
not an effective Maven graph, publisher trust or adoption decision.
"""
import json
import os
import tempfile
import time
from pathlib import Path

from probe_remote_protocol_candidates import inspect
from probe_connect_candidate import osv

ROOT=Path(__file__).resolve().parents[1]
SMBJ=("com.hierynomus","smbj","0.15.0")
DIRECT=[
    ("org.slf4j","slf4j-api","2.0.18"),
    ("org.bouncycastle","bcprov-jdk18on","1.85.2"),
    ("net.engio","mbassador","1.3.2"),
    ("com.hierynomus","asn-one","0.6.0"),
]

def main():
    if (os.environ.get("GITHUB_REPOSITORY"),os.environ.get("GITHUB_REF"),
        os.environ.get("RUNNER_ENVIRONMENT"))!=("decopa-eng/Filerion","refs/heads/main","github-hosted"):
        raise SystemExit("Designated disposable public runner only")
    evidence=json.loads((ROOT/"docs/quality/CONNECT-REMOTE-PASSIVE-52132974410.json").read_text())
    prior=next(r for r in evidence["records"] if r["coordinate"]==":".join(SMBJ))
    expected={(d["groupId"],d["artifactId"],d["version"]) for d in prior["literal_dependencies"]
              if d["scope"]=="runtime" and d["optional"] in (None,"false")}
    if evidence["conclusion"]!="success" or expected!=set(DIRECT) or len(prior["literal_dependencies"])!=4:
        raise ValueError("Prior SMBJ dependency inventory drift")
    rows=[]
    deadline=time.monotonic()+250
    with tempfile.TemporaryDirectory(prefix="filerion-smb-runtime-") as tmp:
        for index,coord in enumerate(DIRECT):
            folder=Path(tmp)/str(index); folder.mkdir()
            try:
                row=inspect(coord,folder,deadline)
                row["status"]="observed"
            except Exception as failure:
                row={"coordinate":":".join(coord),"status":"unavailable","error":str(failure)[:240]}
            rows.append(row)
            print("SMB_RUNTIME_ARTIFACT "+json.dumps(row,ensure_ascii=True),flush=True)
    advisory=osv([SMBJ]+DIRECT,time.monotonic()+60)
    print("SMB_RUNTIME_ADVISORY "+json.dumps(advisory),flush=True)
    observed=sum(r["status"]=="observed" for r in rows)
    hits=sum(len(r["advisories"]) for r in advisory)
    print("SMB_RUNTIME_RESULT "+json.dumps({"commit":os.environ["GITHUB_SHA"],
        "observed":observed,"requested":len(DIRECT),"direct_advisory_queries":len(advisory),
        "advisory_matches":hits,"effective_graph_resolved":False,"publisher_trust_verified":False,
        "candidate_executed":False,"dependency_adoption":False}),flush=True)
    if observed!=len(DIRECT) or hits:
        raise SystemExit("Incomplete observations or advisory review required")

if __name__=="__main__":
    main()
