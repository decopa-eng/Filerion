#!/usr/bin/env python3
"""Fresh same-origin consistency and license leads; never executes candidate JARs."""
import hashlib
import json
import os
import re
import subprocess
import tempfile
import time
import xml.etree.ElementTree as ET
import zipfile
from pathlib import Path
from probe_patch_candidates import coordinates
from probe_toolchain import verify_sha

ROOT = Path(__file__).resolve().parents[1]
BASE = "https://repo.maven.apache.org/maven2"
TOKEN = re.compile(r"[A-Za-z0-9_.+-]{1,150}")
HASH = re.compile(r"[a-f0-9]{64}")
LEAD = re.compile(r"(?:LICENSE|LICENCE|NOTICE|COPYING|COPYRIGHT|THIRD[-_ ]?PARTY|DEPENDENCIES)(?:[._ -].*)?", re.I)


def tasks(e):
    if (e["run"] != "RUN-084" or e["conclusion"] != "success" or
            len(e["inventory"]) != 455 or len(e["preflight"]) != 21 or
            e["patched_build"]["osv_matched_coordinates"] != 0):
        raise ValueError("Invalid successful baseline")
    by_coord = {r["coordinate"]: r for r in e["inventory"]}
    if len(by_coord) != 455:
        raise ValueError("Duplicate inventory coordinate")
    result = []
    seen = set()
    for row in e["preflight"]:
        c = row["coordinate"]
        group, artifact, version = c.split(":")
        if c in seen or any(not TOKEN.fullmatch(v) or ".." in v for v in (group, artifact, version)):
            raise ValueError("Invalid candidate coordinate")
        seen.add(c)
        stem = artifact + "-" + version
        pom_hash = row["sha256_observed"]
        if not HASH.fullmatch(pom_hash):
            raise ValueError("Invalid POM hash")
        artifacts = by_coord[c]["artifacts"]
        files = {}
        for a in artifacts:
            n = a["name"]
            if (n not in {stem + ".jar", stem + ".pom", stem + ".module"} or n in files or
                    len(a["sha256"]) != 1 or not HASH.fullmatch(a["sha256"][0])):
                raise ValueError("Unexpected candidate file")
            files[n] = a["sha256"][0]
        if stem + ".jar" not in files or len(files) != 2:
            raise ValueError("Missing candidate binary/metadata")
        if stem + ".pom" in files and files[stem + ".pom"] != pom_hash:
            raise ValueError("POM preflight and inventory differ")
        files[stem + ".pom"] = pom_hash
        result.append((c, files))
    return result


def fetch(url, path, limit, deadline):
    remaining = deadline - time.monotonic()
    if remaining < 1 or not url.startswith(BASE + "/"):
        raise ValueError("Download budget or origin")
    cmd = ["curl", "--disable", "--fail", "--silent", "--show-error", "--proto", "=https",
           "--connect-timeout", "10", "--max-time", "30", "--retry", "2", "--retry-max-time", "60",
           "--max-filesize", str(limit), "--output", str(path), "--write-out", "%{http_code}", url]
    proc = subprocess.run(cmd, capture_output=True, text=True, timeout=min(90,remaining))
    if proc.returncode or proc.stdout.strip() != "200" or not path.is_file() or not 0 < path.stat().st_size <= limit:
        raise ValueError("Retrieval failed: HTTP " + proc.stdout.strip())


def jar_leads(path):
    with zipfile.ZipFile(path) as z:
        members = z.infolist()
        if not 1 <= len(members) <= 50000 or len({m.filename for m in members}) != len(members):
            raise ValueError("Invalid ZIP member inventory")
        leads = []
        markers = []
        nested_count = 0
        for m in members:
            name = m.filename
            if (not name or len(name) > 1024 or name.startswith("/") or "\\" in name or
                    any(v == ".." for v in name.split("/")) or any(ord(c)<32 for c in name)):
                raise ValueError("Invalid ZIP name")
            if m.is_dir():
                continue
            leaf = name.rsplit("/",1)[-1]
            if name.lower().endswith((".jar",".zip")):
                nested_count += 1
            if name.upper().startswith("META-INF/") and leaf.upper().endswith((".SF",".RSA",".DSA",".EC")):
                markers.append(name)
            if LEAD.fullmatch(leaf):
                if len(leads) >= 64 or not 0 <= m.file_size <= 1_000_000:
                    raise ValueError("License lead budget")
                with z.open(m) as stream:
                    data = stream.read(1_000_001)
                if len(data) != m.file_size:
                    raise ValueError("License lead length mismatch")
                leads.append({"member":name,"bytes":len(data),"sha256":hashlib.sha256(data).hexdigest()})
        return {"members":len(members),"license_notice_leads":leads,
                "signature_markers":sorted(markers),"nested_archive_count":nested_count,
                "signature_verified":False,"license_cleared":False}


