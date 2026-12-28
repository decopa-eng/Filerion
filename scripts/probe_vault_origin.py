#!/usr/bin/env python3
"""Match exact published Vault source files against pinned upstream snapshots.
Passive observations only; no extraction to filesystem, build or key trust."""
import hashlib
import difflib
import json
import os
import re
import subprocess
import tarfile
import tempfile
import time
import zipfile
from pathlib import Path
from probe_connect_candidate import fetch, sha, LIMIT
from probe_vault_streaming_fixture import EVIDENCE, EXPECTED
from probe_vault_notices import inventory

ROOT = Path(__file__).resolve().parents[1]
TINK = "com.google.crypto.tink:tink-android:1.24.0"
GSON = "com.google.code.gson:gson:2.13.2"
ERROR = "com.google.errorprone:error_prone_annotations:2.41.0"
ANDROIDX = "androidx.annotation:annotation-jvm:1.8.2"
JSR = "com.google.code.findbugs:jsr305:3.0.2"
SPECS = {
    TINK: ("tink-crypto/tink-java", "e0367100a393d8d08bdd9a24a3c33d9d3fa1001b", "src/main/java/"),
    GSON: ("google/gson", "686fad782d969d8f15c7581a5435a208b810caa7", "gson/src/main/java/"),
    ERROR: ("google/error-prone", "d6539d63084b7f366a58bdcafbb889cf897b5297", "annotations/src/main/java/"),
}
AX_COMMIT = "5a50de555336ab8cf837fd0ddd32febb2cc85f74"
AX_URL = "https://android.googlesource.com/platform/frameworks/support/+archive/" + AX_COMMIT + "/annotation/annotation/src.tar.gz"
JSR_URL = "https://storage.googleapis.com/google-code-archive-source/v2/code.google.com/jsr-305/source-archive.zip"
MAX_ARCHIVE = 32 * 1024 * 1024
MAX_MEMBER = 2 * 1024 * 1024
MAX_UPSTREAM_MEMBERS = 80000
MAX_EXPANDED = 256 * 1024 * 1024


def download(url, dest, deadline):
    allowed = {AX_URL, JSR_URL} | {
        "https://codeload.github.com/" + repo + "/zip/" + commit
        for repo, commit, _ in SPECS.values()
    }
    if url not in allowed or deadline <= time.monotonic()+1:
        raise ValueError("Upstream origin or time budget")
    p = subprocess.run(["curl","--disable","--noproxy","*","--fail","--silent",
        "--show-error","--proto","=https","--connect-timeout","10","--max-time","40",
        "--max-filesize",str(MAX_ARCHIVE),"--output",str(dest),"--write-out","%{http_code}",url],
        capture_output=True,text=True,timeout=min(45,deadline-time.monotonic()))
    if p.returncode or p.stdout.strip() != "200" or not dest.is_file() or not 0 < dest.stat().st_size <= MAX_ARCHIVE:
        return {"status":"unavailable","http":p.stdout.strip(),"exit_code":p.returncode}
    return {"status":"retrieved","archive_bytes":dest.stat().st_size,"archive_sha256":sha(dest.read_bytes())}


def safe_name(name):
    return bool(name and len(name)<=1024 and not name.startswith("/") and "\\" not in name
                and ".." not in name.split("/") and not any(ord(c)<32 for c in name))


def bounded_hash(stream, size):
    if not 0 < size <= MAX_MEMBER:
        raise ValueError("Source file size")
    data = stream.read(size+1)
    if len(data)!=size:
        raise ValueError("Source member length")
    return sha(data)


def published_sources(path):
    with zipfile.ZipFile(path) as archive:
        members=inventory(archive)
        result={}
        for m in members:
            if m.is_dir() or not m.filename.endswith((".java",".kt")):
                continue
            with archive.open(m) as inp:
                result[m.filename]=bounded_hash(inp,m.file_size)
        if not result:
            raise ValueError("No published sources")
        return result


