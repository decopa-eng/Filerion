#!/usr/bin/env python3
"""Verify exact candidate JAR and source signatures against scoped public keys.
No keyserver lookup, trust-on-first-use, candidate execution, or adoption."""
import json
import base64
import hashlib
import os
import re
import subprocess
import tempfile
import time
from pathlib import Path
from probe_connect_candidate import fetch, sha, LIMIT
from probe_vault_streaming_fixture import EVIDENCE, EXPECTED

ROOT = Path(__file__).resolve().parents[1]
LEADS = ROOT/"docs/quality/VAULT-PUBLISHER-TRUST-LEADS.json"
PRIOR = ROOT/"docs/quality/VAULT-ORIGIN-52229154319.json"
FPR = re.compile(r"[A-F0-9]{40}")
GOOGLE_KEY = "https://dl.google.com/linux/linux_signing_key.pub"
SCOPES = {
    "com.google.crypto.tink:tink-android:1.24.0": ("73976C9C39C1479B84E2641A5A68A2249128E2C6","tink"),
    "com.google.code.gson:gson:2.13.2": ("C7BE5BCC9FEC15518CFDA882B0F3710FA64900E7","gson"),
    "com.google.errorprone:error_prone_annotations:2.41.0": ("EE0CA873074092F806F59B65D364ABAA39A47320","errorprone"),
}
AX = "androidx.annotation:annotation-jvm:1.8.2"
AX_SIGNER = "A5F483CD733A4EBAEA378B2AE88979FB9B30ACF2"
AX_PRIMARY = "EB4C1BFD4F042F6DDDCCEC917721F63BD38B4796"


def gpg(home,args):
    return subprocess.run(["gpg","--no-options","--homedir",str(home),"--batch","--no-tty",
        "--no-auto-key-retrieve","--disable-dirmngr","--status-fd","1",*args],
        capture_output=True,text=True,encoding="utf-8",errors="backslashreplace",timeout=25)


def read_google_key(path):
    p=subprocess.run(["curl","--disable","--noproxy","*","--fail","--silent","--show-error",
        "--proto","=https","--connect-timeout","10","--max-time","30","--max-filesize","131072",
        "--output",str(path),"--write-out","%{http_code}",GOOGLE_KEY],
        capture_output=True,text=True,timeout=35)
    if p.returncode or p.stdout.strip()!="200" or not path.is_file() or not 0<path.stat().st_size<=131072:
        raise ValueError("Google public key retrieval unavailable")
    return path.read_bytes()


def verify(home,sig,artifact,signer,primary):
    p=gpg(home,["--verify",str(sig),str(artifact)])
    statuses=[]
    valid=[]
    for line in p.stdout.splitlines():
        if not line.startswith("[GNUPG:] "):
            continue
        fields=line.split()[1:]
        if not fields:
            continue
        statuses.append(fields[0])
        if fields[0]=="VALIDSIG":
            if len(fields)<10 or not FPR.fullmatch(fields[1]):
                raise ValueError("Malformed VALIDSIG")
            valid.append({"signer":fields[1],"primary":fields[10] if len(fields)>10 else fields[1],
                "date":fields[2],"timestamp":fields[3],"hash_algorithm":fields[8]})
    forbidden={"BADSIG","ERRSIG","REVKEYSIG","KEYREVOKED","EXPSIG","SIGEXPIRED",
               "EXPKEYSIG","KEYEXPIRED","NO_PUBKEY","NODATA","FAILURE","ERROR"}
    scoped=len(valid)==1 and valid[0]["signer"]==signer and valid[0]["primary"]==primary
    strong=scoped and valid[0]["hash_algorithm"] in ("8","9","10") # SHA-256/384/512
    accepted=bool(p.returncode==0 and strong and "GOODSIG" in statuses and not forbidden.intersection(statuses))
    return {"signature_verified":accepted,"scoped_validsig_observed":scoped,
            "strong_hash":strong,"gpg_exit":p.returncode,"status_codes":statuses,
            "valid_signatures":valid,"expired_or_revoked":bool(
                {"EXPKEYSIG","KEYEXPIRED","EXPSIG","SIGEXPIRED","REVKEYSIG","KEYREVOKED"}.intersection(statuses)),
            "historical_observation_only":bool(scoped and not accepted)}


