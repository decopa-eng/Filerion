#!/usr/bin/env python3
"""Bounded actual license-text leads; never execute or extract archives."""
import hashlib
import json
import os
import subprocess
import tempfile
import time
import zipfile
from pathlib import Path
from probe_candidate_origin_license import BASE, ROOT, LEAD, fetch, tasks
from probe_candidate_license_parents import classify
from probe_toolchain import verify_sha, digest

MAX_ARCHIVE=32_000_000
MAX_MEMBER=1_000_000
MAX_TEXT_TOTAL=8_000_000
MAX_DOWNLOAD_TOTAL=160_000_000


def text_state(data):
    try:
        text=data.decode("utf-8-sig")
    except UnicodeDecodeError:
        return "undecodable_utf8"
    if not text.strip():
        return "empty_text"
    if any(ord(c)<32 and c not in "\t\r\n\f" or 127<=ord(c)<=159 for c in text):
        return "control_characters"
    return "utf8_text_candidate"


def inspect_archive(path):
    with zipfile.ZipFile(path) as z:
        members=z.infolist()
        if not 1<=len(members)<=50000 or len({m.filename for m in members})!=len(members):
            raise ValueError("Archive member inventory")
        rows=[]
        total=0
        for m in members:
            name=m.filename
            if (not name or len(name)>1024 or name.startswith("/") or "\\" in name or
                    ".." in name.split("/") or any(ord(c)<32 for c in name)):
                raise ValueError("Invalid archive member")
            if m.is_dir():
                continue
            leaf=name.rsplit("/",1)[-1]
            # Also consider files in explicitly named license/notice directories.
            if not (LEAD.fullmatch(leaf) or any(LEAD.fullmatch(p) for p in name.split("/")[:-1])):
                continue
            if len(rows)>=128 or not 0<=m.file_size<=MAX_MEMBER:
                raise ValueError("License member budget")
            total+=m.file_size
            if total>MAX_TEXT_TOTAL:
                raise ValueError("License text aggregate budget")
            kind=next(k for k,v in classify([{"member":name}]).items() if v)
            with z.open(m) as stream:
                data=stream.read(MAX_MEMBER+1)
            if len(data)!=m.file_size:
                raise ValueError("License member length mismatch")
            state="binary_name" if kind=="binary_name_leads" else text_state(data)
            rows.append({"member":name,"bytes":len(data),"sha256":hashlib.sha256(data).hexdigest(),
                         "filename_kind":kind,"content_state":state})
        return rows


def fetch_optional_source(url,path,deadline):
    remaining=deadline-time.monotonic()
    if remaining<1 or not url.startswith(BASE+"/") or not url.endswith("-sources.jar"):
        raise ValueError("Source request origin/budget")
    cmd=["curl","--disable","--fail","--silent","--show-error","--proto","=https",
         "--connect-timeout","10","--max-time","30","--retry","2","--retry-max-time","60",
         "--max-filesize",str(MAX_ARCHIVE),"--output",str(path),"--write-out","%{http_code}",url]
    result=subprocess.run(cmd,capture_output=True,text=True,timeout=min(90,remaining))
    status=result.stdout.strip()
    if result.returncode==22 and status=="404":
        path.unlink(missing_ok=True)
        return False
    if result.returncode or status!="200" or not path.is_file() or not 0<path.stat().st_size<=MAX_ARCHIVE:
        raise ValueError("Source retrieval failed: HTTP "+status)
    return True


def self_test():
    assert text_state(b"Apache License\n")== "utf8_text_candidate"
    assert text_state(b"\xff")== "undecodable_utf8"
    assert text_state(b"\x00x")== "control_characters"
    assert text_state(b" \n")== "empty_text"
    with tempfile.TemporaryDirectory() as tmp:
        p=Path(tmp)/"test.jar"
        with zipfile.ZipFile(p,"w") as z:
            z.writestr("META-INF/LICENSE","text")
            z.writestr("META-INF/LICENSES/NOTICE.txt","notice")
            z.writestr("org/example/LICENSE.class",b"\xca\xfe\xba\xbe")
        result=inspect_archive(p)
        assert len(result)==3 and [r["content_state"] for r in result]==[
            "utf8_text_candidate","utf8_text_candidate","binary_name"]
        assert result[0]["sha256"]==hashlib.sha256(b"text").hexdigest()
        for name,data in (("../LICENSE",b"x"),("LICENSE",b"x"*(MAX_MEMBER+1))):
            with zipfile.ZipFile(p,"w") as z:
                z.writestr(name,data)
            try:
                inspect_archive(p)
            except ValueError:
                continue
            raise AssertionError("Invalid archive accepted")
    print("LICENSE_TEXT_FIXTURES 8 passed",flush=True)


