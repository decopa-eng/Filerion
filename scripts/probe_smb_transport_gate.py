#!/usr/bin/env python3
"""Compile exact SMBJ inputs and exercise synthetic transport gate only."""
import json
import os
import subprocess
import tempfile
import time
from pathlib import Path
from probe_connect_candidate import fetch, sha, LIMIT

ROOT=Path(__file__).resolve().parents[1]
COORDS={"com.hierynomus:smbj:0.15.0","org.slf4j:slf4j-api:2.0.18",
        "org.bouncycastle:bcprov-jdk18on:1.85.2","net.engio:mbassador:1.3.2",
        "com.hierynomus:asn-one:0.6.0"}

def run(args,**kwargs):
    return subprocess.run(args,check=True,stdin=subprocess.DEVNULL,timeout=40,**kwargs)

def main():
    if (os.environ.get("GITHUB_REPOSITORY"),os.environ.get("GITHUB_REF"),
        os.environ.get("RUNNER_ENVIRONMENT"))!=("decopa-eng/Filerion","refs/heads/main","github-hosted"):
        raise SystemExit("Designated disposable public runner only")
    root=json.loads((ROOT/"docs/quality/CONNECT-REMOTE-PASSIVE-52132974410.json").read_text())
    deps=json.loads((ROOT/"docs/quality/SMB-RUNTIME-52142648287.json").read_text())
    rows=[r for r in root["records"] if r["coordinate"]=="com.hierynomus:smbj:0.15.0"]+deps["records"]
    if root["conclusion"]!="success" or deps["conclusion"]!="success" or len(rows)!=5 or {r["coordinate"] for r in rows}!=COORDS:
        raise ValueError("Missing exact artifact observations")
    with tempfile.TemporaryDirectory(prefix="filerion-smb-gate-") as temp:
        folder=Path(temp); jars=[]; hashes={}
        deadline=time.monotonic()+220
        for row in rows:
            _,artifact,version=row["coordinate"].split(":")
            jar=folder/(artifact+"-"+version+".jar")
            raw=fetch(row["origin"]+".jar",jar,LIMIT,deadline)
            if (len(raw),sha(raw))!=(row["jar_bytes"],row["jar_sha256"]):
                raise ValueError("SMB artifact drift")
            jars.append(str(jar)); hashes[row["coordinate"]]=sha(raw)
        java=Path(os.environ["JAVA_HOME_21_X64"])/"bin"
        classes=folder/"classes"; classes.mkdir()
        cp=os.pathsep.join(jars)
        probes=ROOT/"docs/quality/probes"
        run([str(java/"javac"),"-cp",cp,"-d",str(classes),
             str(probes/"SmbEncryptedTransportCandidate.java"),str(probes/"SmbReadScopeCandidate.java"),
             str(probes/"SmbScopedDiskCandidate.java"),str(probes/"SmbTransportGateProbe.java")])
        result=run([str(java/"java"),"-cp",str(classes)+os.pathsep+cp,"SmbTransportGateProbe"],
                   capture_output=True,text=True)
        print(result.stdout,flush=True)
        if result.stdout.splitlines().count("SMB_GATE_RESULT 5/5")!=1:
            raise ValueError("Missing exact gate fixture result")
        print("SMB_TRANSPORT_GATE_RESULT "+json.dumps({"commit":os.environ["GITHUB_SHA"],
            "fixture_checks":5,"jar_sha256":hashes,"scope":"synthetic frame gate, authenticated plaintext and silent TCP cancellation",
            "actual_smb_session":"not_run","cryptographic_validation":"synthetic_aes128_gcm_only",
            "publisher_trust_verified":False,"effective_graph_resolved":False,
            "dependency_adoption":False}),flush=True)

if __name__=="__main__": main()
