#!/usr/bin/env python3
"""Verify exact BC Maven detached signatures using publisher HTTPS key, no execution."""
import hashlib
import json
import os
import re
import subprocess
import tempfile
import time
from pathlib import Path
from probe_connect_candidate import fetch, sha, LIMIT

ROOT=Path(__file__).resolve().parents[1]
KEY_URL="https://downloads.bouncycastle.org/java/bc_maven_public_key.asc"
COORD="org.bouncycastle:bcprov-jdk18on:1.85.2"

def git_blob(raw):
    return hashlib.sha1(("blob "+str(len(raw))+"\0").encode("ascii")+raw).hexdigest()

def run(args):
    return subprocess.run(args,check=True,stdin=subprocess.DEVNULL,capture_output=True,text=True,timeout=30)

def main():
    if (os.environ.get("GITHUB_REPOSITORY"),os.environ.get("GITHUB_REF"),os.environ.get("RUNNER_ENVIRONMENT"))!=(
        "decopa-eng/Filerion","refs/heads/main","github-hosted"):
        raise SystemExit("Designated disposable public runner only")
    proof=json.loads((ROOT/"docs/quality/SMB-PROVENANCE-52152605618.json").read_text())
    inventory=json.loads((ROOT/"docs/quality/SMB-NOTICE-INVENTORY.json").read_text())
    rows=json.loads((ROOT/"docs/quality/SMB-RUNTIME-52142648287.json").read_text())["records"]
    row=next(x for x in rows if x["coordinate"]==COORD)
    if proof["conclusion"]!="success" or proof["bc_jar_sha256"]!=row["jar_sha256"] or not proof["bc_entry_signatures_verified"]:
        raise ValueError("Missing exact signature evidence")
    assets=set()
    for artifact in inventory["artifacts"]:
        for entry in artifact["files"]:
            path=ROOT/entry["source"]
            if not path.resolve().is_relative_to(ROOT/"docs/research/notices") or path.is_symlink():
                raise ValueError("Notice path")
            raw=path.read_bytes()
            if not 0<len(raw)<=65536 or git_blob(raw)!=entry["git_blob"] or entry["asset"] in assets:
                raise ValueError("Notice identity")
            assets.add(entry["asset"])
    if len(inventory["artifacts"])!=5 or len(assets)!=8: raise ValueError("Notice inventory")
    print("SMB_NOTICE_INVENTORY "+json.dumps({"artifacts":5,"files":len(assets),"status":"source_bytes_verified_not_packaged"}),flush=True)
    with tempfile.TemporaryDirectory(prefix="filerion-bc-publisher-") as tmp:
        work=Path(tmp); home=work/"gnupg"; home.mkdir(mode=0o700)
        key=work/"publisher.asc"
        result=run(["curl","--disable","--noproxy","*","--fail","--silent","--show-error",
            "--proto","=https","--connect-timeout","10","--max-time","20","--max-filesize","262144",
            "--output",str(key),"--write-out","%{http_code}",KEY_URL])
        if result.stdout.strip()!="200" or not 0<key.stat().st_size<=262144:
            raise ValueError("Official key retrieval")
        gpg=["gpg","--no-options","--homedir",str(home),"--batch","--no-tty",
             "--no-auto-key-retrieve","--no-auto-key-import","--disable-dirmngr"]
        run(gpg+["--import",str(key)])
        listing=run(gpg+["--with-colons","--fingerprint","--list-keys"]).stdout.splitlines()
        primaries=[]; pending=False
        for line in listing:
            fields=line.split(":")
            if fields[0]=="pub": pending=True
            elif fields[0]=="fpr" and pending:
                if not re.fullmatch(r"[A-F0-9]{40}|[A-F0-9]{64}",fields[9]): raise ValueError("Key fingerprint")
                primaries.append(fields[9]); pending=False
        if len(primaries)!=1: raise ValueError("Expected one official primary key")
        deadline=time.monotonic()+130
        signatures=[]
        for ext,expected,limit in (("jar",row["jar_sha256"],LIMIT),("pom",row["pom_sha256"],2000000)):
            body=work/("candidate."+ext); sig=work/("candidate."+ext+".asc")
            raw=fetch(row["origin"]+"."+ext,body,limit,deadline)
            if sha(raw)!=expected: raise ValueError("Artifact drift")
            signed=fetch(row["origin"]+"."+ext+".asc",sig,65536,deadline)
            report=run(gpg+["--status-fd","1","--verify",str(sig),str(body)]).stdout.splitlines()
            valid=[line.split() for line in report if line.startswith("[GNUPG:] VALIDSIG ")]
            if len(valid)!=1 or len(valid[0])!=12 or valid[0][-1]!=primaries[0] or valid[0][9] not in ("8","9","10"):
                raise ValueError("Detached signature identity or digest")
            if any(re.match(r"\[GNUPG:\] (BADSIG|ERRSIG|EXPSIG|EXPKEYSIG|REVKEYSIG|KEYEXPIRED|SIGEXPIRED|NO_PUBKEY)\b",line) for line in report):
                raise ValueError("Signature status rejected")
            signatures.append({"artifact":ext,"sha256":expected,"signature_sha256":sha(signed),
                               "signing_fingerprint":valid[0][2],"primary_fingerprint":valid[0][-1],
                               "hash_algorithm":valid[0][9]})
        print("SMB_PUBLISHER_RESULT "+json.dumps({"commit":os.environ["GITHUB_SHA"],"coordinate":COORD,
            "key_origin":KEY_URL,"key_sha256":sha(key.read_bytes()),"primary_fingerprint":primaries[0],
            "signatures":signatures,"publisher_https_key_verified":True,
            "independently_pinned_key":False,"other_publishers_verified":False,
            "notice_source_files":len(assets),"apk":"not_built","dependency_adoption":False}),flush=True)

if __name__=="__main__": main()
