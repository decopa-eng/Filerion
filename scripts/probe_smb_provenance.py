#!/usr/bin/env python3
"""Bounded exact-source comparison and JAR signature/size observation; no candidate execution."""
import hashlib
import json
import os
import re
import subprocess
import tempfile
import time
import zipfile
from collections import defaultdict
from pathlib import Path
from probe_connect_candidate import fetch, sha, LIMIT

ROOT=Path(__file__).resolve().parents[1]
MB="net.engio:mbassador:1.3.2"
BC="org.bouncycastle:bcprov-jdk18on:1.85.2"
COMMIT="60c153fb72868fc31e535852cf0c420022d26c2b"
LICENSE_BLOB="f8986b821616dfc06cf27dda307f4e4ab9f8ab74"

def bounded_members(z):
    entries=z.infolist()
    if not 1<=len(entries)<=50000 or len({e.filename for e in entries})!=len(entries):
        raise ValueError("Archive inventory")
    for e in entries:
        if len(e.filename)>1024 or e.filename.startswith("/") or "\\" in e.filename or ".." in e.filename.split("/"):
            raise ValueError("Archive member")
    return entries

def java_sources(path,prefix):
    result={}
    total=0
    with zipfile.ZipFile(path) as z:
        for e in bounded_members(z):
            if not e.filename.startswith(prefix) or not e.filename.endswith(".java"): continue
            name=e.filename[len(prefix):]
            if len(result)>=512 or not 0<e.file_size<=512*1024 or (total:=total+e.file_size)>16*1024*1024:
                raise ValueError("Source bound")
            raw=z.read(e)
            if len(raw)!=e.file_size: raise ValueError("Source size")
            result[name]=sha(raw)
    if not result: raise ValueError("No Java sources")
    return result

def main():
    if (os.environ.get("GITHUB_REPOSITORY"),os.environ.get("GITHUB_REF"),os.environ.get("RUNNER_ENVIRONMENT"))!=(
        "decopa-eng/Filerion","refs/heads/main","github-hosted"):
        raise SystemExit("Designated disposable public runner only")
    proof=json.loads((ROOT/"docs/quality/SMB-GRAPH-LICENSE-52151486360.json").read_text())
    rows={r["coordinate"]:r for r in json.loads((ROOT/"docs/quality/SMB-RUNTIME-52142648287.json").read_text())["records"]}
    if proof["conclusion"]!="success" or not proof["effective_graph_resolved"]: raise ValueError("Graph proof")
    prior=next(n["source_archive"] for n in proof["notices"] if n["coordinate"]==MB)
    with tempfile.TemporaryDirectory(prefix="filerion-smb-provenance-") as tmp:
        work=Path(tmp)
        deadline=time.monotonic()+160
        source=work/"published.zip"
        raw=fetch(rows[MB]["origin"]+"-sources.jar",source,LIMIT,deadline)
        if (sha(raw),len(raw))!=(prior["sha256"],prior["bytes"]): raise ValueError("Published source drift")
        upstream=work/"upstream.zip"
        url="https://codeload.github.com/bennidi/mbassador/zip/"+COMMIT
        p=subprocess.run(["curl","--disable","--noproxy","*","--fail","--silent","--show-error",
            "--proto","=https","--connect-timeout","10","--max-time","30","--max-filesize","12000000",
            "--output",str(upstream),"--write-out","%{http_code}",url],capture_output=True,text=True,timeout=40)
        if p.returncode or p.stdout.strip()!="200" or not 0<upstream.stat().st_size<=12000000:
            raise ValueError("Upstream archive unavailable")
        prefix="mbassador-"+COMMIT+"/"
        published=java_sources(source,"")
        upstream_files=java_sources(upstream,prefix+"src/main/java/")
        with zipfile.ZipFile(upstream) as z:
            bounded_members(z)
            member=z.getinfo(prefix+"LICENSE")
            if not 0<member.file_size<=65536: raise ValueError("License bound")
            license_bytes=z.read(member)
        blob=hashlib.sha1(("blob "+str(len(license_bytes))+"\0").encode("ascii")+license_bytes).hexdigest()
        if blob!=LICENSE_BLOB: raise ValueError("Upstream license blob drift")
        same=sum(upstream_files.get(k)==v for k,v in published.items())
        mapping={"coordinate":MB,"upstream_commit":COMMIT,"archive_sha256":sha(upstream.read_bytes()),
            "published_source_sha256":prior["sha256"],"published_java":len(published),
            "upstream_java":len(upstream_files),"exact_matches":same,
            "published_missing_or_different":sorted(k for k,v in published.items() if upstream_files.get(k)!=v),
            "upstream_only":sorted(set(upstream_files)-set(published)),
            "exact_java_tree_match":published==upstream_files,"license_git_blob":blob,
            "license_sha256":sha(license_bytes),"binary_source_equivalence":False}
        print("SMB_MB_SOURCE "+json.dumps(mapping),flush=True)
        bc=work/"bc.jar"
        raw=fetch(rows[BC]["origin"]+".jar",bc,LIMIT,deadline)
        if (sha(raw),len(raw))!=(rows[BC]["jar_sha256"],rows[BC]["jar_bytes"]):
            raise ValueError("BC artifact drift")
        groups=defaultdict(lambda:{"classes":0,"compressed_bytes":0,"uncompressed_bytes":0})
        with zipfile.ZipFile(bc) as z:
            for e in bounded_members(z):
                if not e.filename.endswith(".class"): continue
                group="multi_release" if e.filename.startswith("META-INF/versions/") else (
                    "/".join(e.filename.split("/")[:3]) if e.filename.startswith("org/bouncycastle/") else "other")
                bucket=groups[group]
                bucket["classes"]+=1
                bucket["compressed_bytes"]+=e.compress_size
                bucket["uncompressed_bytes"]+=e.file_size
        print("SMB_BC_FOOTPRINT "+json.dumps({"jar_bytes":len(raw),"groups":dict(groups)}),flush=True)
        java=Path(os.environ["JAVA_HOME_21_X64"])/"bin"
        classes=work/"classes"; classes.mkdir()
        subprocess.run([str(java/"javac"),"-d",str(classes),str(ROOT/"docs/quality/probes/SmbBcSignatureProbe.java")],
            check=True,timeout=30)
        run=subprocess.run([str(java/"java"),"-cp",str(classes),"SmbBcSignatureProbe",str(bc)],
            check=True,capture_output=True,text=True,timeout=60)
        m=re.fullmatch(r"SMB_BC_SIGNATURE (\d+) (\d+) (\d+) ([a-f0-9]{64}(?:,[a-f0-9]{64})*)\s*",run.stdout)
        if not m or int(m[1])!=sum(x["classes"] for x in groups.values()):
            raise ValueError("Signature inventory mismatch")
        print("SMB_PROVENANCE_RESULT "+json.dumps({"commit":os.environ["GITHUB_SHA"],
            "mb_exact_java_tree_match":mapping["exact_java_tree_match"],"mb_license_blob_verified":True,
            "bc_jar_sha256":rows[BC]["jar_sha256"],"bc_signed_classes":int(m[1]),
            "bc_signed_entries":int(m[2]),"bc_unsigned_metadata_entries":int(m[3]),
            "bc_signer_leaf_sha256":m[4].split(","),"bc_entry_signatures_verified":True,
            "publisher_trust_verified":False,"license_clearance":False,"apk":"not_built",
            "candidate_executed":False,"dependency_adoption":False}),flush=True)

if __name__=="__main__": main()