def primary_packet_fingerprint(raw):
    # OpenPGP v4 public-key packet fingerprint (SHA-1 mandated by its
    # identifier format, not a permitted artifact signature digest).
    # This is a diagnostic identifier, not a certification check.
    text=raw.decode("ascii")
    lines=text.splitlines()
    if not lines or lines[0]!="-----BEGIN PGP PUBLIC KEY BLOCK-----":
        raise ValueError("Public armor header")
    start=lines.index("")+1
    body=[]
    for line in lines[start:]:
        if line.startswith("=") or line.startswith("-----END "):
            break
        body.append(line)
    packet=base64.b64decode("".join(body),validate=True)
    if len(packet)<4 or packet[0]!=0x99:
        raise ValueError("Unexpected public packet header")
    size=int.from_bytes(packet[1:3],"big")
    if size<6 or len(packet)<3+size or packet[3]!=4:
        raise ValueError("Unexpected v4 public packet")
    return hashlib.sha1(packet[:3+size]).hexdigest().upper()


def inspect_key(home,key,primary,signer):
    # --show-keys inspects the supplied file rather than selecting a key
    # by a fingerprint from an imported keyring. In particular it records
    # the primary and subkey identities even if import rejects certifications.
    shown=gpg(home,["--with-colons","--fingerprint","--fingerprint",
                    "--show-keys",str(key)])
    def parse(output):
        result=[]
        kind=None
        for line in output.splitlines():
            fields=line.split(":")
            if fields[0] in ("pub","sub"):
                kind=fields[0]
            elif fields[0]=="fpr" and len(fields)>9 and kind:
                if FPR.fullmatch(fields[9]):
                    result.append({"kind":kind,"fingerprint":fields[9]})
                kind=None
        return result
    before=parse(shown.stdout)
    imported=gpg(home,["--import",str(key)])
    listed=gpg(home,["--with-colons","--fingerprint","--fingerprint","--list-keys"])
    after=parse(listed.stdout)
    def scoped(keys):
        return ([x["fingerprint"] for x in keys if x["kind"]=="pub"]==[primary]
                and signer in [x["fingerprint"] for x in keys])
    diagnostics={"packet_fingerprint":primary_packet_fingerprint(key.read_bytes()),
                 "show_exit":shown.returncode,"shown_fingerprints":before,
                 "import_exit":imported.returncode,
                 "import_status":[x.split()[1] for x in imported.stdout.splitlines()
                                  if x.startswith("[GNUPG:] ") and len(x.split())>1],
                 "list_exit":listed.returncode,"imported_fingerprints":after,
                 "show_stderr":shown.stderr[-1200:],"import_stderr":imported.stderr[-1200:],
                 "list_stderr":listed.stderr[-1200:]}
    ok=(diagnostics["packet_fingerprint"]==primary and shown.returncode==0 and
        imported.returncode==0 and listed.returncode==0 and scoped(before) and scoped(after))
    return ok,diagnostics


