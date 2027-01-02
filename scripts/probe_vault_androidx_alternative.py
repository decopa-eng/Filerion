#!/usr/bin/env python3
"""Passive alternative stable AndroidX release review. No dependency execution.
Trust only official Jetpack full signing fingerprints; no keyserver identity."""
import io
import json
import os
import re
import subprocess
import tempfile
import time
import zipfile
from pathlib import Path
from probe_vault_publisher import ROOT, fetch, sha, verify, gpg, LIMIT
from probe_vault_certified_keys import parse_listing
from probe_vault_scoped_key_status import verify_scoped, self_test

VERSION = "1.10.0"
COORDINATE = "androidx.annotation:annotation-jvm:" + VERSION
BASE = "https://dl.google.com/dl/android/maven2/androidx/annotation/annotation-jvm/" + VERSION + "/annotation-jvm-" + VERSION
PINS = ("8461EFA0E74ABAE010DE66994EB27DB2A3B88B8B",
        "A5F483CD733A4EBAEA378B2AE88979FB9B30ACF2",
        "0F06FF86BEEAF4E71866EE5232EE5355A6BC6E42",
        "0E225917414670F4442C250DFD533C07C264648F")
OLD = ROOT / "docs/quality/VAULT-ANDROIDX-CERTIFICATE-53284610720.json"
FIRST = ROOT / "docs/quality/VAULT-ANDROIDX-ALTERNATIVE-53285605118.json"

def issuer(home, signature):
    p = gpg(home, ["--list-packets", str(signature)])
    # An issuer is a selection hint, never a trust anchor.
    found = set(re.findall(r"issuer fpr v[45] ([0-9A-Fa-f]{40})(?![0-9A-Fa-f])", p.stdout+p.stderr))
    candidates = {x.upper() for x in found}
    if p.returncode or len(candidates) != 1 or not candidates <= set(PINS):
        raise ValueError("No unique official full issuer fingerprint")
    return next(iter(candidates))

def cert(home, pin):
    path = home/"certificate.asc"
    url = "https://keyserver.ubuntu.com/pks/lookup?op=get&search=0x"+pin
    p = subprocess.run(["curl","--disable","--noproxy","*","--fail","--silent","--show-error",
        "--proto","=https","--connect-timeout","5","--max-time","20","--max-filesize","262144",
        "--output",str(path),"--write-out","%{http_code}",url],
        capture_output=True,text=True,timeout=25)
    if p.returncode or p.stdout.strip()!="200" or not path.is_file() or not 0<path.stat().st_size<=262144:
        raise ValueError("Full certificate unavailable")
    raw=path.read_bytes()
    if not raw.startswith(b"-----BEGIN PGP PUBLIC KEY BLOCK-----"):
        raise ValueError("Certificate armor")
    shown=gpg(home,["--with-colons","--fingerprint","--fingerprint","--show-keys",str(path)])
    primaries,subkeys,_=parse_listing(shown.stdout)
    if shown.returncode or len(primaries)!=1 or pin not in primaries+subkeys:
        raise ValueError("Certificate scope mismatch")
    imported=gpg(home,["--import",str(path)])
    listed=gpg(home,["--with-colons","--fingerprint","--fingerprint","--list-keys"])
    after=parse_listing(listed.stdout)
    if imported.returncode or listed.returncode or after[0]!=primaries or pin not in after[0]+after[1] or not after[2]:
        raise ValueError("No usable certified key")
    return primaries[0],sha(raw)

def inventory(raw):
    with zipfile.ZipFile(io.BytesIO(raw)) as jar:
        infos=jar.infolist()
        if len(infos)>4096 or len({i.filename for i in infos})!=len(infos):
            raise ValueError("Archive members")
        if sum(i.file_size for i in infos)>16*1024*1024:
            raise ValueError("Archive expanded size")
        return {"members":len(infos),"classes":sum(i.filename.endswith(".class") for i in infos),
            "source_files":sum(i.filename.endswith((".java",".kt")) for i in infos),
            "notice_members":[i.filename for i in infos if any(x in i.filename.upper() for x in ("LICENSE","NOTICE","COPYING"))]}

def main():
    if (os.environ.get("GITHUB_REPOSITORY"),os.environ.get("GITHUB_REF"),os.environ.get("RUNNER_ENVIRONMENT"))!=(
        "decopa-eng/Filerion","refs/heads/main","github-hosted"):
        raise SystemExit("Designated disposable public runner only")
    old=json.loads(OLD.read_text())
    if old["run_id"]!=53284610720 or old["verified_binary_and_source_pairs"]!=4:
        raise ValueError("Prior receipt")
    first=json.loads(FIRST.read_text())
    if first["run_id"]!=53285605118 or first["conclusion"]!="success" or first["candidate"]["coordinate"]!=COORDINATE:
        raise ValueError("Alternative receipt")
    prior={x["artifact"]:x for x in first["candidate"]["observations"]}
    fixtures=self_test()
    deadline=time.monotonic()+180
    result={"coordinate":COORDINATE,"both_signatures_verified":False,"observations":[]}
    with tempfile.TemporaryDirectory(prefix="filerion-androidx-alternative-") as d:
        work=Path(d)
        work.chmod(0o700)
        try:
            pom=fetch(BASE+".pom",work/"artifact.pom",65536,deadline)
            from probe_connect_candidate import parse_pom
            result["pom"]=parse_pom(pom,tuple(COORDINATE.split(":")))
            result["pom_sha256"]=sha(pom)
            if result["pom_sha256"]!=first["candidate"]["pom_sha256"]:
                raise ValueError("POM drift")
            for idx,suffix in enumerate((".jar","-sources.jar")):
                home=work/str(idx)
                home.mkdir(mode=0o700)
                file=home/("artifact"+suffix)
                sig=home/("artifact"+suffix+".asc")
                raw=fetch(BASE+suffix,file,LIMIT,deadline)
                signature=fetch(BASE+suffix+".asc",sig,65536,deadline)
                before=prior[suffix]
                if (sha(raw),sha(signature),len(raw))!=(before["artifact_sha256"],before["signature_sha256"],before["bytes"]):
                    raise ValueError("Exact artifact/signature drift")
                pin=issuer(home,sig)
                primary,certificate_sha256=cert(home,pin)
                if certificate_sha256!=before["certificate_sha256"]:
                    raise ValueError("Certificate changed; independent review required")
                result["observations"].append({"artifact":suffix,"artifact_sha256":sha(raw),
                    "bytes":len(raw),"signature_sha256":sha(signature),"certificate_sha256":certificate_sha256,
                    "inventory":inventory(raw),**verify_scoped(home,sig,file,pin,primary)})
            result["both_signatures_verified"]=len(result["observations"])==2 and all(
                o["signature_verified"] for o in result["observations"])
        except (ValueError,subprocess.TimeoutExpired,zipfile.BadZipFile) as exc:
            result["reason"]=str(exc)[:180]
    print("VAULT_ANDROIDX_ALTERNATIVE_RESULT "+json.dumps({"commit":os.environ["GITHUB_SHA"],
        "candidate":result,"scoped_key_guard_fixtures":fixtures,"old_graph_unchanged":True,"dependency_adoption":False,
        "license_clearance":False,"candidate_executed":False}),flush=True)

if __name__=="__main__":
    main()