def pom_leads(path,c):
    root=ET.parse(path).getroot()
    if ":".join(coordinates(root)) != c:
        raise ValueError("POM identity mismatch")
    ns=root.tag[:-len("project")]
    rows=[]
    for node in root.findall(ns+"licenses/"+ns+"license"):
        if len(rows)>=32:
            raise ValueError("License declaration budget")
        row={k:node.findtext(ns+k) for k in ("name","url","distribution","comments")}
        # Input is already capped at 2 MB. Do not emit long license texts into CI logs.
        for k,v in row.items():
            if v is not None and len(v)>2000:
                data=v.encode("utf-8")
                row[k]={"characters":len(v),"bytes":len(data),
                        "sha256":hashlib.sha256(data).hexdigest(),
                        "review_required":True,"content_omitted":True}
        rows.append(row)
    return rows


def self_test():
    with tempfile.TemporaryDirectory() as tmp:
        p=Path(tmp)/"fixture.jar"
        with zipfile.ZipFile(p,"w") as z:
            z.writestr("META-INF/LICENSE.txt","fixture")
            z.writestr("META-INF/KEY.SF","not a signature")
        r=jar_leads(p)
        assert r["license_notice_leads"][0]["sha256"]==hashlib.sha256(b"fixture").hexdigest()
        assert r["signature_markers"]==["META-INF/KEY.SF"] and not r["signature_verified"]
        for name,data in (("../LICENSE",b"x"),("LICENSE",b"x"*1_000_001)):
            with zipfile.ZipFile(p,"w") as z: z.writestr(name,data)
            try: jar_leads(p)
            except ValueError: continue
            raise AssertionError("Invalid JAR lead accepted")
        p=Path(tmp)/"fixture.pom"
        p.write_text("<project><groupId>g</groupId><artifactId>a</artifactId><version>1</version><licenses><license><name>Example</name></license></licenses></project>")
        assert pom_leads(p,"g:a:1")[0]["name"]=="Example"
        try: pom_leads(p,"g:a:2")
        except ValueError: pass
        else: raise AssertionError("Wrong POM accepted")
        long="L"*2001
        p.write_text("<project><groupId>g</groupId><artifactId>a</artifactId><version>1</version><licenses><license><name>Example</name><comments>"+long+"</comments></license></licenses></project>")
        result=pom_leads(p,"g:a:1")[0]
        assert result["name"]=="Example" and result["comments"]=={"characters":2001,"bytes":2001,"sha256":hashlib.sha256(long.encode()).hexdigest(),"review_required":True,"content_omitted":True}
    print("CANDIDATE_ORIGIN_FIXTURES 7 passed",flush=True)


def main():
    if (os.environ.get("GITHUB_REPOSITORY"),os.environ.get("GITHUB_REF"),os.environ.get("RUNNER_ENVIRONMENT")) != ("decopa-eng/Filerion","refs/heads/main","github-hosted"):
        raise SystemExit("Designated disposable public runner only")
    self_test()
    e=json.loads((ROOT/"docs/research/experiments/UTP-LISTENER-RUN-084.json").read_text())
    planned=tasks(e)
    deadline=time.monotonic()+360
    count=total=0
    with tempfile.TemporaryDirectory(prefix="filerion-candidate-origin-") as tmp:
        for i,(c,files) in enumerate(planned):
            g,a,v=c.split(":")
            directory=Path(tmp)/str(i)
            directory.mkdir()
            for name,sha in sorted(files.items()):
                path=directory/name
                url=f"{BASE}/{g.replace('.','/')}/{a}/{v}/{name}"
                fetch(url,path,32_000_000 if name.endswith(".jar") else 2_000_000,deadline)
                verify_sha(path,sha)
                total+=path.stat().st_size
                if total>160_000_000: raise ValueError("Aggregate byte budget")
                row={"coordinate":c,"name":name,"url":url,"bytes":path.stat().st_size,"sha256":sha,"same_origin_consistent":True}
                if name.endswith(".jar"): row["jar"]=jar_leads(path)
                if name.endswith(".pom"): row["pom_license_declarations"]=pom_leads(path,c)
                print("CANDIDATE_ORIGIN " + json.dumps(row,sort_keys=True),flush=True)
                count+=1
    if count!=sum(len(files) for _,files in planned):
        raise ValueError("Incomplete candidate coverage")
    print("CANDIDATE_ORIGIN_SCOPE "+json.dumps({"coordinates":len(planned),"files":count,"bytes":total,"independent_publisher_trust":False,"license_clearance":False,"dependency_adoption":False}),flush=True)


if __name__=="__main__":
    main()