def upstream_zip(path, root, names, suffix=False):
    # Exact root comparison for pinned Git commits. For the historical
    # Google Code archive, suffix matches are only historical leads.
    with zipfile.ZipFile(path) as archive:
        members=archive.infolist()
        if (not 0<len(members)<=MAX_UPSTREAM_MEMBERS or
            len({m.filename for m in members})!=len(members) or
            sum(m.file_size for m in members)>MAX_EXPANDED):
            raise ValueError("Upstream ZIP bound")
        matches={n:[] for n in names}
        license_leads=[]
        for m in members:
            if not safe_name(m.filename) or m.flag_bits & 1:
                raise ValueError("Upstream ZIP member")
            if m.is_dir():
                continue
            if suffix and m.filename.rsplit("/",1)[-1].lower() in ("license","license.txt","copying","copying.txt"):
                if 0<m.file_size<=65536 and len(license_leads)<64:
                    with archive.open(m) as inp:
                        raw=inp.read(m.file_size+1)
                    if len(raw)!=m.file_size:
                        raise ValueError("License member length")
                    license_leads.append({"member":m.filename,"sha256":sha(raw),
                                          "text":raw.decode("utf-8",errors="replace")})
            if not m.filename.endswith((".java",".kt")):
                continue
            if suffix:
                keys=[n for n in names if m.filename.endswith("/"+n)]
            else:
                key=m.filename[len(root):] if m.filename.startswith(root) else None
                keys=[key] if key in matches else []
            if not keys:
                continue
            with archive.open(m) as inp:
                h=bounded_hash(inp,m.file_size)
            for key in keys:
                if len(matches[key])>=128:
                    raise ValueError("Too many historical source matches")
                matches[key].append({"path":m.filename,"sha256":h})
        return matches,license_leads


def androidx_tar(path,names):
    matches={n:[] for n in names}
    total=0
    seen=set()
    with tarfile.open(path,"r:gz") as archive:
        for m in archive:
            name=m.name.removeprefix("./")
            total+=m.size
            if len(seen)>=MAX_UPSTREAM_MEMBERS or total>MAX_EXPANDED or not safe_name(name) or name in seen:
                raise ValueError("Upstream TAR bound")
            seen.add(name)
            if not m.isfile():
                continue
            # Maven multiplatform archive omits the Kotlin source-set root.
            # Preserve the real path; do not normalize file bytes or guess
            # matches by basename. Only known explicit source-set layouts.
            parts=name.split("/")
            key=name
            if len(parts)>=3 and parts[0] in ("commonMain","jvmMain") and parts[1]=="kotlin":
                key="/".join([parts[0]]+parts[2:])
            if key not in matches:
                continue
            inp=archive.extractfile(m)
            if inp is None:
                raise ValueError("Source member unavailable")
            with inp:
                matches[key].append({"path":name,"sha256":bounded_hash(inp,m.size)})
    return matches,[]


def compare(published, observed):
    result=[]
    for name,digest in sorted(published.items()):
        candidates=observed.get(name,[])
        exact=[p["path"] for p in candidates if p["sha256"]==digest]
        result.append({"member":name,"sha256":digest,"exact_paths":exact,
                       "different_paths":[p["path"] for p in candidates if p["sha256"]!=digest]})
    return result


def signature_lead(row, work, home, deadline):
    # Inspect detached signature packets only. Issuer fingerprints are
    # self-asserted metadata until a trusted public key verifies them.
    sig=work/"signature.asc"
    try:
        raw=fetch(row["origin"]+".jar.asc",sig,65536,deadline)
    except (ValueError,subprocess.TimeoutExpired) as exc:
        return {"status":"unavailable","reason":str(exc)[:200]}
    p=subprocess.run(["gpg","--no-options","--homedir",str(home),"--batch","--no-tty",
        "--no-auto-key-retrieve","--disable-dirmngr","--list-packets",str(sig)],
        capture_output=True,text=True,timeout=20)
    if len(p.stdout)>65536:
        raise ValueError("Signature packet bound")
    fingerprints=sorted(set(re.findall(r"issuer fpr v[456] ([A-Fa-f0-9]{40,64})",p.stdout)))
    return {"status":"packet_observed" if p.returncode==0 else "unparsed",
            "signature_sha256":sha(raw),"issuer_fingerprints":fingerprints,
            "cryptographic_signature_verified":False,"publisher_trust_verified":False}