def main():
    if (os.environ.get("GITHUB_REPOSITORY"),os.environ.get("GITHUB_REF"),os.environ.get("RUNNER_ENVIRONMENT"))!=("decopa-eng/Filerion","refs/heads/main","github-hosted"):
        raise SystemExit("Designated disposable public runner only")
    self_test()
    folder=ROOT/"docs/research/experiments"
    base=json.loads((folder/"UTP-LISTENER-RUN-084.json").read_text())
    origin=json.loads((folder/"CANDIDATE-ORIGIN-RUN-088.json").read_text())
    parent=json.loads((folder/"CANDIDATE-LICENSE-PARENTS-RUN-090.json").read_text())
    planned=tasks(base)
    coords={c for c,_ in planned}
    missing=set(origin["no_jar_name_leads"])
    if (origin["run"]!="RUN-088" or origin["conclusion"]!="success" or
            parent["run"]!="RUN-090" or parent["conclusion"]!="success" or
            len(parent["observations"])!=21 or len(missing)!=12 or not missing<=coords):
        raise ValueError("Missing origin or parent evidence")
    by_parent={r["coordinate"]:r for r in parent["observations"]}
    if set(by_parent)!=coords or any(r["status"]!="literal_chain_complete" for r in by_parent.values()):
        raise ValueError("Parent coverage mismatch")
    deadline=time.monotonic()+360
    total=0
    outcomes=[]
    with tempfile.TemporaryDirectory(prefix="filerion-license-text-") as tmp:
        for i,(c,files) in enumerate(planned):
            g,a,v=c.split(":")
            stem=a+"-"+v
            name=stem+".jar"
            directory=Path(tmp)/str(i)
            directory.mkdir()
            path=directory/name
            url=f"{BASE}/{g.replace('.','/')}/{a}/{v}/{name}"
            fetch(url,path,MAX_ARCHIVE,deadline)
            verify_sha(path,files[name])
            total+=path.stat().st_size
            if total>MAX_DOWNLOAD_TOTAL:
                raise ValueError("Download aggregate budget")
            binary=inspect_archive(path)
            old_leads=by_parent[c]["text_name_candidates"]+by_parent[c]["binary_name_leads"]+by_parent[c]["unknown_name_leads"]
            old={r["member"]:r["sha256"] for r in old_leads}
            fresh={r["member"]:r["sha256"] for r in binary}
            if any(fresh.get(n)!=h for n,h in old.items()):
                raise ValueError("Pinned JAR license lead drift")
            source={"status":"not_requested","independent_trust":False}
            if c in missing:
                name=stem+"-sources.jar"
                path=directory/name
                url=f"{BASE}/{g.replace('.','/')}/{a}/{v}/{name}"
                if fetch_optional_source(url,path,deadline):
                    total+=path.stat().st_size
                    if total>MAX_DOWNLOAD_TOTAL:
                        raise ValueError("Download aggregate budget")
                    source={"status":"first_same_origin_observation","url":url,
                            "bytes":path.stat().st_size,"sha256_observed":digest(path),
                            "leads":inspect_archive(path),"independent_trust":False}
                else:
                    source={"status":"explicit_http_404","url":url,"independent_trust":False}
            row={"coordinate":c,"binary_sha256":files[stem+".jar"],
                 "binary_leads":binary,"source":source,"license_clearance":False}
            outcomes.append(row)
            print("LICENSE_TEXT "+json.dumps(row,sort_keys=True),flush=True)
    def has_text(rows):
        return any(r["content_state"]=="utf8_text_candidate" for r in rows)
    print("LICENSE_TEXT_SCOPE "+json.dumps({"candidates":len(outcomes),"pinned_binary_jars":len(outcomes),
          "source_requested":len(missing),"source_observed":sum(r["source"]["status"]=="first_same_origin_observation" for r in outcomes),
          "source_404":sum(r["source"]["status"]=="explicit_http_404" for r in outcomes),
          "with_binary_text_leads":sum(has_text(r["binary_leads"]) for r in outcomes),
          "with_source_text_leads":sum(has_text(r["source"].get("leads",[])) for r in outcomes),
          "without_text_leads":sum(not has_text(r["binary_leads"]) and not has_text(r["source"].get("leads",[])) for r in outcomes),
          "bytes":total,"independent_publisher_trust":False,"effective_license_verified":False,
          "license_clearance":False,"dependency_adoption":False}),flush=True)


if __name__=="__main__":
    main()
