#!/usr/bin/env python3
"""Passive 1.87 candidate: same publisher key continuity, exact artifact observations.
No candidate execution, automatic adoption, or graph/Android acceptance claim.
"""
import json
import os
import re
import tempfile
import time
import zipfile
from pathlib import Path
from probe_connect_candidate import fetch, sha, LIMIT, osv
from probe_remote_protocol_candidates import inspect
from probe_smb_publisher import run, KEY_URL

ROOT=Path(__file__).resolve().parents[1]
OLD=("org.bouncycastle","bcprov-jdk18on","1.85.2")
NEW=("org.bouncycastle","bcprov-jdk18on","1.87")
FINGERPRINT="7B121B76A7ED6CE6E60AD51784E913A8E3A748C0"

def main():
    if (os.environ.get("GITHUB_REPOSITORY"),os.environ.get("GITHUB_REF"),os.environ.get("RUNNER_ENVIRONMENT"))!=(
        "decopa-eng/Filerion","refs/heads/main","github-hosted"):
        raise SystemExit("Designated disposable public runner only")
    prior=json.loads((ROOT/"docs/quality/SMB-PUBLISHER-52153812055.json").read_text())
    if (prior["conclusion"]!="success" or prior["coordinate"]!=":".join(OLD) or
        prior["primary_fingerprint"]!=FINGERPRINT or not prior["publisher_https_key_verified"] or
        prior["key_origin"]!=KEY_URL):
        raise ValueError("Missing previous publisher observation")
    with tempfile.TemporaryDirectory(prefix="filerion-bc-upgrade-") as tmp:
        work=Path(tmp); home=work/"gnupg"; home.mkdir(mode=0o700)
        row=inspect(NEW,work,time.monotonic()+100)
        print("SMB_BC_UPGRADE_ARTIFACT "+json.dumps(row),flush=True)
        if row["literal_dependencies"] or row["parent"] is not None:
            raise ValueError("New dependency or parent graph review required")
        key=work/"publisher.asc"
        response=run(["curl","--disable","--noproxy","*","--fail","--silent","--show-error",
            "--proto","=https","--connect-timeout","10","--max-time","20","--max-filesize","262144",
            "--output",str(key),"--write-out","%{http_code}",KEY_URL])
        if response.stdout.strip()!="200" or not 0<key.stat().st_size<=262144:
            raise ValueError("Official key retrieval")
        gpg=["gpg","--no-options","--homedir",str(home),"--batch","--no-tty",
             "--no-auto-key-retrieve","--no-auto-key-import","--disable-dirmngr"]
        run(gpg+["--import",str(key)])
        primaries=[]; pending=False
        for line in run(gpg+["--with-colons","--fingerprint","--list-keys"]).stdout.splitlines():
            fields=line.split(":")
            if fields[0]=="pub": pending=True
            elif fields[0]=="fpr" and pending:
                primaries.append(fields[9]); pending=False
        if primaries!=[FINGERPRINT]:
            raise ValueError("Publisher key continuity failure; review rotation")
        signatures=[]
        deadline=time.monotonic()+70
        for ext in ("jar","pom"):
            body=work/("candidate."+ext)
            if sha(body.read_bytes())!=row[ext+"_sha256"]:
                raise ValueError("Artifact drift")
            sig=work/("candidate."+ext+".asc")
            signed=fetch(row["origin"]+"."+ext+".asc",sig,65536,deadline)
            status=run(gpg+["--status-fd","1","--verify",str(sig),str(body)]).stdout.splitlines()
            valid=[line.split() for line in status if line.startswith("[GNUPG:] VALIDSIG ")]
            if len(valid)!=1 or len(valid[0])!=12 or valid[0][-1]!=FINGERPRINT or valid[0][9] not in ("8","9","10"):
                raise ValueError("Detached signature identity or digest")
            if any(re.match(r"\[GNUPG:\] (BADSIG|ERRSIG|EXPSIG|EXPKEYSIG|REVKEYSIG|KEYEXPIRED|SIGEXPIRED|NO_PUBKEY)\b",line) for line in status):
                raise ValueError("Signature status rejected")
            signatures.append({"artifact":ext,"sha256":row[ext+"_sha256"],"signature_sha256":sha(signed),
                "signing_fingerprint":valid[0][2],"primary_fingerprint":FINGERPRINT,"hash_algorithm":valid[0][9]})
        notices=[]
        with zipfile.ZipFile(work/"candidate.jar") as jar:
            entries=jar.infolist()
            if not 1<=len(entries)<=50000 or len({e.filename for e in entries})!=len(entries):
                raise ValueError("Archive inventory")
            for entry in entries:
                if entry.is_dir() or not re.fullmatch(r"(?:license|licence|notice|copying|copyright)(?:\.(?:txt|md))?",
                    entry.filename.rsplit("/",1)[-1],re.I): continue
                if len(notices)>=16 or not 0<entry.file_size<=65536: raise ValueError("Notice bounds")
                raw=jar.read(entry)
                text=raw.decode("utf-8",errors="strict")
                if len(raw)!=entry.file_size or any(ord(c)<32 and c not in "\t\r\n" for c in text):
                    raise ValueError("Notice encoding")
                notices.append({"member":entry.filename,"sha256":sha(raw),"bytes":len(raw),"text":text})
        if not notices: raise ValueError("No license notice observed")
        print("SMB_BC_UPGRADE_NOTICES "+json.dumps(notices,ensure_ascii=True),flush=True)
        advisory=osv([OLD,NEW],time.monotonic()+60)
        print("SMB_BC_UPGRADE_ADVISORY "+json.dumps(advisory),flush=True)
        if len(advisory)!=2 or {x["coordinate"] for x in advisory}!={":".join(OLD),":".join(NEW)}:
            raise ValueError("Advisory identity")
        new_hits=next(x["advisories"] for x in advisory if x["coordinate"]==":".join(NEW))
        print("SMB_BC_UPGRADE_RESULT "+json.dumps({"commit":os.environ["GITHUB_SHA"],"coordinate":":".join(NEW),
            "previous_coordinate":":".join(OLD),"jar_sha256":row["jar_sha256"],"pom_sha256":row["pom_sha256"],
            "jar_bytes":row["jar_bytes"],"key_origin":KEY_URL,"key_sha256":sha(key.read_bytes()),
            "primary_fingerprint":FINGERPRINT,"signatures":signatures,"publisher_key_continuity":True,
            "independent_identity_pin":False,"notice_files":len(notices),"direct_advisory_matches":len(new_hits),
            "effective_graph_resolved":False,"runtime_qualification":"not_run","dependency_adoption":False}),flush=True)
        if new_hits: raise ValueError("Candidate advisory review required")

if __name__=="__main__": main()