def residual_tink(source, upstream, mapping):
    """Inspect only unresolved sources. Generated markers and matching
    schema names are leads, not generated-source equivalence."""
    pending=[m for m in mapping if not m["exact_paths"]]
    if len(pending)>300:
        raise ValueError("Residual source bound")
    generated=[]
    changed=[]
    other=[]
    with zipfile.ZipFile(source) as published, zipfile.ZipFile(upstream) as tree:
        paths=set(tree.namelist())
        for entry in pending:
            name=entry["member"]
            member=published.getinfo(name)
            with published.open(member) as inp:
                raw=inp.read(MAX_MEMBER+1)
            if len(raw)!=member.file_size or sha(raw)!=entry["sha256"]:
                raise ValueError("Residual source drift")
            text=raw.decode("utf-8",errors="strict")
            if name.startswith("com/google/crypto/tink/proto/"):
                head="\n".join(text.splitlines()[:20])
                marker=bool(re.search(r"Generated by the protocol buffer compiler",head,re.I))
                match=re.search(r"(?m)^// source: ([^\r\n]+)$",head)
                schema=match.group(1).strip() if match else None
                if schema and not safe_name(schema):
                    raise ValueError("Generated schema path")
                candidates=sorted(p for p in paths if schema and p.endswith("/"+schema))
                generated.append({"member":name,"sha256":entry["sha256"],
                                  "generated_marker":marker,"schema":schema,
                                  "upstream_schema_paths":candidates})
            elif len(entry["different_paths"])==1:
                path=entry["different_paths"][0]
                original=tree.getinfo(path)
                if not 0<original.file_size<=MAX_MEMBER:
                    raise ValueError("Upstream diff bound")
                with tree.open(original) as inp:
                    old=inp.read(MAX_MEMBER+1)
                if len(old)!=original.file_size:
                    raise ValueError("Upstream diff size")
                diff="\n".join(difflib.unified_diff(old.decode("utf-8",errors="strict").splitlines(),
                    text.splitlines(),fromfile=path,tofile=name,n=2,lineterm=""))
                if len(diff)>65536:
                    raise ValueError("Residual diff bound")
                changed.append({"member":name,"published_sha256":entry["sha256"],
                    "upstream_sha256":sha(old),"diff":diff})
            else:
                other.append({"member":name,"sha256":entry["sha256"],
                    "template_paths":sorted(p for p in paths if p.endswith("/"+name+".templ"))})
    return {"generated_namespace_files":len(generated),
            "generated_marker_count":sum(x["generated_marker"] for x in generated),
            "schema_path_match_count":sum(bool(x["upstream_schema_paths"]) for x in generated),
            "generated":generated,"different_sources":changed,"other_missing":other,
            "generated_source_equivalence":False}