def main():
    if (os.environ.get("GITHUB_REPOSITORY"),os.environ.get("GITHUB_REF"),os.environ.get("RUNNER_ENVIRONMENT"))!=(
        "decopa-eng/Filerion","refs/heads/main","github-hosted"):
        raise SystemExit("Designated disposable public runner only")
    graph=json.loads(EVIDENCE.read_text())
    prior=json.loads(PRIOR.read_text())
    leads=json.loads(LEADS.read_text())
    if (graph["run_id"]!=52221546696 or graph["conclusion"]!="success" or
        prior["run_id"]!=52229154319 or prior["conclusion"]!="success" or
        leads["commit"]!="b3fac68c14e7348afc85091e31f10d220272567d" or
        {r["coordinate"] for r in graph["records"]}!=EXPECTED):
        raise ValueError("Evidence mismatch")
    previous={r["coordinate"]:r for r in prior["records"]}
    previous_run=json.loads((ROOT/"docs/quality/VAULT-PUBLISHER-52230953851.json").read_text())
    if previous_run["run_id"]!=52230953851 or previous_run["verified_binary_and_source_pairs"]!=0:
        raise ValueError("Previous publisher observation")
    old={x["coordinate"]:x for x in previous_run["artifacts"]}
    if set(old)!=EXPECTED:
        raise ValueError("Previous publisher inventory")
    deadline=time.monotonic()+300
    results=[]
    with tempfile.TemporaryDirectory(prefix="filerion-vault-publisher-") as tmp:
        work=Path(tmp)
        for i,row in enumerate(graph["records"]):
            coordinate=row["coordinate"]
            if coordinate not in SCOPES:
                # Preserve the strict rejected AndroidX historical signatures
                # and unresolved JSR305 without redundant retrieval.
                results.append(old[coordinate])
                continue
            signer,name=SCOPES.get(coordinate,(AX_SIGNER,"androidx"))
            primary=AX_PRIMARY if coordinate==AX else signer
            if previous[coordinate]["detached_signature"]["issuer_fingerprints"]!=[signer]:
                raise ValueError("Issuer evidence drift")
            home=work/("gnupg-"+name);home.mkdir(mode=0o700)
            diagnostics=None
            try:
                key=work/(name+".asc")
                raw=(ROOT/"docs/research/vault-publisher-keys"/(name+".asc")).read_bytes()
                if not 0<len(raw)<=65536:
                    raise ValueError("Public key bound")
                key.write_bytes(raw)
                ok,diagnostics=inspect_key(home,key,primary,signer)
                if not ok:
                    raise ValueError("Public key certification/import/listing not accepted")
                observations=[]
                for suffix,expected_hash,expected_size in [
                    (".jar",row["sha256"],row["bytes"]),
                    ("-sources.jar",row["source_archive"]["sha256"],row["source_archive"]["bytes"])]:
                    artifact=work/(name+suffix)
                    sig=work/(name+suffix+".asc")
                    data=fetch(row["origin"]+suffix,artifact,LIMIT,deadline)
                    if (len(data),sha(data))!=(expected_size,expected_hash):
                        raise ValueError("Pinned artifact drift")
                    try:
                        signed=fetch(row["origin"]+suffix+".asc",sig,65536,deadline)
                    except ValueError as exc:
                        observations.append({"artifact":suffix,"status":"signature_unavailable",
                                             "reason":str(exc)[:180],"signature_verified":False})
                        continue
                    if suffix==".jar" and sha(signed)!=previous[coordinate]["detached_signature"]["signature_sha256"]:
                        raise ValueError("Detached signature drift")
                    observations.append({"artifact":suffix,"artifact_sha256":expected_hash,
                        "signature_sha256":sha(signed),**verify(home,sig,artifact,signer,primary)})
                item={"coordinate":coordinate,"status":"observed","key_sha256":sha(raw),
                      "signer":signer,"primary":primary,"observations":observations,
                      "key_diagnostics":diagnostics,
                      "both_signatures_verified":len(observations)==2 and all(x.get("signature_verified") for x in observations)}
            except (ValueError,subprocess.TimeoutExpired) as exc:
                item={"coordinate":coordinate,"status":"unavailable_or_rejected","reason":str(exc)[:200],
                      "key_diagnostics":diagnostics,"both_signatures_verified":False}
            results.append(item)
            print("VAULT_PUBLISHER_ARTIFACT "+json.dumps(item),flush=True)
    print("VAULT_PUBLISHER_RESULT "+json.dumps({"commit":os.environ["GITHUB_SHA"],"artifacts":results,
        "verified_binary_and_source_pairs":sum(x.get("both_signatures_verified",False) for x in results),
        "reused_publisher_run":52230953851,"full_closure":False,"license_clearance":False,"dependency_adoption":False,
        "candidate_executed":False}),flush=True)


if __name__=="__main__":
    main()