def main():
    if (os.environ.get("GITHUB_REPOSITORY"),os.environ.get("GITHUB_REF"),os.environ.get("RUNNER_ENVIRONMENT"))!=(
        "decopa-eng/Filerion","refs/heads/main","github-hosted"):
        raise SystemExit("Designated disposable public runner only")
    evidence=json.loads(EVIDENCE.read_text())
    rows=evidence["records"]
    if evidence["conclusion"]!="success" or evidence["run_id"]!=52221546696 or len(rows)!=5 or {r["coordinate"] for r in rows}!=EXPECTED:
        raise ValueError("Missing exact graph evidence")
    prior=json.loads((ROOT/"docs/quality/VAULT-ORIGIN-52229154319.json").read_text())
    if prior["conclusion"]!="success" or prior["run_id"]!=52229154319 or prior["commit"]!="6fe0d7b13c89717d1af4ff27dd95f1ba7e138e80":
        raise ValueError("Missing exact previous origin evidence")
    previous={x["coordinate"]:x for x in prior["records"]}
    if set(previous)!=EXPECTED:
        raise ValueError("Previous origin inventory")
    # Only AndroidX path correction and Tink generated/changed source
    # inspection. Reuse prior Gson, JSR305, Error Prone and packet evidence.
    rows=[r for r in rows if r["coordinate"] in (ANDROIDX,TINK)]
    deadline=time.monotonic()+200
    summaries=[]
    with tempfile.TemporaryDirectory(prefix="filerion-vault-origin-") as tmp:
        work=Path(tmp)
        home=work/"gnupg";home.mkdir(mode=0o700)
        for i,row in enumerate(rows):
            coord=row["coordinate"]
            source=work/(str(i)+"-sources.jar")
            raw=fetch(row["origin"]+"-sources.jar",source,LIMIT,deadline)
            if (len(raw),sha(raw))!=(row["source_archive"]["bytes"],row["source_archive"]["sha256"]):
                raise ValueError("Published source drift")
            published=published_sources(source)
            target=work/(str(i)+"-upstream")
            if coord in SPECS:
                repo,commit,root=SPECS[coord]
                url="https://codeload.github.com/"+repo+"/zip/"+commit
                origin={"kind":"pinned_git_commit","commit":commit,"url":url}
                observed=download(url,target,deadline)
                matches,licenses=upstream_zip(target,repo.split("/")[1]+"-"+commit+"/"+root,published) if observed["status"]=="retrieved" else ({},[])
            elif coord==ANDROIDX:
                origin={"kind":"official_release_range_end","commit":AX_COMMIT,"url":AX_URL}
                observed=download(AX_URL,target,deadline)
                matches,licenses=androidx_tar(target,published) if observed["status"]=="retrieved" else ({},[])
            elif coord==JSR:
                origin={"kind":"historical_archive_not_exact_release","url":JSR_URL}
                observed=download(JSR_URL,target,deadline)
                matches,licenses=upstream_zip(target,"",published,True) if observed["status"]=="retrieved" else ({},[])
            else:
                raise ValueError("Unexpected coordinate")
            mapping=compare(published,matches)
            exact=sum(bool(x["exact_paths"]) for x in mapping)
            changed=sum(not x["exact_paths"] and bool(x["different_paths"]) for x in mapping)
            missing=len(mapping)-exact-changed
            prior_row=previous[coord]
            if (prior_row["published_source_sha256"]!=row["source_archive"]["sha256"] or
                prior_row["binary_sha256"]!=row["sha256"]):
                raise ValueError("Prior artifact drift")
            # Gitiles generates a gzip container on demand. Preserve both
            # transport hashes without equating them to source file identity.
            # A changed ZIP (Tink) remains an explicit hard failure.
            if observed["status"]=="retrieved":
                observed["previous_archive_sha256"]=prior_row["retrieval"]["archive_sha256"]
                observed["archive_container_changed"]=observed["archive_sha256"]!=observed["previous_archive_sha256"]
                if observed["archive_container_changed"] and coord!=ANDROIDX:
                    raise ValueError("Pinned ZIP archive drift")
                if coord==ANDROIDX:
                    observed["comparison_basis"]="exact_published_source_member_sha256"
                    observed["previous_container_equivalence"]="not_established"
                # Never treat a remapped path or archive retrieval as a match:
                # compare() requires identical published file hashes.
            sig=prior_row["detached_signature"]
            residual=residual_tink(source,target,mapping) if coord==TINK and observed["status"]=="retrieved" else None
            item={"coordinate":coord,"residual":residual,"published_source_sha256":row["source_archive"]["sha256"],
                  "binary_sha256":row["sha256"],"origin":origin,"retrieval":observed,
                  "source_files":len(mapping),"exact_matches":exact,"different":changed,
                  "missing":missing,"mapping":mapping,"historical_license_leads":licenses,
                  "detached_signature":sig,"binary_source_equivalence":False,
                  "publisher_trust_verified":False,"license_clearance":False}
            print("VAULT_ORIGIN_RESIDUAL_ARTIFACT "+json.dumps(item,ensure_ascii=True),flush=True)
            summaries.append({k:item[k] for k in ("coordinate","origin","retrieval","source_files",
                                                  "exact_matches","different","missing","detached_signature")})
    print("VAULT_ORIGIN_RESIDUAL_RESULT "+json.dumps({"commit":os.environ["GITHUB_SHA"],"artifacts":summaries,
          "reused_origin_run":52229154319,"signature_packets_reused":True,
          "publisher_trust_verified":False,"license_clearance":False,"binary_source_equivalence":False,
          "candidate_executed":False,"dependency_adoption":False}),flush=True)


if __name__=="__main__":
    main()
